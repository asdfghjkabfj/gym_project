package com.apesource.member.controller;

import com.apesource.common.BizException;
import com.apesource.common.PageResult;
import com.apesource.common.Result;
import com.apesource.common.dto.MemberCardDTO;
import com.apesource.common.dto.MemberDTO;
import com.apesource.common.security.AuthConst;
import com.apesource.member.domain.Member;
import com.apesource.member.service.IMemberService;
import com.apesource.member.vo.LoginVO;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/member")
public class MemberController {

    private final IMemberService memberService;

    public MemberController(IMemberService memberService) {
        this.memberService = memberService;
    }

    /** 后台：会员分页列表（网关已限定只有 ADMIN 能到这里） */
    @GetMapping("/page")
    public Result<PageResult<Member>> page(@RequestParam(defaultValue = "1") long page,
                                          @RequestParam(defaultValue = "10") long size,
                                          @RequestParam(required = false) String keyword) {
        return Result.ok(memberService.pageMember(page, size, keyword));
    }

    /** 按 id 查会员：会员只能看自己，店长可以看任何会员 */
    @GetMapping("/{id}")
    public Result<Member> getById(@PathVariable Long id,
                                  @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                  @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        checkSelf(uid, role, id);
        Member m = memberService.getById(id);
        if (m != null) m.setPassword(null);
        return Result.ok(m);
    }

    /**
     * 登录：手机号 + 密码，返回 token + 会员信息。
     * 这是网关白名单里唯一不需要 token 的接口。
     */
    @PostMapping("/login")
    public Result<LoginVO> login(@RequestParam String phone, @RequestParam String password) {
        return Result.ok(memberService.loginForToken(phone, password));
    }

    /**
     * 会员自助注册。这是网关白名单里的第二个接口（和登录一样不需要 token）。
     * 注册成功直接返回 token + 会员信息，前端拿到就能进主页，省一次登录。
     */
    @PostMapping("/register")
    public Result<LoginVO> register(@RequestParam String phone,
                                    @RequestParam String password,
                                    @RequestParam(required = false) String nickname) {
        return Result.ok(memberService.register(phone, password, nickname));
    }

    /** 后台：新增/编辑会员（id 为空是新增）。网关已限定只有 ADMIN 能调 */
    @PostMapping("/save")
    public Result<Member> save(@RequestBody Member member) {
        return Result.ok(memberService.saveMember(member));
    }

    /** 后台：启用(1)/禁用(0)会员。网关已限定只有 ADMIN 能调 */
    @PutMapping("/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id, @RequestParam Integer status) {
        memberService.changeStatus(id, status);
        return Result.ok();
    }

    /** 会员改自己的昵称（网关不拦，靠 checkSelf 保证只能改自己的） */
    @PutMapping("/{id}/profile")
    public Result<Member> updateProfile(@PathVariable Long id,
                                        @RequestParam String nickname,
                                        @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                        @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        checkSelf(uid, role, id);
        return Result.ok(memberService.updateProfile(id, nickname));
    }

    /** 会员改密码：要验原密码 */
    @PutMapping("/{id}/password")
    public Result<Void> changePassword(@PathVariable Long id,
                                       @RequestParam String oldPassword,
                                       @RequestParam String newPassword,
                                       @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                       @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        checkSelf(uid, role, id);
        memberService.changePassword(id, oldPassword, newPassword);
        return Result.ok();
    }

    /** 会员简化信息——订单服务展示预约列表时调它拿昵称（内部调用，不带身份头） */    @GetMapping("/{id}/simple")
    public Result<MemberDTO> simple(@PathVariable Long id) {
        return Result.ok(memberService.simpleOf(id));
    }

    /** 某个会员的卡列表：会员只能看自己的卡 */
    @GetMapping("/{id}/cards")
    public Result<List<MemberCardDTO>> cards(@PathVariable Long id,
                                             @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                             @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        checkSelf(uid, role, id);
        return Result.ok(memberService.cardsOf(id));
    }

