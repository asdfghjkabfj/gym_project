package com.apesource.training.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 一次训练：计划训练（planId + dayNo 有值）或随心练（planId 为空）
 * 同一会员同时只有一条 status = 1（进行中）的记录
 */
@Data
@TableName("training_record")
public class TrainingRecord implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long memberId;
    /** 训练计划 id；随心练为空 */
    private Long planId;
    /** 计划里的第几个训练日；随心练为空 */
    private Integer dayNo;
    /** 训练标题：计划训练=当日主题，随心练=随心练 */
    private String title;
    /** 训练日期（训练日历按它归档） */
    private LocalDate trainDate;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    /** 时长（分钟） */
    private Integer durationMin;
    /** 完成组数（次数 > 0 的组） */
    private Integer totalSets;
    /** 完成总次数 */
    private Integer totalReps;
    /** 总容量 kg = Σ(重量 × 次数) */
    private BigDecimal totalVolume;
    /** 1进行中 2已完成 */
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}