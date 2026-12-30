package com.apesource.order.service;

import com.apesource.common.PageResult;
import com.apesource.order.domain.Booking;
import com.apesource.order.domain.OrderItem;
import com.apesource.order.domain.Orders;
import com.apesource.order.vo.BookingVO;

import java.util.List;

public interface IOrderService {

    /**
     * 约课：跨两个服务。
     *  ① 远程查排课（课程服务）
     *  ② 远程挑一张能扣的会员卡（会员服务）
     *  ③ 远程占名额（课程服务）
     *  ④ 远程扣这张卡的次数（会员服务）
     *  ⑤ 自己库里插预约记录（订单服务）
     *
     * @param fail 传 true 时在最后一步故意抛异常，用来复现/验证分布式事务回滚
     */
    Booking createBooking(Long memberId, Long scheduleId, boolean fail);

    /**
     * 取消预约：退名额 + 退次数（退回原卡）+ 改状态。
     * viewerId/admin 用来做归属校验：会员只能取消自己的预约，店长可以取消任意一条。
     */
    void cancelBooking(Long bookingId, Long viewerId, boolean admin);

    /**
     * 取消订单（仅待支付）：回库存 + 改状态为已取消。
     * 已支付的单不能在这里撤，钱已经进了会员卡，要走退款流程（没实现）。
     */
    Orders cancelOrder(Long orderId, Long viewerId, boolean admin);

    /**
     * 订餐：查商品 → 扣库存（商品服务）→ 写订单主表和明细（订单服务）
     *
     * @param fail 传 true 时写完订单后故意抛异常
     */
    Orders createOrder(Long memberId, Long productId, int num, boolean fail);

    /** 某个会员的预约列表 */
    List<Booking> listBookings(Long memberId);

    /** 某个会员的订单列表 */
    List<Orders> listOrders(Long memberId);

    /** 后台：订单分页（status 为空查全部） */
    PageResult<Orders> pageOrders(long page, long size, Integer status);

    /** 后台：订单明细 */
    List<OrderItem> itemsOf(Long orderId, Long viewerId, boolean admin);

    /** 后台：预约分页，带上课程名、教练名、会员昵称（memberId 传了就只看这个会员的） */
    PageResult<BookingVO> pageBookings(long page, long size, Long memberId);

    /**
     * 关闭超时未支付的订单：逐单回库存 + 改状态。
     *
     * @param minutes 超时分钟数；传 null 用配置里的值。压测/演示时可以传 0，把当前所有待支付单立刻关掉
     * @return 本次关掉多少笔
     */
    int closeExpiredOrders(Long minutes);

    /**
     * 把"已经上完"的预约从待上课标记为已完成。
     * 不处理的话，预约记录会永远挂在"待上课"，会员端排序、后台统计都不准。
     *
     * @param batch 一次最多处理多少条，null 用配置里的批量
     * @return 本次标记了多少条
     */
    int finishExpiredBookings(Integer batch);

    /**
     * 卡余额支付订单：扣会员卡余额（会员服务）→ 改订单状态为已支付（订单服务）。
     * 跨两个库，靠全局事务保证"钱扣了、订单没改"这种事不会发生。
     *
     * @param fail 传 true 时在扣款之后故意抛异常，用来演示余额被回滚
     */
    Orders payOrder(Long orderId, Long memberId, boolean fail);

    /**
     * 已支付订单退款（只有店长能操作）：回库存 + 把钱退回原卡 + 状态置为已退款(3)。
     * 三件事跨两个库，走全局事务：库存回来了钱没退、或者钱退了订单还挂着已支付，都不会发生。
     */
    Orders refundOrder(Long orderId);

    /**
     * 会员自己申请退款：先校验这单确实是他的，再走和店长一样的退款逻辑。
     * 会员端没有"改价/审批"这些动作，能做的只有"把我的已支付订单退掉"。
     */
    Orders refundMyOrder(Long orderId, Long memberId);
}
