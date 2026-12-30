package com.apesource.course.controller;

import com.apesource.common.PageResult;
import com.apesource.common.Result;
import com.apesource.common.dto.SetmealDTO;
import com.apesource.course.domain.Setmeal;
import com.apesource.course.domain.SetmealItem;
import com.apesource.course.service.ISetmealService;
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
 * 课包（套餐）接口。
 * 读接口前台/移动端共用；/admin 前缀是后台专用，网关里限定只有店长能调；
 * /{id}/dto 是给订单服务 Feign 用在买课包时校验价格和次数的。
 */
@RestController
@RequestMapping("/course/setmeal")
public class SetmealController {

    private final ISetmealService setmealService;

    public SetmealController(ISetmealService setmealService) {
        this.setmealService = setmealService;
    }

    /** 前台：起售中的课包 */
    @GetMapping("/list")
    public Result<List<Setmeal>> list() {
        return Result.ok(setmealService.listOnSale());
    }

    /** 课包包含哪些课程、各几次 */
    @GetMapping("/{id}/items")
    public Result<List<SetmealItem>> items(@PathVariable Long id) {
        return Result.ok(setmealService.itemsOf(id));
    }

    /** 给订单服务 Feign 的摘要 */
    @GetMapping("/{id}/dto")
    public Result<SetmealDTO> dto(@PathVariable Long id) {
        return Result.ok(setmealService.toDTO(id));
    }

    /** 后台分页 */
    @GetMapping("/admin/page")
    public Result<PageResult<Setmeal>> adminPage(@RequestParam(defaultValue = "1") long page,
                                                 @RequestParam(defaultValue = "10") long size,
                                                 @RequestParam(required = false) String keyword) {
        return Result.ok(setmealService.pageForAdmin(page, size, keyword));
    }

    /** 后台新增/编辑 */
    @PostMapping("/admin/save")
    public Result<Setmeal> save(@RequestBody Setmeal form) {
        return Result.ok(setmealService.saveSetmeal(form));
    }

    /** 后台起售/停售 */
    @PutMapping("/admin/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id, @RequestParam Integer status) {
        setmealService.changeStatus(id, status);
        return Result.ok();
    }

    /** 后台删除（逻辑删除，明细一起清掉） */
    @DeleteMapping("/admin/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        setmealService.removeSetmeal(id);
        return Result.ok();
    }
}
