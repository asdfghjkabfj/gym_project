package com.apesource.order.mq;

import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.common.message.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 发「到点了，看看这单要不要关」的延迟消息。
 *
 * 为什么用延迟消息而不是定时任务：
 *   定时任务是「每隔一分钟把所有待支付单扫一遍」，订单量一大就是全表扫；
 *   延迟消息是「下单时预约一个闹钟，到点只叫醒这一单」，跟订单量无关。
 *
 * 为什么默认只发 10 分钟那档：
 *   付款时限是 15 分钟，但 4.x 的 18 个档位里没有 15 分钟（…9m 10m 20m 30m…）。
 *   选 10 分钟是「宁可早点来检查，也不晚点」——早到了发现还没超时，
 *   消费者会按剩余时间再补发一条，两段接力凑够 15 分钟。见 OrderTimeoutConsumer。
 *
 * 发消息失败怎么办：吞掉，只打日志。
 *   单已经下成了，不能因为 MQ 抽风就让用户看到「下单失败」。
 *   这条消息丢了，那张单会由 OrderTimeoutTask 兜底关掉（只是没那么及时）。
 */
@Component
public class OrderTimeoutProducer {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutProducer.class);

    private final DefaultMQProducer producer;

    /** 第一段延迟档位，默认 14 = 10 分钟 */
    @Value("${gym.order.mq-delay-level:14}")
    private int firstDelayLevel;

    public OrderTimeoutProducer(DefaultMQProducer producer) {
        this.producer = producer;
    }

    /**
     * 下单成功后调用。参数只要订单 id，消费者自己去库里查状态——
     * 消息里不放「这单是待支付」这种会过期的快照，只放一个 id 当线索。
     */
    public void sendTimeoutCheck(Long orderId) {
        send(orderId, firstDelayLevel, "首段");
    }

    /**
     * 消费者发现「还没到点」时，按剩余时间补发一条。
     * 比如 10 分钟那条到了、发现离 15 分钟还差 5 分钟，就补一条 5 分钟档（level 9）。
     */
    public void sendRemainCheck(Long orderId, long remainSeconds) {
        int level = MqConstants.pickDelayLevel(remainSeconds);
        if (level <= 0) {
            log.warn("[MQ] 订单 {} 剩余 {} 秒超出最大档位，放弃补发", orderId, remainSeconds);
            return;
        }
        send(orderId, level, "补发");
    }

    private void send(Long orderId, int delayLevel, String stage) {
        try {
            Message msg = new Message(
                    MqConstants.TOPIC_ORDER,
                    MqConstants.TAG_TIMEOUT,
                    String.valueOf(orderId).getBytes(StandardCharsets.UTF_8));
            msg.setKeys("order-" + orderId);
            msg.setDelayTimeLevel(delayLevel);

            SendResult r = producer.send(msg);
            log.info("[MQ] {}超时检查消息已投递 orderId={} level={}({}s) status={}",
                    stage, orderId, delayLevel,
                    MqConstants.DELAY_SECONDS[delayLevel], r.getSendStatus());
        } catch (Exception e) {
            // 发不出去不算下单失败，交给定时任务兜底
            log.error("[MQ] {}超时检查消息发送失败 orderId={}：{}（将由定时任务兜底）",
                    stage, orderId, e.getMessage());
        }
    }
}