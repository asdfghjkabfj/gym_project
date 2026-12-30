package com.apesource.shop.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 商品分类。原来商品里的 category 是写死的 1/2/3，
 * 现在改成读这张表，后台能新增/改名/排序/停用/删除。
 * product.category 存的就是这里的 id，老数据 id 刚好对上，不用迁移。
 */
@Data
@TableName("category")
public class Category implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    /** 1商品分类 2课程分类，当前只用 1 */
    private Integer type;
    private Integer sort;
    /** 0停用 1启用 */
    private Integer status;
    private LocalDateTime createTime;
}
