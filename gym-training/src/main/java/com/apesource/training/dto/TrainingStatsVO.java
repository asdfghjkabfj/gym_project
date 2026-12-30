package com.apesource.training.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 训练复盘统计：累计数据 + 本月 + 近 7 天 + 常用动作排行
 */
@Data
public class TrainingStatsVO implements Serializable {
    /** 累计训练次数 */
    private Integer totalCount;
    /** 累计训练天数（按日期去重） */
    private Integer totalDays;
    /** 累计完成组数 */
    private Integer totalSets;
    /** 累计完成次数 */
    private Integer totalReps;
    /** 累计总容量 kg */
    private BigDecimal totalVolume;
    /** 本月训练次数 */
    private Integer monthCount;
    /** 本月容量 kg */
    private BigDecimal monthVolume;
    /** 近 7 天训练次数 */
    private Integer weekCount;
    /** 最近一次训练日期 */
    private LocalDate lastTrainDate;
    /** 近 7 天（不含今天往前 6 天…今天），没有训练的日子 count=0 */
    private List<DayStat> week;
    /** 常用动作排行（按完成组数） */
    private List<TopAction> topActions;

    @Data
    public static class DayStat implements Serializable {
        private LocalDate date;
        private Integer count;
        private Integer sets;
        private BigDecimal volume;
    }

    @Data
    public static class TopAction implements Serializable {
        private Long actionId;
        private String name;
        private String part;
        /** 累计完成组数 */
        private Integer sets;
        /** 累计容量 kg */
        private BigDecimal volume;
        /** 历史最大重量 kg */
        private BigDecimal maxWeight;
    }
}