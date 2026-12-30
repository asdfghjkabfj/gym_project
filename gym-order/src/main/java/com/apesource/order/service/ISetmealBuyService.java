package com.apesource.order.service;

import java.math.BigDecimal;

/**
 * 课包（套餐）购买：跨课程服务和会员服务的组合操作。
 * 放在订单服务是因为它本来就同时持有 CourseClient 和 MemberClient，
 * 也是 Seata 的 TM（发起方），不用再给课程服务加一套 Feign 依赖。
 */
public interface ISetmealBuyService {

    /**
     * 买课包：查课包 -> 校验起售/价格 -> 扣会员钱包 -> 开课包卡。
     * 扣钱在 member 库、开卡也在 member 库，课包数据在 course 库，
     * 用 @GlobalTransactional 兜住，任一步失败整笔回滚。
     *
     * @return 扣款后会员钱包的余额
     */
    BigDecimal buySetmeal(Long memberId, Long setmealId);
}