    /** 我的钱包余额：会员只能看自己的，店长看谁的都行 */
    @GetMapping("/{id}/wallet")
    public Result<java.math.BigDecimal> wallet(@PathVariable Long id,
                                               @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                               @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        checkSelf(uid, role, id);
        return Result.ok(memberService.walletBalance(id));
    }

    /** 后台给会员钱包充值：前台收了现金，店长在这充进来（网关限定只有店长能调） */
    @PostMapping("/{id}/wallet/recharge")
    public Result<java.math.BigDecimal> rechargeWallet(@PathVariable Long id,
                                                       @RequestParam java.math.BigDecimal amount) {
        return Result.ok(memberService.rechargeWallet(id, amount, "店长后台充值"));
    }

    /** 会员自助充值（演示环境没有真实支付渠道，直接入账；网关只放行本人的 id） */
    @PostMapping("/{id}/wallet/topup")
    public Result<java.math.BigDecimal> topupWallet(@PathVariable Long id,
                                                    @RequestParam java.math.BigDecimal amount,
                                                    @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                                    @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        checkSelf(uid, role, id);
        return Result.ok(memberService.rechargeWallet(id, amount, "会员在线充值"));
    }

    /** 我的钱包流水：最近若干条，按时间倒序 */
    @GetMapping("/{id}/wallet/logs")
    public Result<java.util.List<com.apesource.member.domain.WalletLog>> walletLogs(@PathVariable Long id,
                                                                                   @RequestParam(required = false) Integer limit,
                                                                                   @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                                                                   @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        checkSelf(uid, role, id);
        return Result.ok(memberService.walletLogs(id, limit));
    }

