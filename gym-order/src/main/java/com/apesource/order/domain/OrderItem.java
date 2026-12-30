package com.apesource.order.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/** 订单明细：一条订单里买了哪些商品 */
@Data
@TableName("order_item")
public class OrderItem implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orderId;
    private Long productId;
    /** 下单时的商品名快照，商品改名后历史订单不受影响 */
    private String productName;
    private BigDecimal price;
    private Integer num;
    private BigDecimal amount;
}
