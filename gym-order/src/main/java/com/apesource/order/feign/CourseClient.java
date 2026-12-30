package com.apesource.order.feign;

import com.apesource.common.Result;
import com.apesource.common.dto.CourseScheduleDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 课程服务客户端：查排课 + 占名额 */
@FeignClient("service-course")
public interface CourseClient {

    /** 查一节排课（含 capacity / booked，用来先判断还有没有位置） */
    @GetMapping("/course/schedule/{id}")
    Result<CourseScheduleDTO> getSchedule(@PathVariable("id") Long id);

    /**
     * 全量排课（all=true 连已经开课的也返回）。
     * 定时任务要把"已经上完的预约"标记为已完成，一次拿全量做 Map，
     * 比逐条 getSchedule 省掉 N 次远程调用——这也是 Feign 批量接口存在的意义。
     */
    @GetMapping("/course/schedule/list")
    Result<java.util.List<CourseScheduleDTO>> schedules(@RequestParam("all") boolean all);

    /** 占名额 */
    @PostMapping("/course/schedule/book")
    Result<Void> book(@RequestParam("scheduleId") Long scheduleId, @RequestParam("num") int num);

    /** 退名额 */
    @PostMapping("/course/schedule/refund")
    Result<Void> refund(@RequestParam("scheduleId") Long scheduleId, @RequestParam("num") int num);

    /** 课包摘要：买课包前校验"是否起售、多少钱、含几次、有效期几天" */
    @GetMapping("/course/setmeal/{id}/dto")
    Result<com.apesource.common.dto.SetmealDTO> getSetmeal(@PathVariable("id") Long id);
}
