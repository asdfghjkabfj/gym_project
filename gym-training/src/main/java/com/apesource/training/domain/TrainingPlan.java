package com.apesource.training.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 训练计划主表：一套计划 = 若干训练日（Day1..DayN，可含休息日）
 */
@Data
@TableName("training_plan")
public class TrainingPlan implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 计划名，如 凯圣王-谭sir三分化 */
    private String title;
    private String subtitle;
    /** 标签，逗号分隔：官方推荐,按天循环 */
    private String tags;
    /** 训练节奏，如 练3休1（4天一周期） */
    private String rhythm;
    /** 预计时长（分钟） */
    private Integer durationMin;
    private String coach;
    private Integer sort;
    /** 0下架 1上架 */
    private Integer status;
    private LocalDateTime createTime;
}