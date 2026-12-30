package com.apesource.course.service;

import com.apesource.common.dto.CourseScheduleDTO;
import com.apesource.course.domain.Coach;
import com.apesource.course.domain.Course;
import com.apesource.course.domain.CourseSchedule;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

public interface ICourseService extends IService<Course> {

    /** 课程模板列表 */
    List<Course> listCourses();

    /**
     * 后台：新增或修改课程模板。
     * 校验名称不重复、时长和价格必须大于 0；传了 id 就是改，没传就是新增。
     */
    Long saveCourse(Course course);

    /** 后台：课程上下架。停用后前台不再展示，也不允许再给它排课 */
    void updateCourseStatus(Long id, Integer status);

    /**
     * 后台：删除课程模板。
     * 已经有排课在用（含历史排课）就拒绝删除，避免排课记录找不到课程名。
     */
    void removeCourse(Long id);

    /** 教练列表 */
    List<Coach> listCoaches();

    /**
     * 排课列表：带上课程名、教练名、剩余名额，给移动端直接展示。
     *
     * @param includeExpired true 连已经开课的也返回（后台排课表要看历史）；
     *                       false 只返回还没开课的（前台列表不该出现昨天的课）
     */
    List<CourseScheduleDTO> listSchedules(boolean includeExpired);

    /** 单节课详情（订单服务远程调用用） */
    CourseScheduleDTO getSchedule(Long scheduleId);

    /**
     * 占名额：booked + num，条件是 booked + num <= capacity。
     * 返回 0 行说明名额不够，直接抛 BizException 让全局事务回滚。
     */
    void book(Long scheduleId, int num);

    /** 退名额（取消预约用） */
    void refund(Long scheduleId, int num);

    /**
     * 新增排课（店长在后台操作）。
     * booked 一律从 0 开始，前端传什么都不认——否则一节课一上架就"名额已满"。
     */
    void saveSchedule(CourseSchedule schedule);

    /**
     * 编辑排课：改课程/教练/时间/时长/价格/名额/状态。
     *
     * 两条不能破的规则：
     *  ① 新名额不能小于已约人数（booked），否则那些已经约上的人就成了超额；
     *  ② 已经有人约的课，新开课时间不能改到过去（不然一保存就变成"已结束的课还有待上课预约"）。
     * booked 本身不允许被这个接口修改，只能靠约课/退课变。
     */
    void updateSchedule(CourseSchedule schedule);
}
