package com.apesource.course.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 课程模板：只描述"什么课"，具体哪天几点上课是 course_schedule 的事 */
@Data
@TableName("course")
public class Course implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    /** 1初级 2中级 3高级 */
    private Integer difficulty;
    private Integer duration;
    private BigDecimal price;
    private String intro;
    /** 0停用 1启用 */
    private Integer status;
    private LocalDateTime createTime;
}