    /** 后台流水：可按会员、按业务类型筛，分页（网关限定只有店长能调） */
    @GetMapping("/wallet/log/page")
    public Result<com.apesource.common.PageResult<com.apesource.member.domain.WalletLog>> walletLogPage(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) Long memberId,
            @RequestParam(required = false) Integer bizType) {
        com.baomidou.mybatisplus.core.metadata.IPage<com.apesource.member.domain.WalletLog> p =
                memberService.walletLogPage(page, size, memberId, bizType);
        return Result.ok(new com.apesource.common.PageResult<>(p.getTotal(), p.getRecords()));
    }

    /** 后台数据概览：营收（累计消费 / 今日消费 / 退款 / 净营收 / 钱包余额总量），网关限定只有店长能调 */
    @GetMapping("/wallet/log/stats")
    public Result<java.util.Map<String, Object>> walletStats() {
        return Result.ok(memberService.walletStats());
    }

    /** 钱包支付——订单服务内部调用：买卡、付商品订单、散客约课都走它 */
    @PostMapping("/wallet/pay")
    public Result<java.math.BigDecimal> payWallet(@RequestParam Long memberId,
                                                  @RequestParam java.math.BigDecimal amount,
                                                  @RequestParam(required = false) Integer type,
                                                  @RequestParam(required = false) Long refId,
                                                  @RequestParam(required = false) String remark) {
        return Result.ok(memberService.payByWallet(memberId, amount, type, refId, remark));
    }

    /** 钱包退款——订单服务内部调用：订单退款、取消散客约课退回 */
    @PostMapping("/wallet/refund")
    public Result<java.math.BigDecimal> refundWallet(@RequestParam Long memberId,
                                                     @RequestParam java.math.BigDecimal amount,
                                                     @RequestParam(required = false) Integer type,
                                                     @RequestParam(required = false) Long refId,
                                                     @RequestParam(required = false) String remark) {
        return Result.ok(memberService.refundToWallet(memberId, amount, type, refId, remark));
    }

    /** 扣一次课（老接口，按会员挑卡）—— 供内部调用 */
    @PostMapping("/deduct")
    public Result<Void> deduct(@RequestParam Long memberId) {
        memberService.deductOnce(memberId);
        return Result.ok();
    }

    /** 退一次课（老接口，按会员挑卡）—— 供内部调用 */
    @PostMapping("/refund")
    public Result<Void> refund(@RequestParam Long memberId) {
        memberService.refundOnce(memberId);
        return Result.ok();
    }

    /** 按卡扣一次课——约课时订单服务调这个，扣的是它挑好并会记下来的那张卡 */
    @PostMapping("/card/{cardId}/deduct")
    public Result<Void> deductByCard(@PathVariable Long cardId) {
        memberService.deductByCard(cardId);
        return Result.ok();
    }

    /** 按卡退一次课——取消预约时调用，退回原来那张卡 */
    @PostMapping("/card/{cardId}/refund")
    public Result<Void> refundByCard(@PathVariable Long cardId) {
        memberService.refundByCard(cardId);
        return Result.ok();
    }

    /** 卡余额支付——订单服务支付健身餐订单时调它，返回扣完后的余额 */
    @PostMapping("/card/{cardId}/pay")
    public Result<java.math.BigDecimal> pay(@PathVariable Long cardId,
                                            @RequestParam java.math.BigDecimal amount) {
        return Result.ok(memberService.payByCard(cardId, amount));
    }

    /** 给卡充值（店长在后台收钱后充进来），返回充值后的余额。网关已限定只有 ADMIN 能调 */
    @PostMapping("/card/{cardId}/recharge")
    public Result<java.math.BigDecimal> recharge(@PathVariable Long cardId,
                                                 @RequestParam java.math.BigDecimal amount) {
        return Result.ok(memberService.recharge(cardId, amount));
    }

    /**
     * 订单退款：把已支付的钱退回原卡。供订单服务内部调用（Feign 不走网关）。
     * 路径故意叫 refund-amount，和上面"退一次课"的 /refund 区分开——
     * 一个是退次数，一个是退钱，混在一起迟早出错。
     */
    @PostMapping("/card/{cardId}/refund-amount")
    public Result<java.math.BigDecimal> refundAmount(@PathVariable Long cardId,
                                                     @RequestParam java.math.BigDecimal amount) {
        return Result.ok(memberService.refundAmountByCard(cardId, amount));
    }

    /**
     * 后台开卡：给会员新办一张卡。网关已限定只有 ADMIN 能调。
     * 请求体只用 cardName / totalCount / balance / expireDate 四个字段，
     * remainCount、status、memberId 都由服务端自己定，前端传了也不认。
     */
    @PostMapping("/{memberId}/card")
    public Result<com.apesource.member.domain.MemberCard> openCard(@PathVariable Long memberId,
                                                                   @RequestBody com.apesource.member.domain.MemberCard card) {
        return Result.ok(memberService.openCard(memberId, card.getCardName(), card.getTotalCount(),
                card.getBalance(), card.getExpireDate()));
    }

    /**
     * 买课包后开卡：由订单服务 Feign 调用（服务间内部走服务名，不经过网关）。
     * 和后台开卡的区别：这里只接受"卡名 + 次数 + 有效天数"，有效期由服务端算，
     * 免得调用方自己算日期算错。
     */
    @PostMapping("/{memberId}/course-card")
    public Result<com.apesource.member.domain.MemberCard> openCourseCard(@PathVariable Long memberId,
                                                                         @RequestParam String cardName,
                                                                         @RequestParam Integer totalCount,
                                                                         @RequestParam Integer validDays) {
        return Result.ok(memberService.openCourseCard(memberId, cardName, totalCount, validDays));
    }

    /**
     * 数据级隔离：普通会员只能访问自己的数据。
     * uid 为空说明是服务间内部调用（Feign 不走网关，没有身份头），放行；
     * 有 uid 且不是店长、又不是本人，直接拒绝。
     */
    private void checkSelf(Long uid, String role, Long targetId) {
        if (uid == null) {
            return;
        }
        if (AuthConst.ROLE_ADMIN.equals(role)) {
            return;
        }
        if (!uid.equals(targetId)) {
            throw new BizException(403, "无权查看他人的会员信息");
        }
    }
}
