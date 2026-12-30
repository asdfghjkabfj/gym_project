package com.apesource.order.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 后台预约列表的展示对象：把 booking 表里的 id 换成"张三 / 减脂塑形 / 张教练 / 明天19:00"，
 * 老板看得懂的东西。这些名字来自课程服务和会员服务，订单服务自己不存。
 */
@Data
public class BookingVO implements Serializable {
    private Long id;
    private Long memberId;
    private String memberName;
    private Long scheduleId;
    private String courseName;
    private String coachName;
    private LocalDateTime startTime;
    private Long cardId;
    /** 卡名（次卡 / 月卡 / 20次私教卡），只给前台展示用；卡被删了就是空 */
    private String cardName;
    /** 钱包支付的单节金额，0 表示扣的次卡 */
    private java.math.BigDecimal payAmount;
    /** 0待上课 1已完成 2已取消 */
    private Integer status;
    private LocalDateTime createTime;
}
