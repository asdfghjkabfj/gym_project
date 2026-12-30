package com.apesource.member.service.impl;

import com.apesource.common.BizException;
import com.apesource.common.PageResult;
import com.apesource.common.dto.MemberCardDTO;
import com.apesource.common.dto.MemberDTO;
import com.apesource.member.domain.Member;
import com.apesource.member.domain.MemberCard;
import com.apesource.member.domain.WalletLog;
import com.apesource.member.mapper.MemberCardMapper;
import com.apesource.member.mapper.WalletLogMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.apesource.member.mapper.MemberMapper;
import com.apesource.member.service.IMemberService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class MemberServiceImpl extends ServiceImpl<MemberMapper, Member> implements IMemberService {

    private final MemberCardMapper cardMapper;
    private final WalletLogMapper walletLogMapper;
    private final org.springframework.data.redis.core.StringRedisTemplate redis;

    public MemberServiceImpl(MemberCardMapper cardMapper,
                             WalletLogMapper walletLogMapper,
                             org.springframework.data.redis.core.StringRedisTemplate redis) {
        this.cardMapper = cardMapper;
        this.walletLogMapper = walletLogMapper;
        this.redis = redis;
    }

    /**
     * 当前 token 版本号。Redis 里没有这个 key 就按 0 算（新用户/Redis 重启后都一样）。
     */
    private int tokenVersion(Long memberId) {
        String v = redis.opsForValue().get(com.apesource.common.security.AuthConst.TOKEN_VERSION_PREFIX + memberId);
        if (v == null || v.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * 版本号 +1：这个会员已经签出去的 token 全部作废（网关比对不上就 401）。
     * 禁用账号、改密码都要调它——否则 JWT 签出去就管不住了。
     */
    private void bumpTokenVersion(Long memberId) {
        redis.opsForValue().increment(com.apesource.common.security.AuthConst.TOKEN_VERSION_PREFIX + memberId);
    }

    @Override
    public PageResult<Member> pageMember(long page, long size, String keyword) {
        LambdaQueryWrapper<Member> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.like(Member::getNickname, keyword).or().like(Member::getPhone, keyword);
        }
        qw.orderByDesc(Member::getId);
        Page<Member> p = this.page(new Page<>(page, size), qw);
        // 列表也不能把密码发给前端
        p.getRecords().forEach(m -> m.setPassword(null));
        return PageResult.of(p.getTotal(), p.getRecords());
    }

    @Override
    public Member login(String phone, String password) {
        Member m = this.getOne(new LambdaQueryWrapper<Member>().eq(Member::getPhone, phone), false);
        if (m == null || !com.apesource.common.security.PasswordUtil.matches(password, m.getPassword())) {
            throw new BizException("手机号或密码不正确");
        }
        if (m.getStatus() != null && m.getStatus() == 0) {
            throw new BizException("该账号已被禁用");
        }
        upgradePasswordIfLegacy(m, password);
        m.setPassword(null); // 不要把密码返回给前端
        return m;
    }

    /**
     * 老数据的密码还是明文，登录成功后顺手换成 BCrypt。
     * 好处：不用停机跑迁移脚本，用户下一次登录就自动完成升级；
     * 又不影响校验——这一轮的 PasswordUtil.matches 已经先用明文比对通过了。
     */
    private void upgradePasswordIfLegacy(Member m, String rawPassword) {
        if (!com.apesource.common.security.PasswordUtil.needsUpgrade(m.getPassword())) {
            return;
        }
        this.update(null, new LambdaUpdateWrapper<Member>()
                .set(Member::getPassword, com.apesource.common.security.PasswordUtil.encode(rawPassword))
                .eq(Member::getId, m.getId()));
        System.out.println(">>> [会员] id=" + m.getId() + " 明文密码已自动升级为 BCrypt");
    }

    @Override
    public com.apesource.member.vo.LoginVO loginForToken(String phone, String password) {
        Member m = login(phone, password);
        String role = m.getRole() == null || m.getRole().isBlank()
                ? com.apesource.common.security.AuthConst.ROLE_MEMBER
                : m.getRole();
        // 签 token：把 id 和角色写进 payload，网关验签后就能直接放行/拦角色，不用回查会员服务
        // 版本号 ver：禁用账号/改密码时 Redis 里 +1，网关对不上就让旧 token 失效
        String token = com.apesource.common.security.JwtUtil.create(
                m.getId(), role, m.getNickname(), tokenVersion(m.getId()));
        return new com.apesource.member.vo.LoginVO(token, m.getId(), m.getPhone(),
                m.getNickname(), m.getAvatar(), role);
    }

    /**
     * 自助注册。和后台 saveMember 的区别：
     *   1. 这个接口在网关白名单里，没登录也能调，所以角色写死 MEMBER，不接受外部传；
     *   2. 密码必须自己设（不走后台那种默认 123456），至少 6 位；
     *   3. 注册成功顺手签发 token，前端不用再跳一次登录。
     *   4. 密码一律 BCrypt 加盐哈希入库，库里再也看不到明文。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public com.apesource.member.vo.LoginVO register(String phone, String password, String nickname) {
        if (phone == null || !phone.matches("^1\\d{10}$")) {
            throw new BizException("手机号格式不对，应该是 1 开头的 11 位");
        }
        if (password == null || password.length() < 6) {
            throw new BizException("密码至少 6 位");
        }
        if (this.getOne(new LambdaQueryWrapper<Member>().eq(Member::getPhone, phone), false) != null) {
            throw new BizException("这个手机号已经注册过了");
        }
        Member m = new Member();
        m.setPhone(phone);
        m.setPassword(com.apesource.common.security.PasswordUtil.encode(password));
        m.setNickname(nickname == null || nickname.isBlank() ? "会员" + phone.substring(7) : nickname.trim());
        m.setRole(com.apesource.common.security.AuthConst.ROLE_MEMBER);
        m.setStatus(1);
        this.save(m);

        String token = com.apesource.common.security.JwtUtil.create(
                m.getId(), m.getRole(), m.getNickname(), tokenVersion(m.getId()));
        return new com.apesource.member.vo.LoginVO(token, m.getId(), m.getPhone(),
                m.getNickname(), m.getAvatar(), m.getRole());
    }

    @Override
    public List<MemberCardDTO> cardsOf(Long memberId) {        List<MemberCard> cards = cardMapper.selectList(new LambdaQueryWrapper<MemberCard>()
                .eq(MemberCard::getMemberId, memberId)
                .orderByDesc(MemberCard::getId));
        return cards.stream().map(this::toDTO).toList();
    }

    /**
     * 后台新增/编辑会员。
     * 几个刻意做的限制：
     *   1. 手机号就是登录账号，必须唯一，编辑时要排除自己；
     *   2. 编辑不动密码（传 null 就忽略），避免前端密码框留空把密码刷成空串；
     *   3. 角色不允许通过这个接口改，否则后台页面一改就能把普通会员提成店长。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Member saveMember(Member m) {
        if (m.getPhone() == null || !m.getPhone().matches("^1\\d{10}$")) {
            throw new BizException("手机号格式不对，应该是 1 开头的 11 位");
        }
        Member samePhone = this.getOne(new LambdaQueryWrapper<Member>()
                .eq(Member::getPhone, m.getPhone()), false);

        if (m.getId() == null) {
            // ---- 新增 ----
            if (samePhone != null) {
                throw new BizException("这个手机号已经注册过了");
            }
            if (m.getPassword() == null || m.getPassword().isBlank()) {
                m.setPassword("123456");     // 后台开户默认密码，和演示账号一致
            }
            // 库里只存 BCrypt：默认密码也好、店长手填的也好，统一在这里加密
            m.setPassword(com.apesource.common.security.PasswordUtil.encode(m.getPassword()));
            if (m.getRole() == null || m.getRole().isBlank()) {
                m.setRole(com.apesource.common.security.AuthConst.ROLE_MEMBER);
            }
            if (m.getStatus() == null) {
                m.setStatus(1);
            }
            if (m.getNickname() == null || m.getNickname().isBlank()) {
                m.setNickname("会员" + m.getPhone().substring(7));
            }
            this.save(m);
        } else {
            // ---- 编辑 ----
            if (this.getById(m.getId()) == null) {
                throw new BizException("会员不存在，id=" + m.getId());
            }
            if (samePhone != null && !samePhone.getId().equals(m.getId())) {
                throw new BizException("这个手机号已被其他会员占用");
            }
            m.setPassword(null);   // 不改密码
            m.setRole(null);       // 不改角色
            this.updateById(m);
        }
        m.setPassword(null);
        return m;
    }

    @Override
    public void changeStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException("状态只能是 0（禁用）或 1（正常）");
        }
        Member m = this.getById(id);
        if (m == null) {
            throw new BizException("会员不存在，id=" + id);
        }
        // 店长账号禁用掉后台就没人能进了，直接拦住
        if (status == 0 && com.apesource.common.security.AuthConst.ROLE_ADMIN.equals(m.getRole())) {
            throw new BizException("店长账号不能禁用");
        }
        this.update(null, new LambdaUpdateWrapper<Member>()
                .set(Member::getStatus, status)
                .eq(Member::getId, id));
        // 禁用之后，这个人手里已经签发的 token 必须立刻失效，不然他能继续用 7 天
        if (status == 0) {
            bumpTokenVersion(id);
        }
    }

    /**
     * 会员改昵称。只动 nickname 一个字段，避免用整对象 update 把手机号、角色顺手改掉。
     */
    @Override
    public Member updateProfile(Long id, String nickname) {
        Member m = this.getById(id);
        if (m == null) {
            throw new BizException("会员不存在，id=" + id);
        }
        if (nickname == null || nickname.isBlank()) {
            throw new BizException("昵称不能为空");
        }
        String nick = nickname.trim();
        if (nick.length() > 20) {
            throw new BizException("昵称最多 20 个字");
        }
        this.update(null, new LambdaUpdateWrapper<Member>()
                .set(Member::getNickname, nick)
                .eq(Member::getId, id));
        m.setNickname(nick);
        m.setPassword(null);
        return m;
    }

    /**
     * 改密码：旧密码必须对得上，新密码至少 6 位。
     * 旧密码用 BCrypt.matches 校验（不能直接比字符串），新密码加密后再入库。
     */
    @Override
    public void changePassword(Long id, String oldPassword, String newPassword) {
        Member m = this.getById(id);
        if (m == null) {
            throw new BizException("会员不存在，id=" + id);
        }
        if (oldPassword == null || !com.apesource.common.security.PasswordUtil.matches(oldPassword, m.getPassword())) {
            throw new BizException("原密码不对");
        }
        if (newPassword == null || newPassword.length() < 6) {
            throw new BizException("新密码至少 6 位");
        }
        if (newPassword.equals(oldPassword)) {
            throw new BizException("新密码不能和原密码一样");
        }
        this.update(null, new LambdaUpdateWrapper<Member>()
                .set(Member::getPassword, com.apesource.common.security.PasswordUtil.encode(newPassword))
                .eq(Member::getId, id));
        // 改完密码把旧 token 全作废：密码都换了，原来登录的设备应该重新登录
        bumpTokenVersion(id);
    }

    @Override
    public MemberDTO simpleOf(Long memberId) {        Member m = this.getById(memberId);
        if (m == null) {
            throw new BizException("会员不存在，id=" + memberId);
        }
        MemberDTO d = new MemberDTO();
        d.setId(m.getId());
        d.setPhone(m.getPhone());
        d.setNickname(m.getNickname());
        d.setGender(m.getGender());
        d.setStatus(m.getStatus());
        return d;
    }

    /**
     * 扣一次课（老接口）：不知道要扣哪张卡，只能替用户挑一张。
     * 这里用"带条件的 UPDATE"防止次数被扣成负数：
     * update member_card set remain_count = remain_count - 1 where id = ? and remain_count > 0
     * 如果影响行数是 0，说明次数不够，直接抛异常让全局事务回滚。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deductOnce(Long memberId) {
        deductByCard(getValidCard(memberId).getId());
    }

    /**
     * 按卡扣一次课：卡是订单服务挑好、并且要记进预约记录的那一张。
     * 条件里带上 remain_count > 0，多条请求同时扣，也只会有一个扣成功。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deductByCard(Long cardId) {
        MemberCard card = cardMapper.selectById(cardId);
        if (card == null) {
            throw new BizException("会员卡不存在，卡id=" + cardId);
        }
        // 时长卡（月卡/季卡/年卡）remainCount = -1，表示不限次：
        // 只校验卡有效、没过期，不递减次数。过期了就不能再用，这是和次数卡唯一的区别。
        if (card.getRemainCount() != null && card.getRemainCount() < 0) {
            if (card.getStatus() == null || card.getStatus() != 1) {
                throw new BizException("这张时长卡已失效，卡id=" + cardId);
            }
            if (card.getExpireDate() != null && card.getExpireDate().isBefore(LocalDate.now())) {
                throw new BizException("这张时长卡已过期（" + card.getExpireDate() + "），卡id=" + cardId);
            }
            System.out.println(">>> [会员] 卡id=" + cardId + " 是时长卡（" + card.getCardName() + "），不限次，不扣次数");
            return;
        }
        int rows = cardMapper.update(null,
                new LambdaUpdateWrapper<MemberCard>()
                        .setSql("remain_count = remain_count - 1")
                        .eq(MemberCard::getId, cardId)
                        .gt(MemberCard::getRemainCount, 0));
        if (rows == 0) {
            throw new BizException("会员卡次数不足，卡id=" + cardId);
        }
        System.out.println(">>> [会员] 卡id=" + cardId + " 扣 1 次课，剩余 "
                + (card.getRemainCount() - 1));
    }

    /** 退一次课（老接口）：按会员挑一张卡退 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void refundOnce(Long memberId) {
        refundByCard(getValidCard(memberId).getId());
    }

    /**
     * 按卡退一次课：退回当初被扣的那张卡。
     * 条件里带上 remain_count < total_count，防止重复取消把次数退超。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void refundByCard(Long cardId) {
        MemberCard card = cardMapper.selectById(cardId);
        if (card == null) {
            throw new BizException("会员卡不存在，卡id=" + cardId);
        }
        // 时长卡不限次，根本没扣过次数，取消预约时也就没必要退
        if (card.getRemainCount() != null && card.getRemainCount() < 0) {
            System.out.println(">>> [会员] 卡id=" + cardId + " 是时长卡，取消预约不退次数");
            return;
        }
        int rows = cardMapper.update(null,
                new LambdaUpdateWrapper<MemberCard>()
                        .setSql("remain_count = remain_count + 1")
                        .eq(MemberCard::getId, cardId)
                        .apply("remain_count < total_count"));
        if (rows == 0) {
            throw new BizException("该卡次数已满，无法再退，卡id=" + cardId);
        }
        System.out.println(">>> [会员] 卡id=" + cardId + " 退回 1 次课，剩余 "
                + (card.getRemainCount() + 1));
    }

    /**
     * 卡余额支付。
     * 判断和扣减写成一条 SQL：update ... set balance = balance - ? where id = ? and status = 1 and balance >= ?
     * 影响 0 行就是"钱不够 / 卡失效"，直接抛异常。
     * 注意：卡余额和订单状态不在同一个库，靠 @GlobalTransactional 保证一起成功或一起失败。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public BigDecimal payByCard(Long cardId, BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException("支付金额必须大于 0");
        }
        MemberCard card = cardMapper.selectById(cardId);
        if (card == null) {
            throw new BizException("会员卡不存在，卡id=" + cardId);
        }
        int rows = cardMapper.update(null,
                new LambdaUpdateWrapper<MemberCard>()
                        .setSql("balance = balance - " + amount.toPlainString())
                        .eq(MemberCard::getId, cardId)
                        .eq(MemberCard::getStatus, 1)
                        .ge(MemberCard::getBalance, amount));
        if (rows == 0) {
            throw new BizException("卡余额不足，卡id=" + cardId + "，当前余额 " + card.getBalance());
        }
        BigDecimal left = cardMapper.selectById(cardId).getBalance();
        System.out.println(">>> [会员] 卡id=" + cardId + " 余额支付 " + amount + "，剩余 " + left);
        return left;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BigDecimal recharge(Long cardId, BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException("充值金额必须大于 0");
        }
        int rows = cardMapper.update(null,
                new LambdaUpdateWrapper<MemberCard>()
                        .setSql("balance = balance + " + amount.toPlainString())
                        .eq(MemberCard::getId, cardId));
        if (rows == 0) {
            throw new BizException("会员卡不存在，卡id=" + cardId);
        }
        BigDecimal left = cardMapper.selectById(cardId).getBalance();
        System.out.println(">>> [会员] 卡id=" + cardId + " 充值 " + amount + "，余额 " + left);
        return left;
    }

    /**
     * 订单退款：把已扣的钱退回当时支付用的那张卡。
     * 用 balance = balance + amount 一条 SQL 加回去，不先查再改，
     * 和 payByCard 的 balance >= amount 是同一套"判断放 SQL 里"的写法。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public BigDecimal refundAmountByCard(Long cardId, BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException("退款金额必须大于 0");
        }
        int rows = cardMapper.update(null,
                new LambdaUpdateWrapper<MemberCard>()
                        .setSql("balance = balance + " + amount.toPlainString())
                        .eq(MemberCard::getId, cardId));
        if (rows == 0) {
            throw new BizException("会员卡不存在，卡id=" + cardId);
        }
        BigDecimal left = cardMapper.selectById(cardId).getBalance();
        System.out.println(">>> [会员] 卡id=" + cardId + " 退款 " + amount + "，余额 " + left);
        return left;
    }

    // ================== 会员钱包：一个会员一个余额 ==================
    //
    // 为什么把余额从卡挪到会员：
    // 卡是"权益凭证"（能做多少次、多少天），钱是"账户资产"。一张卡一个余额时，
    // 会员有三张卡就有三个零钱袋，办卡扣哪张、买餐扣哪张、退款退哪张都说不清；
    // 放到会员身上之后，所有消费只有一个余额，账单一目了然，也好对账。

    @Override
    public BigDecimal walletBalance(Long memberId) {
        Member m = this.getById(memberId);
        if (m == null) {
            throw new BizException("会员不存在，id=" + memberId);
        }
        return m.getBalance() == null ? BigDecimal.ZERO : m.getBalance();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BigDecimal payByWallet(Long memberId, BigDecimal amount,
                                  Integer bizType, Long refId, String remark) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException("支付金额必须大于 0");
        }
        // 判断和扣减合成一条 SQL：余额够才扣得动，并发下也不会扣成负数
        boolean paid = this.update(null, new LambdaUpdateWrapper<Member>()
                .setSql("balance = balance - " + amount.toPlainString())
                .eq(Member::getId, memberId)
                .ge(Member::getBalance, amount));
        if (!paid) {
            throw new BizException("钱包余额不足：需要 ¥" + amount + "，当前 ¥" + walletBalance(memberId));
        }
        BigDecimal left = walletBalance(memberId);
        writeLog(memberId, bizType == null ? 3 : bizType, amount.negate(), left, refId, remark);
        System.out.println(">>> [钱包] 会员 " + memberId + " 支付 " + amount + "，余额剩 " + left);
        return left;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BigDecimal refundToWallet(Long memberId, BigDecimal amount,
                                     Integer bizType, Long refId, String remark) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException("退款金额必须大于 0");
        }
        if (this.getById(memberId) == null) {
            throw new BizException("会员不存在，id=" + memberId);
        }
        this.update(null, new LambdaUpdateWrapper<Member>()
                .setSql("balance = balance + " + amount.toPlainString())
                .eq(Member::getId, memberId));
        BigDecimal left = walletBalance(memberId);
        writeLog(memberId, bizType == null ? 5 : bizType, amount, left, refId, remark);
        System.out.println(">>> [钱包] 会员 " + memberId + " 退款 " + amount + "，余额 " + left);
        return left;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BigDecimal rechargeWallet(Long memberId, BigDecimal amount, String remark) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException("充值金额必须大于 0");
        }
        if (this.getById(memberId) == null) {
            throw new BizException("会员不存在，id=" + memberId);
        }
        this.update(null, new LambdaUpdateWrapper<Member>()
                .setSql("balance = balance + " + amount.toPlainString())
                .eq(Member::getId, memberId));
        BigDecimal left = walletBalance(memberId);
        writeLog(memberId, 1, amount, left, null, remark);
        System.out.println(">>> [钱包] 会员 " + memberId + " 充值 " + amount + "，余额 " + left);
        return left;
    }

    /** 记一条流水。余额本身已经改完了，这里只负责把"为什么变"落库。 */
    private void writeLog(Long memberId, Integer bizType, BigDecimal amount,
                          BigDecimal balanceAfter, Long refId, String remark) {
        WalletLog log = new WalletLog();
        log.setMemberId(memberId);
        log.setBizType(bizType);
        log.setAmount(amount);
        log.setBalanceAfter(balanceAfter);
        log.setRefId(refId);
        log.setRemark(remark == null ? defaultRemark(bizType) : remark);
        log.setCreateTime(LocalDateTime.now());
        walletLogMapper.insert(log);
    }

    /** 没传备注时按业务类型补一句，前端和后台都能直接看懂 */
    private String defaultRemark(Integer bizType) {
        switch (bizType) {
            case 1: return "钱包充值";
            case 2: return "购买会员卡";
            case 3: return "商城消费";
            case 4: return "约课消费";
            case 5: return "商品订单退款";
            case 6: return "取消预约退款";
            default: return "钱包变动";
        }
    }

    @Override
    public List<WalletLog> walletLogs(Long memberId, Integer limit) {
        int size = (limit == null || limit <= 0) ? 20 : Math.min(limit, 100);
        return walletLogMapper.selectList(new LambdaQueryWrapper<WalletLog>()
                .eq(WalletLog::getMemberId, memberId)
                .orderByDesc(WalletLog::getCreateTime)
                .orderByDesc(WalletLog::getId)
                .last("limit " + size));
    }

    @Override
    public IPage<WalletLog> walletLogPage(long page, long size, Long memberId, Integer bizType) {
        return walletLogMapper.selectPage(new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 100)),
                new LambdaQueryWrapper<WalletLog>()
                        .eq(memberId != null, WalletLog::getMemberId, memberId)
                        .eq(bizType != null, WalletLog::getBizType, bizType)
                        .orderByDesc(WalletLog::getCreateTime)
                        .orderByDesc(WalletLog::getId));
    }

    /**
     * 营收统计：后台「数据概览」那几个钱袋子用的数字。
     * 全部走 SQL 聚合（见 WalletLogMapper），不把流水捞进内存。
     *
     * 口径说明：
     *  - 消费额：买卡/商城/约课的支出绝对值之和，这是门店实际赚到的营业额；
     *  - 净营收：消费额减去已退回去的退款；
     *  - 钱包余额：会员还没花掉的预收款，对门店来说是负债，不是收入。
     */
    @Override
    public java.util.Map<String, Object> walletStats() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        BigDecimal consumeAll = walletLogMapper.sumConsume(null);
        BigDecimal consumeToday = walletLogMapper.sumConsume(todayStart);
        BigDecimal refundAll = walletLogMapper.sumRefund();
        BigDecimal balanceAll = walletLogMapper.sumMemberBalance();

        consumeAll = consumeAll == null ? BigDecimal.ZERO : consumeAll;
        consumeToday = consumeToday == null ? BigDecimal.ZERO : consumeToday;
        refundAll = refundAll == null ? BigDecimal.ZERO : refundAll;
        balanceAll = balanceAll == null ? BigDecimal.ZERO : balanceAll;

        java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("consumeTotal", consumeAll.setScale(2, java.math.RoundingMode.HALF_UP));
        map.put("consumeToday", consumeToday.setScale(2, java.math.RoundingMode.HALF_UP));
        map.put("refundTotal", refundAll.setScale(2, java.math.RoundingMode.HALF_UP));
        map.put("netRevenue", consumeAll.subtract(refundAll).setScale(2, java.math.RoundingMode.HALF_UP));
        map.put("balanceTotal", balanceAll.setScale(2, java.math.RoundingMode.HALF_UP));
        return map;
    }

    /**
     * 后台开卡：给会员新办一张卡。
     * 校验的都是"数据错了以后很难改"的字段：次数必须 > 0（0 次卡发出去就是废卡）、
     * 余额不能为负、有效期不能早于今天（当天办当天过期没意义）。
     * remainCount 直接等于 totalCount——新卡一次都没用过。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public MemberCard openCard(Long memberId, String cardName, Integer totalCount,
                               BigDecimal balance, LocalDate expireDate) {
        if (memberId == null || this.getById(memberId) == null) {
            throw new BizException("会员不存在，id=" + memberId);
        }
        if (cardName == null || cardName.isBlank()) {
            throw new BizException("卡名不能为空");
        }
        if (cardName.length() > 30) {
            throw new BizException("卡名最多 30 个字");
        }
        if (totalCount == null || totalCount == 0) {
            throw new BizException("总次数必须填写：次数卡填次数，时长卡传 -1 表示不限次");
        }
        if (totalCount > 0 && totalCount > 999) {
            throw new BizException("总次数最多 999 次");
        }
        // -1 及以下统一按"不限次"处理：totalCount 和 remainCount 都存 -1，
        // 扣次时看到负数就不递减，只校验卡是否有效、有没有过期。
        if (totalCount < 0) {
            totalCount = -1;
        }
        BigDecimal b = balance == null ? BigDecimal.ZERO : balance;
        if (b.compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException("初始余额不能为负数");
        }
        if (expireDate != null && expireDate.isBefore(LocalDate.now())) {
            throw new BizException("有效期不能早于今天");
        }

        MemberCard card = new MemberCard();
        card.setMemberId(memberId);
        card.setCardName(cardName.trim());
        card.setTotalCount(totalCount);
        card.setRemainCount(totalCount);
        // 卡不再单独放余额：卡只是权益（次数/有效期），钱统一记在会员钱包里。
        // 店长开卡时顺手填的"初始余额"直接充进会员钱包，效果等价于"开卡 + 充值"。
        card.setBalance(BigDecimal.ZERO);
        card.setExpireDate(expireDate);
        card.setStatus(1);
        card.setCreateTime(LocalDateTime.now());
        cardMapper.insert(card);
        if (b.compareTo(BigDecimal.ZERO) > 0) {
            rechargeWallet(memberId, b);
        }
        System.out.println(">>> [会员] 给会员 " + memberId + " 开卡 id=" + card.getId()
                + "（" + card.getCardName() + "，"
                + (totalCount < 0 ? "不限次" : totalCount + " 次") + "，¥" + b + "）");
        return card;
    }

    @Override
    public MemberCard openCourseCard(Long memberId, String cardName, Integer totalCount, Integer validDays) {
        if (validDays == null || validDays <= 0) {
            throw new BizException("有效天数必须大于 0");
        }
        // 卡项里的 totalTimes：次数卡是真实次数，时长卡（月/季/年）固定 0。
        // 0 在这里翻译成 -1 —— 会员卡表里 -1 就是"不限次"，开卡和扣次都按这个约定走。
        Integer count = (totalCount == null || totalCount <= 0) ? -1 : totalCount;
        // 有效期由服务端算：调用方（订单服务）只传天数，避免各算各的算错
        return openCard(memberId, cardName, count, BigDecimal.ZERO, LocalDate.now().plusDays(validDays));
    }

    /** 取该会员当前可用的卡（简单版：取最新一张有效卡） */    private MemberCard getValidCard(Long memberId) {
        MemberCard card = cardMapper.selectOne(new LambdaQueryWrapper<MemberCard>()
                .eq(MemberCard::getMemberId, memberId)
                .eq(MemberCard::getStatus, 1)
                .orderByDesc(MemberCard::getId)
                .last("limit 1"));
        if (card == null) {
            throw new BizException("该会员没有可用的会员卡");
        }
        return card;
    }

    private MemberCardDTO toDTO(MemberCard c) {
        MemberCardDTO d = new MemberCardDTO();
        d.setId(c.getId());
        d.setMemberId(c.getMemberId());
        d.setCardName(c.getCardName());
        d.setTotalCount(c.getTotalCount());
        d.setRemainCount(c.getRemainCount());
        d.setBalance(c.getBalance());
        d.setExpireDate(c.getExpireDate());
        d.setStatus(c.getStatus());
        return d;
    }
}
