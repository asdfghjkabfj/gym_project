package com.apesource.training.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 一次训练的视图：进行中的训练（随心练页面）和已完成的历史记录共用
 */
@Data
public class TrainingRecordVO implements Serializable {
    private Long id;
    private Long planId;
    private Integer dayNo;
    private String title;
    /** 计划名称（随心练为空） */
    private String planTitle;
    private LocalDate trainDate;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer durationMin;
    private Integer totalSets;
    private Integer totalReps;
    private BigDecimal totalVolume;
    /** 1进行中 2已完成 */
    private Integer status;
    /** 动作数（列表/日历不返回 actions 时用这个） */
    private Integer actionCount;
    /** 按动作分组的组记录；列表和日历接口不返回（为 null），详情/进行中接口才有 */
    private List<WorkoutActionVO> actions;

    @Data
    public static class WorkoutActionVO implements Serializable {
        private Long actionId;
        private String actionName;
        private String part;
        /** 器材（杠铃/哑铃/自重…），训练中页用来决定重量框留空时提示「自重」还是「kg」 */
        private String equipment;
        private Integer sort;
        private List<WorkoutSetVO> sets;
    }

    @Data
    public static class WorkoutSetVO implements Serializable {
        private Long id;
        private Integer setNo;
        private BigDecimal weight;
        private Integer reps;
        private String targetReps;
    }
}