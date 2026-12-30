package com.apesource.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 网关服务。整个系统对外只有这一个端口（7000），
 * 前端不用再记 8071/8081/8082/8091，也不用自己处理跨域。
 */
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
