package com.apesource.shop.service;

import com.apesource.common.PageResult;
import com.apesource.shop.domain.Category;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

public interface ICategoryService extends IService<Category> {

    /** 前台/商城筛选用的启用分类 */
    List<Category> listEnabled(Integer type);

    /** 后台分页（含停用的） */
    PageResult<Category> pageForAdmin(long page, long size, String keyword, Integer type);

    /** 新增或编辑：id 为空是新增 */
    Category saveCategory(Category form);

    /** 启用(1)/停用(0) */
    void changeStatus(Long id, Integer status);

    /** 删除分类：分类下还有商品就拒绝删，避免商品挂在一个不存在的分类上 */
    void removeCategory(Long id);
}
