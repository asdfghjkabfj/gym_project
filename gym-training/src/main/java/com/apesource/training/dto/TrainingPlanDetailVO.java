package com.apesource.training.dto;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.List;

/**
 * 训练计划详情（计划详情页 / 我的当前计划）
 */
@Data
public class TrainingPlanDetailVO implements Serializable {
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

    private List<TrainingDayVO> days;

    // ---------- 以下字段只在"我的当前计划"里有值 ----------
    /** 会员已选计划的记录 id */
    private Long myPlanId;
    /** 开始日期 */
    private LocalDate startDate;
    /** 今天是周期里的第几天（Day N），按开始日期和训练日总数循环推算 */
    private Integer todayDayNo;
    /** 今天对应的训练日主题 */
    private String todayTitle;
    /** 今天是否是休息日 */
    private Boolean todayRest;
}