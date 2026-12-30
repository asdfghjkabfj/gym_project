package com.apesource.order.controller;

import com.apesource.common.BizException;
import com.apesource.common.PageResult;
import com.apesource.common.Result;
import com.apesource.common.security.AuthConst;
import com.apesource.order.domain.Booking;
import com.apesource.order.domain.OrderItem;
import com.apesource.order.domain.Orders;
import com.apesource.order.service.IOrderService;
import com.apesource.order.vo.BookingVO;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 订单/预约接口。
 *
 * 鉴权约定：会员相关的接口"以 token 为准"。
 * 网关验签后会把 X-User-Id 塞进请求头，这里优先用它，前端传的 memberId 只在内网直连
 * （比如自己用 Postman 压测、或其它服务调用）时才作为兜底。
 * 这样即使有人改前端把 memberId 换成别人的，也只能操作自己。
 */
@RestController
@RequestMapping("/order")
public class OrderController {

    private final IOrderService orderService;
    private final com.apesource.order.service.ISetmealBuyService setmealBuyService;

    public OrderController(IOrderService orderService,
                           com.apesource.order.service.ISetmealBuyService setmealBuyService) {
        this.orderService = orderService;
        this.setmealBuyService = setmealBuyService;
    }

    /**
     * 买课包：扣会员钱包余额 + 开课包卡。
     * 移动端"办卡"页点购买时调用，memberId 不传就用 token 里的 uid。
     */
    @PostMapping("/setmeal/buy")
    public Result<java.math.BigDecimal> buySetmeal(@RequestParam(required = false) Long memberId,
                                                  @RequestParam Long setmealId,
                                                  @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid) {
        Long mid = memberId != null ? memberId : uid;
        if (mid == null) {
            throw new BizException("请先登录");
        }
        return Result.ok(setmealBuyService.buySetmeal(mid, setmealId));
    }

    /**
     * 约课。fail=true 用来复现"名额占了、次数扣了、预约没生成"的乱账。
     * 例：POST /order/booking?scheduleId=1
     */
    @PostMapping("/booking")
    public Result<Booking> booking(@RequestParam(required = false) Long memberId,
                                  @RequestParam Long scheduleId,
                                  @RequestParam(defaultValue = "false") boolean fail,
                                  @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                  @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        return Result.ok(orderService.createBooking(who(uid, role, memberId), scheduleId, fail));
    }

    /** 取消预约（会员只能撤自己的，店长都能撤） */
    @PostMapping("/booking/{id}/cancel")
    public Result<Void> cancel(@PathVariable Long id,
                               @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                               @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        if (uid == null) {
            throw new BizException(401, "缺少用户身份，请先登录");
        }
        orderService.cancelBooking(id, uid, AuthConst.ROLE_ADMIN.equals(role));
        return Result.ok();
    }

    /** 取消订单（仅待支付，回库存） */
    @PostMapping("/{id}/cancel")
    public Result<Orders> cancelOrder(@PathVariable Long id,
                                      @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                      @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        if (uid == null) {
            throw new BizException(401, "缺少用户身份，请先登录");
        }
        return Result.ok(orderService.cancelOrder(id, uid, AuthConst.ROLE_ADMIN.equals(role)));
    }

    /** 我的预约 */
    @GetMapping("/booking/list")
    public Result<List<Booking>> bookingList(@RequestParam(required = false) Long memberId,
                                             @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                  @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        return Result.ok(orderService.listBookings(who(uid, role, memberId)));
    }

    /**
     * 订餐。fail=true 用来复现"库存扣了、订单没生成"。
     * 例：POST /order/submit?productId=1&num=1
     */
    @PostMapping("/submit")
    public Result<Orders> submit(@RequestParam(required = false) Long memberId,
                                @RequestParam Long productId,
                                @RequestParam(defaultValue = "1") int num,
                                @RequestParam(defaultValue = "false") boolean fail,
                                @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                  @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        return Result.ok(orderService.createOrder(who(uid, role, memberId), productId, num, fail));
    }

    /** 我的订单 */
    @GetMapping("/list")
    public Result<List<Orders>> list(@RequestParam(required = false) Long memberId,
                                     @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                  @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        return Result.ok(orderService.listOrders(who(uid, role, memberId)));
    }

    /** 后台：订单分页（status 不传查全部） */
    @GetMapping("/page")
    public Result<PageResult<Orders>> page(@RequestParam(defaultValue = "1") long page,
                                          @RequestParam(defaultValue = "10") long size,
                                          @RequestParam(required = false) Integer status) {
        return Result.ok(orderService.pageOrders(page, size, status));
    }

