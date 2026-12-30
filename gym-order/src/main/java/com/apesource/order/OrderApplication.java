package com.apesource.order;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 订单服务启动类（8091）
 * 服务名 service-order。它既是"发起方"（约课/下单的入口），
 * 又通过 Feign 去调服务会员和课程，所以后面 @GlobalTransactional 要加在它的方法上。
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients  // 扫描 @FeignClient 接口，生成代理实现
@EnableScheduling    // 待支付订单超时关闭的定时任务
@MapperScan("com.apesource.order.mapper")
public class OrderApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderApplication.class, args);
    }
}
