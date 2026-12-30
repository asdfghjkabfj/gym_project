package com.apesource.order.service.impl;

import com.apesource.common.BizException;
import com.apesource.common.Result;
import com.apesource.common.dto.SetmealDTO;
import com.apesource.order.feign.CourseClient;
import com.apesource.order.feign.MemberClient;
import com.apesource.order.service.ISetmealBuyService;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * 课包购买。
 *
 * 为什么放在订单服务：课程服务只管"课包卖了什么"，会员服务只管"卡和钱"，
 * 真正把两件事串起来的是订单服务——它本来就持有 CourseClient / MemberClient，
 * 也是 Seata 的 TM（全局事务发起方），不需要再给课程服务加一套 Feign 依赖。
 *
 * 事务边界：扣余额和开卡都在 member 库，课包数据在 course 库（只读）。
 * 用 @GlobalTransactional 兜住，开卡失败时扣掉的钱会由 TC 回滚回去。
 */
@Service
public class SetmealBuyServiceImpl implements ISetmealBuyService {

    private final CourseClient courseClient;
    private final MemberClient memberClient;

    public SetmealBuyServiceImpl(CourseClient courseClient, MemberClient memberClient) {
        this.courseClient = courseClient;
        this.memberClient = memberClient;
    }

    @Override
    @GlobalTransactional(name = "gym-buy-setmeal", rollbackFor = Exception.class)
    @Transactional(rollbackFor = Exception.class)
    public BigDecimal buySetmeal(Long memberId, Long setmealId) {
        // ① 查课包（跨服务，只读）
        SetmealDTO setmeal = unwrap(courseClient.getSetmeal(setmealId), "查询课包失败");
        if (setmeal.getStatus() == null || setmeal.getStatus() != 1) {
            throw new BizException("该课包已停售");
        }
        if (setmeal.getPrice() == null || setmeal.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException("课包价格异常，不能下单");
        }

        // ② 同卡种去重：已经有一张同名、有效、没过期的卡就不让再买
        //    时长卡的期限是重叠的，再买一张等于白花钱，不如提示到期后再买
        java.util.List<com.apesource.common.dto.MemberCardDTO> cards =
                unwrap(memberClient.cards(memberId), "查询会员卡失败");
        if (cards != null) {
            for (com.apesource.common.dto.MemberCardDTO c : cards) {
                boolean same = c.getCardName() != null && c.getCardName().equals(setmeal.getName());
                boolean active = c.getStatus() != null && c.getStatus() == 1;
                boolean notExpired = c.getExpireDate() == null
                        || !c.getExpireDate().isBefore(java.time.LocalDate.now());
                if (same && active && notExpired) {
                    throw new BizException("你已经有一张有效的「" + setmeal.getName()
                            + "」，到期日 " + c.getExpireDate() + "，不用重复买；到期后再续卡即可");
                }
            }
        }

        // ③ 扣会员钱包（member 库）：余额是会员级的，不挑卡
        BigDecimal remain = unwrap(memberClient.payByWallet(memberId, setmeal.getPrice(), 2, setmealId, null), "余额支付失败");

        // ④ 开课包卡（member 库）：次数 = 课包次数，有效期 = 今天 + validDays
        unwrap(memberClient.openCourseCard(memberId, setmeal.getName(),
                setmeal.getTotalTimes(), setmeal.getValidDays()), "开课包卡失败");

        System.out.println(">>> [课包] 会员 " + memberId + " 购买 " + setmeal.getName()
                + " ¥" + setmeal.getPrice() + "，钱包剩余 " + remain);
        return remain;
    }

    /** Feign 返回的 Result 统一拆包：code 不是 200 就把后端的业务提示抛出去 */
    private <T> T unwrap(Result<T> r, String fallback) {
        if (r == null) {
            throw new BizException(fallback + "：服务无响应");
        }
        if (r.getCode() == null || r.getCode() != 200) {
            String msg = r.getMessage() == null || r.getMessage().isBlank() ? fallback : r.getMessage();
            throw new BizException(msg);
        }
        return r.getData();
    }
}
