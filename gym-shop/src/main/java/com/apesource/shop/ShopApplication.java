package com.apesource.shop;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 商品服务启动类（8082）
 * 服务名 service-shop，订单服务下单时通过 Feign 调它扣库存。
 */
@SpringBootApplication
@EnableDiscoveryClient
@MapperScan("com.apesource.shop.mapper")
public class ShopApplication {

    public static void main(String[] args) {
        SpringApplication.run(ShopApplication.class, args);
    }
}
