package com.apesource.member.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 钱包流水。余额每动一次就记一条：谁、因为什么、动了多少、动完还剩多少。
 * amount 带正负号：正数是入账（充值 / 退款），负数是出账（买卡 / 消费）。
 */
@Data
@TableName("wallet_log")
public class WalletLog implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long memberId;
    /** 1充值 2买卡 3商城消费 4约课消费 5商品退款 6约课退款 */
    private Integer bizType;
    /** 变动金额：正数入账，负数出账 */
    private BigDecimal amount;
    /** 变动后的余额，方便对账时逐条推算 */
    private BigDecimal balanceAfter;
    /** 关联业务ID：卡项 / 订单 / 排课 / 预约 */
    private Long refId;
    private String remark;
    private LocalDateTime createTime;
}
