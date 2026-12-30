package com.apesource.training;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 训练服务启动类（8083）
 * 服务名 service-training，网关把 /api/training/** 转发到这里（去掉 /api）。
 * 负责：训练计划库、动作库、会员"选择训练计划"。
 */
@SpringBootApplication
@EnableDiscoveryClient
@MapperScan("com.apesource.training.mapper")
public class TrainingApplication {

    public static void main(String[] args) {
        SpringApplication.run(TrainingApplication.class, args);
    }
}