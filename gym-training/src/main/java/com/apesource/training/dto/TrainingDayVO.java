package com.apesource.training.dto;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 训练日（计划详情里的 Day1 / Day2 …）
 */
@Data
public class TrainingDayVO implements Serializable {
    private Long id;
    private Integer dayNo;
    private String title;
    /** true = 休息日，没有动作 */
    private Boolean rest;
    /** 热身动作（可能为空列表） */
    private List<TrainingWarmupVO> warmups;
    private List<TrainingItemVO> actions;
}