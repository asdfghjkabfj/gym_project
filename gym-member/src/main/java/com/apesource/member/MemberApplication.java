package com.apesource.member;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 会员服务启动类（8071）
 * 服务名 service-member，注册到 Nacos，别的服务按这个名字找它。
 */
@SpringBootApplication
@EnableDiscoveryClient
@MapperScan("com.apesource.member.mapper")
public class MemberApplication {

    public static void main(String[] args) {
        SpringApplication.run(MemberApplication.class, args);
    }
}
