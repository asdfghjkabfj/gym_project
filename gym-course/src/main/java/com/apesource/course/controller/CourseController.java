package com.apesource.course.controller;

import com.apesource.common.Result;
import com.apesource.common.dto.CourseScheduleDTO;
import com.apesource.course.domain.Coach;
import com.apesource.course.domain.Course;
import com.apesource.course.domain.CourseSchedule;
import com.apesource.course.service.ICourseService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/course")
public class CourseController {

    private final ICourseService courseService;

    public CourseController(ICourseService courseService) {
        this.courseService = courseService;
    }

    /** 课程模板列表（移动端首页） */
    @GetMapping("/list")
    public Result<List<Course>> list() {
        return Result.ok(courseService.listCourses());
    }

    /** 后台：课程模板分页（含停用的，和移动端只给启用的不同） */
    @GetMapping("/admin/page")
    public Result<com.apesource.common.PageResult<Course>> coursePage(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String keyword) {
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<Course> p =
                courseService.page(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 100)),
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Course>()
                                .like(keyword != null && !keyword.isBlank(), Course::getName, keyword)
                                .orderByAsc(Course::getId));
        return Result.ok(new com.apesource.common.PageResult<>(p.getTotal(), p.getRecords()));
    }

    /** 后台：新增 / 修改课程模板（网关限定只有店长能调） */
    @PostMapping("/admin/save")
    public Result<Long> saveCourse(@RequestBody Course course) {
        return Result.ok(courseService.saveCourse(course));
    }

    /** 后台：课程上下架（网关限定只有店长能调） */
    @PutMapping("/admin/{id}/status")
    public Result<Void> updateCourseStatus(@PathVariable Long id, @RequestParam Integer status) {
        courseService.updateCourseStatus(id, status);
        return Result.ok();
    }

    /** 后台：删除课程（有排课在用会被服务端拒绝）（网关限定只有店长能调） */
    @DeleteMapping("/admin/{id}")
    public Result<Void> removeCourse(@PathVariable Long id) {
        courseService.removeCourse(id);
        return Result.ok();
    }

    /** 教练列表 */
    @GetMapping("/coach/list")
    public Result<List<Coach>> coachList() {
        return Result.ok(courseService.listCoaches());
    }

    /**
     * 排课列表：带课程名、教练名、剩余名额。
     * 默认只返回"还没开课"的（前台可约列表）；后台要看历史排课就传 all=true。
     */
    @GetMapping("/schedule/list")
    public Result<List<CourseScheduleDTO>> scheduleList(
            @RequestParam(name = "all", defaultValue = "false") boolean all) {
        return Result.ok(courseService.listSchedules(all));
    }

    /** 单节排课详情 */
    @GetMapping("/schedule/{id}")
    public Result<CourseScheduleDTO> schedule(@PathVariable Long id) {
        return Result.ok(courseService.getSchedule(id));
    }

    /** 占名额——订单服务远程调用（约课链路） */
    @PostMapping("/schedule/book")
    public Result<Void> book(@RequestParam Long scheduleId, @RequestParam(defaultValue = "1") int num) {
        courseService.book(scheduleId, num);
        return Result.ok();
    }

    /** 退名额 */
    @PostMapping("/schedule/refund")
    public Result<Void> refund(@RequestParam Long scheduleId, @RequestParam(defaultValue = "1") int num) {
        courseService.refund(scheduleId, num);
        return Result.ok();
    }

    /** 新增排课（店长后台）：网关已限制只有 ADMIN 能调 */
    @PostMapping("/schedule/save")
    public Result<Long> saveSchedule(@RequestBody CourseSchedule schedule) {
        courseService.saveSchedule(schedule);
        return Result.ok(schedule.getId());
    }

    /** 编辑排课（店长后台）：网关已限制只有 ADMIN 能调 */
    @PutMapping("/schedule/{id}")
    public Result<Void> updateSchedule(@PathVariable Long id, @RequestBody CourseSchedule schedule) {
        schedule.setId(id);
        courseService.updateSchedule(schedule);
        return Result.ok();
    }
}
