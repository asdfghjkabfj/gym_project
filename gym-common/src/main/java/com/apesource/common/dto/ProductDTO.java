package com.apesource.common.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 商品（健身餐 / 补剂）—— 订单服务通过 Feign 调商品服务时拿这个对象。
 */
@Data
public class ProductDTO implements Serializable {

    private Long id;
    /** 商品名，如"鸡胸肉沙拉" */
    private String name;
    /** 分类：1 健身餐 2 补剂 3 周边 */
    private Integer category;
    private Double price;
    /** 库存 */
    private Integer stock;
    /** 上下架：0 下架 1 在售 */
    private Integer status;
}
