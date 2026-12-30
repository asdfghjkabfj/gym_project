package com.apesource.member.service;

import com.apesource.common.PageResult;
import com.apesource.common.dto.MemberCardDTO;
import com.apesource.common.dto.MemberDTO;
import com.apesource.member.domain.Member;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

public interface IMemberService extends IService<Member> {

    /** 会员分页列表（后台管理用） */
    PageResult<Member> pageMember(long page, long size, String keyword);

    /** 登录：手机号 + 密码，成功返回会员信息 */
    Member login(String phone, String password);

    /** 登录并签发 JWT（网关靠这个 token 认人） */
    com.apesource.member.vo.LoginVO loginForToken(String phone, String password);

    /**
     * 会员自助注册：手机号 + 密码（+ 可选昵称），成功直接返回 token，等于注册即登录。
     * 和后台的 saveMember 分开，是因为注册接口在网关白名单里、谁都能调，
     * 角色必须强制 MEMBER，不能让请求体自己指定。
     */
    com.apesource.member.vo.LoginVO register(String phone, String password, String nickname);

    /** 查某个会员的所有卡（转成 DTO 给别的服务/前端用） */
    List<MemberCardDTO> cardsOf(Long memberId);

    /** 会员简化信息：订单服务展示"谁约的课"时用，不带密码 */
    MemberDTO simpleOf(Long memberId);

    /** 扣一次课（按会员挑一张可用卡，是老接口，保留兼容） */
    void deductOnce(Long memberId);

    /** 退一次课（按会员挑一张可用卡，是老接口，保留兼容） */
    void refundOnce(Long memberId);

    /**
     * 按卡扣一次课 —— 约课真正该走的路。
     * 卡是用户"选"定的那张，扣哪张、记哪张，退的时候才能退回同一张。
     */
    void deductByCard(Long cardId);

    /** 按卡退一次课 —— 取消预约时调用，退回原来的那张卡 */
    void refundByCard(Long cardId);

    /**
     * 卡余额支付：余额够就扣，扣完返回剩余余额；不够直接抛异常，让全局事务回滚。
     * 订单服务支付健身餐订单时调它。
     */
    java.math.BigDecimal payByCard(Long cardId, java.math.BigDecimal amount);

    /** 给卡充值（后台收钱后充进来，模拟线下充值） */
    java.math.BigDecimal recharge(Long cardId, java.math.BigDecimal amount);

    /**
     * 订单退款：把已支付的钱退回当时支付用的那张卡，返回退款后的余额。
     * 订单服务退款时调它，钱和订单状态跨库，由全局事务兜住。
     */
    java.math.BigDecimal refundAmountByCard(Long cardId, java.math.BigDecimal amount);

    // ================== 会员钱包（一个会员一个余额） ==================

    /** 查钱包余额 */
    java.math.BigDecimal walletBalance(Long memberId);

    /**
     * 钱包支付：办卡、约课（没次卡时按单节价）、买商品都走这一个口子。
     * 校验和扣减是一条 SQL（balance >= amount 才扣），扣不成直接抛异常让全局事务回滚；
     * 扣成功同时记一条流水（bizType 说明这笔钱是买卡还是消费，refId 指向具体单据）。
     * @return 扣完之后的钱包余额
     */
    java.math.BigDecimal payByWallet(Long memberId, java.math.BigDecimal amount,
                                     Integer bizType, Long refId, String remark);

    /** 不带业务信息的支付（内部兜底用） */
    default java.math.BigDecimal payByWallet(Long memberId, java.math.BigDecimal amount) {
        return payByWallet(memberId, amount, 0, null, null);
    }

    /** 钱包退款：订单退款、取消预约退回时调它，返回退款后的余额 */
    java.math.BigDecimal refundToWallet(Long memberId, java.math.BigDecimal amount,
                                        Integer bizType, Long refId, String remark);

    default java.math.BigDecimal refundToWallet(Long memberId, java.math.BigDecimal amount) {
        return refundToWallet(memberId, amount, 0, null, null);
    }

    /** 后台给会员钱包充值（前台收了现金后充进来） */
    java.math.BigDecimal rechargeWallet(Long memberId, java.math.BigDecimal amount, String remark);

    default java.math.BigDecimal rechargeWallet(Long memberId, java.math.BigDecimal amount) {
        return rechargeWallet(memberId, amount, null);
    }

    /** 某个会员的钱包流水，按时间倒序，最多 limit 条 */
    java.util.List<com.apesource.member.domain.WalletLog> walletLogs(Long memberId, Integer limit);

    /** 后台流水分页：可只看某个会员 */
    com.baomidou.mybatisplus.core.metadata.IPage<com.apesource.member.domain.WalletLog> walletLogPage(
            long page, long size, Long memberId, Integer bizType);

    /**
     * 后台数据概览的营收统计。
     * 返回：累计消费（买卡+商城+约课）、今日消费、累计退款、净营收、钱包余额总量。
     */
    java.util.Map<String, Object> walletStats();

    /**
     * 后台开卡：给会员新办一张会员卡。
     * remainCount 直接等于 totalCount（新卡未使用），状态默认有效。
     *
     * @param expireDate 有效期，传 null 表示长期有效
     */
    com.apesource.member.domain.MemberCard openCard(Long memberId, String cardName, Integer totalCount,
                                                    java.math.BigDecimal balance, java.time.LocalDate expireDate);

    /**
     * 后台新增/编辑会员：id 为空是新增，有 id 是编辑。
     * 编辑时不允许改手机号冲突、不允许改角色，也不动密码。
     */
    Member saveMember(Member member);

    /** 启用(1)/禁用(0)会员。禁用后登录会被拦下 */
    void changeStatus(Long id, Integer status);

    /** 会员改自己的昵称（前台"编辑资料"用） */
    Member updateProfile(Long id, String nickname);

    /**
     * 会员改密码：先验旧密码，再校验新密码长度。
     * 不验旧密码就等于 token 一泄露别人就能直接改密码锁号。
     */
    void changePassword(Long id, String oldPassword, String newPassword);

    /**
     * 买课包后开一张"课包卡"：次数 = 课包总次数，有效期 = 今天 + validDays 天。
     * 由订单服务 Feign 调用（服务间内部接口，不走网关）。
     */
    com.apesource.member.domain.MemberCard openCourseCard(Long memberId, String cardName,
                                                          Integer totalCount, Integer validDays);
}
