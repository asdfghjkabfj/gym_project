package com.apesource.training.dto;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 训练计划列表项（选择训练计划弹层 / 推荐列表用）
 */
@Data
public class TrainingPlanVO implements Serializable {
    private Long id;
    private String title;
    private String subtitle;
    private List<String> tags;
    private String rhythm;
    private Integer durationMin;
    private String coach;
    /** 训练日数量（不含休息日） */
    private Integer dayCount;
    /** 动作数量（去重后的动作数） */
    private Integer actionCount;
    /** 当前登录会员是否正在练这套计划 */
    private Boolean selected;
}