package com.apesource.course;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 课程服务启动类（8081）
 * 服务名 service-course，订单服务通过 Feign 调它来"占名额"。
 */
@SpringBootApplication
@EnableDiscoveryClient
@MapperScan("com.apesource.course.mapper")
public class CourseApplication {

    public static void main(String[] args) {
        SpringApplication.run(CourseApplication.class, args);
    }
}
