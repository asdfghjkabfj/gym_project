package com.apesource.course.service;

import com.apesource.common.PageResult;
import com.apesource.common.dto.SetmealDTO;
import com.apesource.course.domain.Setmeal;
import com.apesource.course.domain.SetmealItem;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

public interface ISetmealService extends IService<Setmeal> {

    /** 前台/移动端：起售中的课包 */
    List<Setmeal> listOnSale();

    /** 后台分页（停售的也能看到） */
    PageResult<Setmeal> pageForAdmin(long page, long size, String keyword);

    /** 新增/编辑（id 为空是新增） */
    Setmeal saveSetmeal(Setmeal form);

    /** 起售(1)/停售(0) */
    void changeStatus(Long id, Integer status);

    /** 删除（逻辑删除），同时把明细一起删掉 */
    void removeSetmeal(Long id);

    /** 课包明细（含哪几门课、各几次） */
    List<SetmealItem> itemsOf(Long setmealId);

    /** 给订单服务 Feign 用的摘要，只带校验和开卡需要的字段 */
    SetmealDTO toDTO(Long id);
}
