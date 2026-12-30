package com.apesource.order.mq;

import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 把 RocketMQ 生产者交给 Spring 管。
 *
 * 只干三件事，跟原生 API 那些 demo 对比着看就明白 Spring 封装的价值：
 *   1. new 一次，全项目共用（单例），不用每次发消息都 new 一个再 start；
 *   2. 启动和关闭挂在生命周期上（Bean 创建时 start，容器关闭时 destroyMethod 调 shutdown）；
 *   3. NameServer 地址从配置文件读，不写死在代码里。
 *
 * 关键取舍：**启动失败不让服务起不来**。
 * MQ 挂了顶多超时关单退化成定时任务兜底（那个还在），下单功能不该跟着躺下。
 * 所以这里 catch 住异常只打日志，返回一个没 start 的生产者，
 * 后面真去 send 会抛异常，由调用方吞掉——坏消息是可用的降级，不是雪崩。
 */
@Configuration
public class RocketMQProducerConfig {

    private static final Logger log = LoggerFactory.getLogger(RocketMQProducerConfig.class);

    @Value("${rocketmq.name-server:127.0.0.1:9876}")
    private String nameServer;

    @Bean(destroyMethod = "shutdown")
    public DefaultMQProducer orderProducer() {
        DefaultMQProducer producer = new DefaultMQProducer(MqConstants.GROUP_PRODUCER);
        producer.setNamesrvAddr(nameServer);
        // 发消息超时：默认 3 秒，网络抖一下就失败，放宽到 5 秒
        producer.setSendMsgTimeout(5000);
        // 同步发送失败重试次数，MQ 不可用时别死磕
        producer.setRetryTimesWhenSendFailed(2);
        try {
            producer.start();
            log.info("[MQ] 生产者已启动，NameServer={}", nameServer);
        } catch (Exception e) {
            log.error("[MQ] 生产者启动失败（不影响下单，超时关单将由定时任务兜底）：{}", e.getMessage());
        }
        return producer;
    }
}