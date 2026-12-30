package com.apesource.training.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 热身动作（训练日详情顶部的"热身"小块）
 */
@Data
public class TrainingWarmupVO implements Serializable {
    private Long id;
    private String name;
    /** 如 2 组 × 12-15 次 */
    private String setsText;
}