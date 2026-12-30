package com.apesource.shop.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商品。stock 是库存，下单时扣减——和排课名额一样，
 * 用"带条件的 UPDATE"防止扣成负数。
 */
@Data
@TableName("product")
public class Product implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    /** 1健身餐 2补剂 3周边 */
    private Integer category;
    private BigDecimal price;
    private Integer stock;
    private String description;
    /** 0下架 1在售 */
    private Integer status;
    /**
     * 逻辑删除：0正常 1已删除。
     * 加了 @TableLogic 之后，所有查询自动带 deleted=0，removeById 也只是把这里置 1，
     * 订单明细里的历史商品快照不会因为商品被删而消失。
     */
    @TableLogic
    private Integer deleted;
    private LocalDateTime createTime;
}
