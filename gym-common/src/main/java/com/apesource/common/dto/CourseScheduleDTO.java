package com.apesource.common.dto;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 排课（某一节具体的课）—— 订单服务通过 Feign 调课程服务时，拿的就是这个对象。
 * 注意它只是"传输用"的壳子，真正的表在 gym-course 服务里，别的服务不许直接查那张表。
 */
@Data
public class CourseScheduleDTO implements Serializable {

    private Long id;
    /** 课程模板id */
    private Long courseId;
    /** 课程名，如"减脂塑形" */
    private String courseName;
    /** 教练id */
    private Long coachId;
    private String coachName;
    /** 开课时间 */
    private LocalDateTime startTime;
    /** 时长（分钟） */
    private Integer duration;
    /** 单节价格（买卡之外的散客价） */
    private Double price;
    /** 总名额 */
    private Integer capacity;
    /** 已约人数 */
    private Integer booked;
    /** 状态：0 未开放 1 可预约 2 已满 3 已结束 */
    private Integer status;
}
