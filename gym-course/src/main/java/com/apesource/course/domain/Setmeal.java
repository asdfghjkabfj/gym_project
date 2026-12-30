package com.apesource.course.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 课包（套餐）。对应老师清单里的「套餐管理」：
 * 外卖的套餐是"几个菜打包一起卖"，健身房的套餐是"几次私教课打包一起卖"，
 * 结构完全同构——套餐主表 + 套餐明细，明细里挂课程和次数。
 */
@Data
@TableName("setmeal")
public class Setmeal implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private BigDecimal price;
    /**
     * 卡类型：1 次数卡（买了得 N 次），2 时长卡（买了在有效期内不限次，月卡/季卡/年卡都是这种）。
     * 时长卡的 totalTimes 记 0，买完开出来的卡 remainCount = -1，扣次逻辑看到 -1 就不递减。
     */
    private Integer type;
    /** 总次数：次数卡是可用次数；时长卡固定 0（不限次） */
    private Integer totalTimes;
    /** 有效天数 */
    private Integer validDays;
    private String description;
    /** 0停售 1起售 */
    private Integer status;
    @TableLogic
    private Integer deleted;
    private LocalDateTime createTime;
}
