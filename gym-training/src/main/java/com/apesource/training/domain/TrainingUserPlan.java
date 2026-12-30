package com.apesource.training.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 会员选择的训练计划：同一会员同时只有一条 status = 1（进行中）的记录
 */
@Data
@TableName("training_user_plan")
public class TrainingUserPlan implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long memberId;
    private Long planId;
    /** 1进行中 0已结束 */
    private Integer status;
    /** 开始日期（用来推算今天是周期第几天） */
    private LocalDate startDate;
    private LocalDateTime createTime;
}