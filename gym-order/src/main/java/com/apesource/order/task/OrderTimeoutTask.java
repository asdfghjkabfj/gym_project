package com.apesource.order.task;

import com.apesource.order.service.IOrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 待支付订单超时关闭（定时任务）。
 *
 * 解决的是这么个问题：下单时库存已经扣了，用户不付钱的话这单会一直挂在"待支付"，
 * 库存等于被永久占住。真实业务会给 15 分钟付款时间，超时就自动取消并回库存。
 *
 * 用 fixedDelay 而不是 fixedRate：上一轮没跑完不会再叠一轮，避免同一个服务多线程抢同一批单。
 * 多实例部署的话这里得加重试/分布式锁（比如 Redis 的 SETNX 抢执行权），单机演示不需要。
 */
@Component
public class OrderTimeoutTask {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutTask.class);

    private final IOrderService orderService;

    public OrderTimeoutTask(IOrderService orderService) {
        this.orderService = orderService;
    }

    @Scheduled(initialDelay = 30000, fixedDelayString = "${gym.order.sweep-interval-ms:60000}")
    public void sweep() {
        // ① 关闭超时未支付订单
        try {
            int n = orderService.closeExpiredOrders(null);
            if (n > 0) {
                log.info("[定时任务] 关闭超时未支付订单 {} 笔", n);
            }
        } catch (Exception e) {
            // 定时任务里异常必须自己吞掉，否则一次失败线程就停了
            log.error("[定时任务] 关闭超时订单出错：{}", e.getMessage(), e);
        }

        // ② 把已经上完的预约标成已完成（两个任务放在同一轮里，少开一个定时器）
        try {
            int m = orderService.finishExpiredBookings(null);
            if (m > 0) {
                log.info("[定时任务] 过期预约标记完成 {} 条", m);
            }
        } catch (Exception e) {
            log.error("[定时任务] 标记过期预约出错：{}", e.getMessage(), e);
        }
    }
}
