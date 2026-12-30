package com.apesource.order.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 订单主表 */
@Data
@TableName("orders")
public class Orders implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderNo;
    private Long memberId;
    /** 支付用的会员卡（余额支付后才有值） */
    private Long cardId;
    private BigDecimal totalAmount;
    /** 0待支付 1已支付 2已取消 3已退款 */
    private Integer status;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime payTime;
    /** 会员昵称：不在 orders 表里，后台列表查完后由会员服务补上，省得店长看"会员ID 2" */
    @TableField(exist = false)
    private String memberName;
    /** 订单商品明细：会员端列表直接展示"买了什么"，不用每单再发一次请求 */
    @TableField(exist = false)
    private List<OrderItem> items;
}
