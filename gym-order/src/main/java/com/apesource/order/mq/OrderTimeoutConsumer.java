package com.apesource.order.mq;

import com.apesource.order.domain.Orders;
import com.apesource.order.mapper.OrdersMapper;
import com.apesource.order.service.impl.OrderCloser;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 超时关单的消费者：收到「到点检查」的消息，判断这单要不要关。
 *
 * 三条铁律，缺一条都会出乱子：
 *
 *   ① 不能盲信消息。消息只说「订单 37 该检查了」，不代表 37 现在还没付。
 *      用户可能在第 14 分 59 秒付了款，消息 15 分整才到——必须现查库。
 *
 *   ② 必须幂等。RocketMQ 只保证至少一次，同一条消息可能来两遍；
 *      加上订单服务自己也在跑定时任务兜底，两条路径可能同时碰同一单。
 *      所以关单逻辑里要先看状态（见 OrderCloser.closeOne 开头的二次确认）。
 *
 *   ③ 不够时间就补发，别硬关。4.x 没有 15 分钟档，第一段只能选 10 分钟。
 *      10 分钟到了发现还差 5 分钟，就再发一条 5 分钟的，两段接力凑够。
 *      这样既避开了档位限制，又不会把「第 12 分钟才付款」的用户误伤。
 *
 * 消费失败（比如商品服务暂时不通，回库存失败）返回 RECONSUME_LATER 让 Broker 重投，
 * 默认最多 16 次，还不行就进死信队列 %DLQ%gym-order-timeout-consumer-group。
 */
@Component
public class OrderTimeoutConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutConsumer.class);

    private final OrdersMapper ordersMapper;
    private final OrderCloser orderCloser;
    private final OrderTimeoutProducer timeoutProducer;

    @Value("${rocketmq.name-server:127.0.0.1:9876}")
    private String nameServer;

    /** 付款时限（分钟），和下单、定时任务共用同一个配置 */
    @Value("${gym.order.pay-timeout-minutes:15}")
    private int payTimeoutMinutes;

    private DefaultMQPushConsumer consumer;

    public OrderTimeoutConsumer(OrdersMapper ordersMapper, OrderCloser orderCloser,
                                OrderTimeoutProducer timeoutProducer) {
        this.ordersMapper = ordersMapper;
        this.orderCloser = orderCloser;
        this.timeoutProducer = timeoutProducer;
    }

    @PostConstruct
    public void start() {
        consumer = new DefaultMQPushConsumer(MqConstants.GROUP_TIMEOUT_CONSUMER);
        consumer.setNamesrvAddr(nameServer);
        // 演示阶段从头消费，避免「服务重启前发的消息没人管」
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.registerMessageListener((MessageListenerConcurrently) (List<MessageExt> msgs, ConsumeConcurrentlyContext ctx) -> {
            for (MessageExt msg : msgs) {
                try {
                    handle(msg);
                } catch (Exception e) {
                    log.error("[MQ] 处理超时消息失败，交给 Broker 重投：{}", e.getMessage(), e);
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            }
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });

        try {
            // subscribe 也会抛 MQClientException（Broker 连不上时），所以一起放进 try
            // 只订阅超时 tag，别的消息（将来可能有的）不归它管
            consumer.subscribe(MqConstants.TOPIC_ORDER, MqConstants.TAG_TIMEOUT);
            consumer.start();
            log.info("[MQ] 超时关单消费者已启动，group={} topic={} tag={}",
                    MqConstants.GROUP_TIMEOUT_CONSUMER, MqConstants.TOPIC_ORDER, MqConstants.TAG_TIMEOUT);
        } catch (Exception e) {
            // 起不来就退化成「只有定时任务兜底」，服务照常提供下单
            log.error("[MQ] 超时关单消费者启动失败（不影响下单，由定时任务兜底）：{}", e.getMessage());
        }
    }

    private void handle(MessageExt msg) {
        String body = new String(msg.getBody(), StandardCharsets.UTF_8);
        Long orderId;
        try {
            orderId = Long.parseLong(body.trim());
        } catch (NumberFormatException e) {
            log.warn("[MQ] 消息体不是订单号，丢弃：{}", body);
            return;
        }

        // 铁律①：现查库，不看消息里的任何"状态快照"
        Orders order = ordersMapper.selectById(orderId);
        if (order == null) {
            log.warn("[MQ] 订单 {} 不存在（可能下单事务回滚了），跳过", orderId);
            return;
        }
        if (order.getStatus() == null || order.getStatus() != 0) {
            log.info("[MQ] 订单 {} 当前状态={}，不需要关单", orderId, order.getStatus());
            return;
        }

        long elapsed = Duration.between(order.getCreateTime(), LocalDateTime.now()).getSeconds();
        long timeoutSeconds = payTimeoutMinutes * 60L;

        // 铁律③：还没到点就补发，不硬关
        if (elapsed < timeoutSeconds) {
            long remain = timeoutSeconds - elapsed;
            log.info("[MQ] 订单 {} 已等待 {} 秒，还差 {} 秒才到 {} 分钟，补发检查",
                    orderId, elapsed, remain, payTimeoutMinutes);
            timeoutProducer.sendRemainCheck(orderId, remain);
            return;
        }

        // 到点了，关——closeOne 内部还会再确认一次状态，重复调用不会重复回库存
        orderCloser.closeOne(order);
        log.info("[MQ] 订单 {} 超时未支付，已自动关闭（等待 {} 秒）", orderId, elapsed);
    }

    @PreDestroy
    public void stop() {
        if (consumer != null) {
            try {
                consumer.shutdown();
                log.info("[MQ] 超时关单消费者已关闭");
            } catch (Exception ignored) {
            }
        }
    }
}