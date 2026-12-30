package com.apesource.course.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 排课：一节具体的课。
 * capacity 总名额、booked 已约人数——约课就是给 booked 加 1，名额满了就拒绝。
 */
@Data
@TableName("course_schedule")
public class CourseSchedule implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long coachId;
    private LocalDateTime startTime;
    private Integer duration;
    private BigDecimal price;
    /** 总名额 */
    private Integer capacity;
    /** 已约人数 */
    private Integer booked;
    /** 0未开放 1可预约 2已结束 */
    private Integer status;
    private LocalDateTime createTime;
}
