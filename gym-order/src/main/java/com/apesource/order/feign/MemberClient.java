package com.apesource.order.feign;

import com.apesource.common.Result;
import com.apesource.common.dto.MemberCardDTO;
import com.apesource.common.dto.MemberDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 会员服务客户端。
 * 注意 @FeignClient 里写的是 Nacos 中的服务名 service-member，不是 IP:端口。
 */
@FeignClient("service-member")
public interface MemberClient {

    /** 扣一次课（老接口，不知道扣哪张卡） */
    @PostMapping("/member/deduct")
    Result<Void> deduct(@RequestParam("memberId") Long memberId);

    // ================== 钱包（一个会员一个余额） ==================

    /** 钱包支付：买卡、付商品订单、散客约课都用它（type 记流水类型，refId 指向单据） */
    @PostMapping("/member/wallet/pay")
    Result<java.math.BigDecimal> payByWallet(@RequestParam("memberId") Long memberId,
                                             @RequestParam("amount") java.math.BigDecimal amount,
                                             @RequestParam(value = "type", required = false) Integer type,
                                             @RequestParam(value = "refId", required = false) Long refId,
                                             @RequestParam(value = "remark", required = false) String remark);

    /** 钱包退款：订单退款、取消散客约课退回 */
    @PostMapping("/member/wallet/refund")
    Result<java.math.BigDecimal> refundToWallet(@RequestParam("memberId") Long memberId,
                                                @RequestParam("amount") java.math.BigDecimal amount,
                                                @RequestParam(value = "type", required = false) Integer type,
                                                @RequestParam(value = "refId", required = false) Long refId,
                                                @RequestParam(value = "remark", required = false) String remark);

    /** 查钱包余额（提示"还差多少"时用） */
    @GetMapping("/member/{id}/wallet")
    Result<java.math.BigDecimal> wallet(@PathVariable("id") Long memberId);

    /** 退一次课（老接口） */
    @PostMapping("/member/refund")
    Result<Void> refund(@RequestParam("memberId") Long memberId);

    /** 查会员的卡列表：约课前挑一张"有效、有次数、没过期"的卡 */
    @GetMapping("/member/{id}/cards")
    Result<List<MemberCardDTO>> cards(@PathVariable("id") Long memberId);

    /** 会员简化信息（昵称等），后台预约列表展示"谁约的" */
    @GetMapping("/member/{id}/simple")
    Result<MemberDTO> detail(@PathVariable("id") Long memberId);

    /** 扣指定卡的 1 次课 */
    @PostMapping("/member/card/{cardId}/deduct")
    Result<Void> deductByCard(@PathVariable("cardId") Long cardId);

    /** 退指定卡的 1 次课 */
    @PostMapping("/member/card/{cardId}/refund")
    Result<Void> refundByCard(@PathVariable("cardId") Long cardId);

    /** 卡余额支付：返回扣完后的余额；余额不足会返回 code=500，由调用方抛异常回滚 */
    @PostMapping("/member/card/{cardId}/pay")
    Result<java.math.BigDecimal> payByCard(@PathVariable("cardId") Long cardId,
                                           @RequestParam("amount") java.math.BigDecimal amount);

    /** 退款回余额：把已支付的钱退回原卡，返回退款后的余额 */
    @PostMapping("/member/card/{cardId}/refund-amount")
    Result<java.math.BigDecimal> refundAmountByCard(@PathVariable("cardId") Long cardId,
                                                    @RequestParam("amount") java.math.BigDecimal amount);

    /** 买课包后开课包卡：次数 = 课包次数，有效期 = 今天 + validDays 天（服务端算） */
    @PostMapping("/member/{memberId}/course-card")
    Result<Void> openCourseCard(@PathVariable("memberId") Long memberId,
                                @RequestParam("cardName") String cardName,
                                @RequestParam("totalCount") Integer totalCount,
                                @RequestParam("validDays") Integer validDays);
}
