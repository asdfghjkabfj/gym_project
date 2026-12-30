package com.apesource.shop.controller;

import com.apesource.common.PageResult;
import com.apesource.common.Result;
import com.apesource.shop.domain.Category;
import com.apesource.shop.service.ICategoryService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 分类管理。
 * 读接口（/list）前台商城也要用，所以只返回启用的；
 * 后台的增删改走 /admin 前缀，网关里配了只有 ADMIN 能调。
 */
@RestController
@RequestMapping("/category")
public class CategoryController {

    private final ICategoryService categoryService;

    public CategoryController(ICategoryService categoryService) {
        this.categoryService = categoryService;
    }

    /** 前台/商城筛选：只返回启用分类，按 sort 排 */
    @GetMapping("/list")
    public Result<List<Category>> list(@RequestParam(required = false) Integer type) {
        return Result.ok(categoryService.listEnabled(type));
    }

    /** 后台分页（能看到停用的） */
    @GetMapping("/admin/page")
    public Result<PageResult<Category>> adminPage(@RequestParam(defaultValue = "1") long page,
                                                  @RequestParam(defaultValue = "10") long size,
                                                  @RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) Integer type) {
        return Result.ok(categoryService.pageForAdmin(page, size, keyword, type));
    }

    /** 新增/编辑：请求体带 id 是编辑，不带是新增 */
    @PostMapping("/admin/save")
    public Result<Category> save(@RequestBody Category form) {
        return Result.ok(categoryService.saveCategory(form));
    }

    /** 启用/停用 */
    @PutMapping("/admin/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id, @RequestParam Integer status) {
        categoryService.changeStatus(id, status);
        return Result.ok();
    }

    /** 删除（分类下有商品会被拒绝） */
    @DeleteMapping("/admin/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        categoryService.removeCategory(id);
        return Result.ok();
    }
}
