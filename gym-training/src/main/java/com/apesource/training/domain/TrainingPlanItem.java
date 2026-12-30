package com.apesource.training.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 训练日里的动作明细：做几组、每组几次、组歇多久
 */
@Data
@TableName("training_plan_item")
public class TrainingPlanItem implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long dayId;
    private Long actionId;
    private Integer sort;
    /** 每组次数，逗号分隔：15,12,10,8 表示 4 组，每组目标次数不同；长度 = 组数 */
    private String sets;
    /** 目标 RM 展示文案（可写区间，如 10-12）；为空时前端按 sets 展示 */
    private String rm;
    /** 组歇（秒） */
    private Integer restSec;
    /** 0普通动作 1巨型组（相邻同类型动作组内无间歇） */
    private Integer groupType;
    /** 备注，如 每组 60 秒 */
    private String tip;
}