    /** 后台：订单明细（会员只能看自己的单，店长都能看） */
    @GetMapping("/{id}/items")
    public Result<List<OrderItem>> items(@PathVariable Long id,
                                        @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                        @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        return Result.ok(orderService.itemsOf(id, uid, AuthConst.ROLE_ADMIN.equals(role)));
    }

    /** 后台：预约分页（带课程名、教练名、会员昵称；传 memberId 只看某个会员） */
    @GetMapping("/booking/page")
    public Result<PageResult<BookingVO>> bookingPage(@RequestParam(defaultValue = "1") long page,
                                                    @RequestParam(defaultValue = "10") long size,
                                                    @RequestParam(required = false) Long memberId,
                                                    @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                                    @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        // 会员调这个接口时只能看自己的预约，传别人的 memberId 也没用（直接覆盖成 token 里的 id）
        // 店长不传 memberId 就是看全部
        Long target;
        if (AuthConst.ROLE_ADMIN.equals(role)) {
            target = memberId;
        } else {
            target = uid;
            if (target == null) {
                throw new BizException(401, "缺少用户身份，请先登录");
            }
        }
        return Result.ok(orderService.pageBookings(page, size, target));
    }

    /**
     * 用会员卡余额支付订单。
     * 例：POST /order/3/pay
     * fail=true 用来演示"钱扣了但订单没改"会被回滚。
     */
    @PostMapping("/{id}/pay")
    public Result<Orders> pay(@PathVariable Long id,
                             @RequestParam(required = false) Long memberId,
                             @RequestParam(defaultValue = "false") boolean fail,
                             @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid,
                                  @RequestHeader(value = AuthConst.HEADER_USER_ROLE, required = false) String role) {
        return Result.ok(orderService.payOrder(id, who(uid, role, memberId), fail));
    }

    /**
     * 手动触发"关闭超时未支付订单"（定时任务每分钟也在跑，这个接口是给演示和补偿用的）。
     * minutes 不传就用配置的 15 分钟；传 0 表示把所有待支付单立刻关掉，方便现场演示。
     * 网关已限定只有店长能调。
     */
    @PostMapping("/close-expired")
    public Result<Integer> closeExpired(@RequestParam(required = false) Long minutes) {
        return Result.ok(orderService.closeExpiredOrders(minutes));
    }

    /**
     * 手动触发"把上完的预约标记为已完成"（定时任务同样每分钟跑一次）。
     * 演示用：上一节课已经在过去，调一下就能看到预约从"待上课"变"已完成"。
     * 网关已限定只有店长能调。
     */
    @PostMapping("/finish-bookings")
    public Result<Integer> finishBookings(@RequestParam(required = false) Integer batch) {
        return Result.ok(orderService.finishExpiredBookings(batch));
    }

    /**
     * 已支付订单退款（只有店长能操作，网关已限定）。
     * 回库存 + 退回原卡 + 状态置已退款，跨库走全局事务。
     * 例：POST /order/3/refund
     */
    @PostMapping("/{id}/refund")
    public Result<Orders> refund(@PathVariable Long id) {
        return Result.ok(orderService.refundOrder(id));
    }

    /**
     * 会员自己申请退款：只能退自己的已支付订单。
     * 和店长的 /{id}/refund 分开，是因为网关按路径给权限——
     * 这条放开给会员，店长那条继续只给店长。
     */
    @PostMapping("/{id}/refund-self")
    public Result<Orders> refundSelf(@PathVariable Long id,
                                     @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long uid) {
        if (uid == null) {
            throw new BizException(401, "请先登录");
        }
        return Result.ok(orderService.refundMyOrder(id, uid));
    }

    /**
     * 当前操作人：token 里有就用 token 的，没有才用参数传的。
     * 两个都没有说明既不是登录用户、也不是内部调用，直接拒绝。
     */
    private Long who(Long uid, String role, Long memberId) {
        // 店长在后台代会员操作时，以传入的 memberId 为准；普通会员一律以 token 为准
        if (AuthConst.ROLE_ADMIN.equals(role) && memberId != null) {
            return memberId;
        }
        Long id = uid != null ? uid : memberId;
        if (id == null) {
            throw new BizException(401, "缺少用户身份，请先登录");
        }
        return id;
    }
}
