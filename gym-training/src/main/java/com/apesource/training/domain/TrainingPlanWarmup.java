package com.apesource.training.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 训练日的热身动作：如 弹力带绕肩 2 组 × 12-15 次
 */
@Data
@TableName("training_plan_warmup")
public class TrainingPlanWarmup implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long dayId;
    private Integer sort;
    private String name;
    /** 组次文案，如 2 组 × 12-15 次 */
    private String setsText;
}