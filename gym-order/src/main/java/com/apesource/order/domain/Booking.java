package com.apesource.order.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/** 预约记录：会员约了哪一节排课 */
@Data
@TableName("booking")
public class Booking implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long memberId;
    private Long scheduleId;
    private Long cardId;
    /**
     * 这单从钱包扣了多少钱：0 表示扣的是次卡（cardId 有效），
     * 大于 0 表示会员没有可用次卡、按单节价用钱包付的（cardId 为空）。
     * 取消预约时按这个字段决定"退次数"还是"退钱"。
     */
    private java.math.BigDecimal payAmount;
    /** 0待上课 1已完成 2已取消 */
    private Integer status;
    private LocalDateTime createTime;
}
