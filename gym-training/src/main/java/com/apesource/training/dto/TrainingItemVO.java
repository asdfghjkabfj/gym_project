package com.apesource.training.dto;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 训练日里的一个动作：做几组、每组几次（RM）、组歇多久
 */
@Data
public class TrainingItemVO implements Serializable {
    private Long id;
    private Long actionId;
    private String name;
    private String part;
    private String equipment;
    private String intro;
    private Integer sort;
    /** 每组目标次数，如 [15, 12, 10, 8] 表示 4 组 */
    private List<Integer> sets;
    /** 组数 = sets.size() */
    private Integer setsCount;
    /** 组歇（秒） */
    private Integer restSec;
    /** 目标 RM 展示文案（可写区间，如 10-12）；为空时前端用 sets 展示 */
    private String rm;
    /** 0普通动作 1巨型组（相邻同类型动作组内无间歇） */
    private Integer groupType;
    private String tip;
}