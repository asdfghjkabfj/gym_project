package com.apesource.training.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 训练日：计划下的 Day1 / Day2 …；休息日 is_rest = 1，没有动作明细
 */
@Data
@TableName("training_plan_day")
public class TrainingPlanDay implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long planId;
    /** 第几训练日（Day N） */
    private Integer dayNo;
    /** 训练日主题，如 胸+肩中束+三头 */
    private String title;
    /** 0训练日 1休息日 */
    private Integer isRest;
}