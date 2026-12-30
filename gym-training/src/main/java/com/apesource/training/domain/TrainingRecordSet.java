package com.apesource.training.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 训练记录明细：某个动作的第几组，做了多少重量、多少次
 */
@Data
@TableName("training_record_set")
public class TrainingRecordSet implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long recordId;
    private Long actionId;
    /** 动作名称快照（动作库改名不影响历史记录） */
    private String actionName;
    /** 部位快照 */
    private String part;
    /** 动作在本次训练里的顺序 */
    private Integer sort;
    /** 第几组 */
    private Integer setNo;
    /** 重量 kg（自重动作记 0） */
    private BigDecimal weight;
    /** 完成次数（0 表示还没做） */
    private Integer reps;
    /** 计划目标次数，如 12 或 8-12；随心练为空 */
    private String targetReps;
}