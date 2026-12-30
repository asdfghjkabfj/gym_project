package com.apesource.order.service.impl;

import com.apesource.common.BizException;
import com.apesource.common.Result;
import com.apesource.order.domain.OrderItem;
import com.apesource.order.domain.Orders;
import com.apesource.order.feign.ShopClient;
import com.apesource.order.mapper.OrderItemMapper;
import com.apesource.order.mapper.OrdersMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 关闭单笔待支付订单。
 *
 * 为什么要单独抽一个类：定时任务 / 超时扫描是"一批单里逐单处理"，
 * 每单都要独立提交，一单失败不能把整批回滚掉。
 * Seata 的 @GlobalTransactional 靠 Spring 代理生效，在同一个类里自调用是绕不过代理的，
 * 所以把"关一单"放在这个 bean 里，由外面循环调用，注解才真的生效。
 */
@Service
public class OrderCloser {

    private final OrdersMapper ordersMapper;
    private final OrderItemMapper orderItemMapper;
    private final ShopClient shopClient;

    public OrderCloser(OrdersMapper ordersMapper, OrderItemMapper orderItemMapper, ShopClient shopClient) {
        this.ordersMapper = ordersMapper;
        this.orderItemMapper = orderItemMapper;
        this.shopClient = shopClient;
    }

    /**
     * 关掉这一单：把明细里的件数还给商品服务，再把订单改成已取消。
     * 两个库，所以走全局事务——库存还了、状态没改（或者反过来）都会一起回滚。
     */
    @GlobalTransactional(name = "gym-close-expired-order", rollbackFor = Exception.class)
    @Transactional(rollbackFor = Exception.class)
    public void closeOne(Orders order) {
        /*
         * 幂等保险：现在有两条路径会调这个方法——定时任务扫表、MQ 延迟消息到点，
         * 两条路径完全独立，完全可能同时盯上同一张单。更别说 MQ 本身还会重复投递。
         * 进来先按 id 查一次最新状态，已经不是「待支付」就直接返回，
         * 否则会出现「库存回两次、订单变负数」这种没法解释的 bug。
         */
        Orders latest = ordersMapper.selectById(order.getId());
        if (latest == null || latest.getStatus() == null || latest.getStatus() != 0) {
            return;
        }
        order = latest;

        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getOrderId, order.getId()));
        for (OrderItem item : items) {
            Result<Void> r = shopClient.refund(item.getProductId(), item.getNum());
            if (r == null || r.getCode() == null || r.getCode() != 200) {
                throw new BizException("回库存失败：" + (r == null ? "商品服务无响应" : r.getMessage()));
            }
        }
        order.setStatus(2);
        ordersMapper.updateById(order);
        System.out.println(">>> [订单] 超时关闭 " + order.getOrderNo() + "，回库存 " + items.size() + " 项");
    }
}
