package com.apesource.common.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 课包（套餐）摘要，课程服务返回给订单/前端用的跨服务传输对象。
 * 订单服务买课包时先拿它校验"是否起售、价格多少、含几次课、有效期几天"，
 * 再调会员服务扣余额 + 开卡。
 */
@Data
public class SetmealDTO implements Serializable {
    private Long id;
    private String name;
    private BigDecimal price;
    /** 1 次数卡 / 2 时长卡（不限次，月卡季卡年卡） */
    private Integer type;
    /** 总次数：次数卡与它一致；时长卡固定 0（会员卡里记 -1 表示不限次） */
    private Integer totalTimes;
    /** 有效天数 */
    private Integer validDays;
    private String description;
    /** 0停售 1起售 */
    private Integer status;
    private LocalDateTime createTime;
}
