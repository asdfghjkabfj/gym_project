package com.apesource.course.service.impl;

import com.apesource.common.BizException;
import com.apesource.common.dto.CourseScheduleDTO;
import com.apesource.course.domain.Coach;
import com.apesource.course.domain.Course;
import com.apesource.course.domain.CourseSchedule;
import com.apesource.course.mapper.CoachMapper;
import com.apesource.course.mapper.CourseMapper;
import com.apesource.course.mapper.CourseScheduleMapper;
import com.apesource.course.service.ICourseService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CourseServiceImpl extends ServiceImpl<CourseMapper, Course> implements ICourseService {

    /**
     * 排课列表是首页必读的数据，而真正会变的只有 booked（已约人数）。
     * 所以缓存 60 秒：既能挡住绝大多数读流量，又保证"刚约完课马上刷新"也能看到最新名额。
     * 约课/取消时再主动删一次缓存，双保险。
     */
    private static final String CACHE_SCHEDULES = "gym:course:schedules";
    private static final Duration TTL = Duration.ofSeconds(60);

    private final CoachMapper coachMapper;
    private final CourseScheduleMapper scheduleMapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public CourseServiceImpl(CoachMapper coachMapper, CourseScheduleMapper scheduleMapper,
                             StringRedisTemplate redis, ObjectMapper json) {
        this.coachMapper = coachMapper;
        this.scheduleMapper = scheduleMapper;
        this.redis = redis;
        this.json = json;
    }

    @Override
    public List<Course> listCourses() {
        return this.list(new LambdaQueryWrapper<Course>().eq(Course::getStatus, 1).orderByAsc(Course::getId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long saveCourse(Course course) {
        if (course == null || course.getName() == null || course.getName().isBlank()) {
            throw new BizException("课程名称不能为空");
        }
        if (course.getDuration() == null || course.getDuration() <= 0) {
            throw new BizException("课程时长必须大于 0 分钟");
        }
        if (course.getPrice() == null || course.getPrice().compareTo(java.math.BigDecimal.ZERO) <= 0) {
            throw new BizException("单节价格必须大于 0");
        }
        // 同名课程会让排课表和课包明细分不清是哪一节，直接拦住
        long sameName = this.count(new LambdaQueryWrapper<Course>()
                .eq(Course::getName, course.getName().trim())
                .ne(course.getId() != null, Course::getId, course.getId()));
        if (sameName > 0) {
            throw new BizException("已经有同名课程了，换个名字或直接编辑那节课");
        }
        course.setName(course.getName().trim());
        course.setDifficulty(course.getDifficulty() == null ? 1 : course.getDifficulty());
        course.setStatus(course.getStatus() == null ? 1 : course.getStatus());
        if (course.getId() == null) {
            course.setCreateTime(LocalDateTime.now());
            this.save(course);
        } else {
            if (this.getById(course.getId()) == null) {
                throw new BizException("课程不存在，id=" + course.getId());
            }
            this.updateById(course);
        }
        // 课程改了名/价，排在售的排课缓存要失效，否则前台还显示旧价格
        redis.delete(CACHE_SCHEDULES);
        System.out.println(">>> [课程] 保存课程 id=" + course.getId() + "（" + course.getName() + "）");
        return course.getId();
    }

    @Override
    public void updateCourseStatus(Long id, Integer status) {
        Course course = this.getById(id);
        if (course == null) {
            throw new BizException("课程不存在，id=" + id);
        }
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException("状态只能是 0（停用）或 1（启用）");
        }
        this.update(null, new LambdaUpdateWrapper<Course>()
                .set(Course::getStatus, status)
                .eq(Course::getId, id));
        redis.delete(CACHE_SCHEDULES);
        System.out.println(">>> [课程] id=" + id + " 状态改为 " + (status == 1 ? "启用" : "停用"));
    }

    @Override
    public void removeCourse(Long id) {
        if (this.getById(id) == null) {
            throw new BizException("课程不存在，id=" + id);
        }
        long schedules = scheduleMapper.selectCount(new LambdaQueryWrapper<CourseSchedule>()
                .eq(CourseSchedule::getCourseId, id));
        if (schedules > 0) {
            throw new BizException("这门课还有 " + schedules + " 节排课在用，只能停用不能删除");
        }
        this.removeById(id);
        redis.delete(CACHE_SCHEDULES);
        System.out.println(">>> [课程] 删除课程 id=" + id);
    }

    @Override
    public List<Coach> listCoaches() {
        return coachMapper.selectList(new LambdaQueryWrapper<Coach>().eq(Coach::getStatus, 1));
    }

    @Override
    public List<CourseScheduleDTO> listSchedules(boolean includeExpired) {
        // 1) 先查缓存，命中直接返回（反序列化失败当作没命中）
        //    缓存里存的是"全量排课"，过期与否在返回时按当前时间过滤——
        //    这样同一个 key 能被前台（要过滤）和后台（不过滤）共用，也不会出现
        //    "缓存 59 秒内课已经开课了还挂在列表上"的问题。
        List<CourseScheduleDTO> all = null;
        try {
            String cached = redis.opsForValue().get(CACHE_SCHEDULES);
            if (cached != null) {
                all = json.readValue(cached, new TypeReference<List<CourseScheduleDTO>>() {
                });
            }
        } catch (Exception ignore) {
            // Redis 故障时降级查库，不阻塞业务
        }

        // 2) 没命中就回源 + 写回缓存
        if (all == null) {
            all = loadSchedulesFromDb();
            try {
                redis.opsForValue().set(CACHE_SCHEDULES, json.writeValueAsString(all), TTL);
            } catch (Exception ignore) {
                // 写失败不影响返回
            }
        }

        if (includeExpired) {
            return all;
        }

        // 3) 前台只要"还没开课"的：昨天的课、已经上到一半的课都不该出现在可约列表里
        LocalDateTime now = LocalDateTime.now();
        return all.stream()
                .filter(d -> d.getStartTime() != null && d.getStartTime().isAfter(now))
                .toList();
    }

    private List<CourseScheduleDTO> loadSchedulesFromDb() {
        List<CourseSchedule> schedules = scheduleMapper.selectList(
                new LambdaQueryWrapper<CourseSchedule>().orderByAsc(CourseSchedule::getStartTime));
        if (schedules.isEmpty()) return new ArrayList<>();

        // 一次把课程、教练查出来做成 Map，避免循环里查库（N+1 问题）
        Map<Long, Course> courseMap = this.list().stream()
                .collect(Collectors.toMap(Course::getId, Function.identity(), (a, b) -> a));
        Map<Long, Coach> coachMap = coachMapper.selectList(null).stream()
                .collect(Collectors.toMap(Coach::getId, Function.identity(), (a, b) -> a));

        List<CourseScheduleDTO> result = new ArrayList<>(schedules.size());
        for (CourseSchedule s : schedules) {
            result.add(toDTO(s, courseMap.get(s.getCourseId()), coachMap.get(s.getCoachId())));
        }
        return result;
    }

    @Override
    public CourseScheduleDTO getSchedule(Long scheduleId) {
        CourseSchedule s = scheduleMapper.selectById(scheduleId);
        if (s == null) {
            throw new BizException("排课不存在，id=" + scheduleId);
        }
        Course c = this.getById(s.getCourseId());
        Coach coach = coachMapper.selectById(s.getCoachId());
        return toDTO(s, c, coach);
    }

    /**
     * 占名额用"带条件的更新"实现，不先查再改：
     * update course_schedule set booked = booked + num where id = ? and booked + num <= capacity
     * 并发下也不会超卖，因为判断和累加在一条 SQL 里完成。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void book(Long scheduleId, int num) {
        // 先查一次，给前端一句人话；真正的拦截在下面 SQL 的 start_time > now() 里，
        // 这样即使"查完到更新之间"刚好开课了，也不会真的把名额占出去。
        CourseSchedule s = scheduleMapper.selectById(scheduleId);
        if (s == null) {
            throw new BizException("排课不存在，id=" + scheduleId);
        }
        if (s.getStartTime() != null && !s.getStartTime().isAfter(LocalDateTime.now())) {
            throw new BizException("这节已经开始或结束了，约不了");
        }

        int rows = scheduleMapper.update(null, new LambdaUpdateWrapper<CourseSchedule>()
                .setSql("booked = booked + " + num)
                .eq(CourseSchedule::getId, scheduleId)
                .eq(CourseSchedule::getStatus, 1)
                .apply("booked + {0} <= capacity", num)
                .apply("start_time > now()"));
        if (rows == 0) {
            throw new BizException("名额已满，约不上了");
        }
        evictSchedules();
        System.out.println(">>> [课程] 排课 " + scheduleId + " 名额 +" + num);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void refund(Long scheduleId, int num) {
        scheduleMapper.update(null, new LambdaUpdateWrapper<CourseSchedule>()
                .setSql("booked = booked - " + num)
                .eq(CourseSchedule::getId, scheduleId)
                .apply("booked >= {0}", num));
        evictSchedules();
        System.out.println(">>> [课程] 排课 " + scheduleId + " 名额 -" + num);
    }

    /**
     * 新增排课。几个必须校验的点：
     * 课程/教练得真实存在（否则后台前端选项过期就会排出一节"幽灵课"）；
     * 名额必须 > 0；booked 强制归零。
     * 时长和价格不填就沿用课程模板的默认值，避免店长重复录入。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveSchedule(CourseSchedule s) {
        if (s.getCourseId() == null) {
            throw new BizException("请先选择课程");
        }
        if (s.getCoachId() == null) {
            throw new BizException("请先选择教练");
        }
        if (s.getStartTime() == null) {
            throw new BizException("请先填写开课时间");
        }
        Course c = this.getById(s.getCourseId());
        if (c == null) {
            throw new BizException("课程不存在，id=" + s.getCourseId());
        }
        if (coachMapper.selectById(s.getCoachId()) == null) {
            throw new BizException("教练不存在，id=" + s.getCoachId());
        }
        if (s.getCapacity() == null || s.getCapacity() <= 0) {
            throw new BizException("名额必须大于 0");
        }

        s.setId(null);                                   // 新增，不允许前端指定主键
        s.setBooked(0);                                  // 已约人数只能从 0 开始
        if (s.getDuration() == null || s.getDuration() <= 0) s.setDuration(c.getDuration());
        if (s.getPrice() == null) s.setPrice(c.getPrice());
        if (s.getStatus() == null) s.setStatus(1);        // 默认直接可预约
        s.setCreateTime(LocalDateTime.now());
        scheduleMapper.insert(s);

        evictSchedules();                                // 新排课要能被马上看到
        System.out.println(">>> [课程] 新增排课 id=" + s.getId() + " 课程=" + c.getName()
                + " 名额=" + s.getCapacity() + " 开课=" + s.getStartTime());
    }

    /**
     * 编辑排课。
     *
     * 和"新增"最大的不同：新增的课 booked 一定是 0，编辑的课可能已经有人约了，
     * 所以名额只能往上调不能往下降（降到比 booked 还小就是让已约的人超额）。
     * 同理，已经有人约的课不能改到过去——否则列表过滤一跑，这节课直接变"已结束"，
     * 但预约还挂着"待上课"，对账就说不清了。
     *
     * status 只接受 0（未开放）和 1（可预约）：2=已结束是定时任务按时间算出来的，
     * 不应该让人手改。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSchedule(CourseSchedule s) {
        if (s.getId() == null) {
            throw new BizException("缺少排课 id");
        }
        CourseSchedule old = scheduleMapper.selectById(s.getId());
        if (old == null) {
            throw new BizException("排课不存在，id=" + s.getId());
        }
        if (s.getCourseId() == null || s.getCoachId() == null) {
            throw new BizException("课程和教练都要选");
        }
        Course c = this.getById(s.getCourseId());
        if (c == null) {
            throw new BizException("课程不存在，id=" + s.getCourseId());
        }
        if (coachMapper.selectById(s.getCoachId()) == null) {
            throw new BizException("教练不存在，id=" + s.getCoachId());
        }
        if (s.getStartTime() == null) {
            throw new BizException("请先填写开课时间");
        }
        if (s.getCapacity() == null || s.getCapacity() <= 0) {
            throw new BizException("名额必须大于 0");
        }

        int booked = old.getBooked() == null ? 0 : old.getBooked();
        if (s.getCapacity() < booked) {
            throw new BizException("名额不能小于已约人数 " + booked + " 人");
        }
        if (booked > 0 && !s.getStartTime().isAfter(LocalDateTime.now())) {
            throw new BizException("这节已经有人约了，开课时间不能改到过去");
        }
        if (s.getStatus() != null && s.getStatus() != 0 && s.getStatus() != 1) {
            throw new BizException("状态只能是 0（未开放）或 1（可预约）");
        }

        // 只更新允许改的字段；booked 保持原值不动（写回原值，防止前端传 0 覆盖掉已约人数）
        old.setCourseId(s.getCourseId());
        old.setCoachId(s.getCoachId());
        old.setStartTime(s.getStartTime());
        old.setDuration(s.getDuration() == null || s.getDuration() <= 0 ? c.getDuration() : s.getDuration());
        old.setPrice(s.getPrice() == null ? c.getPrice() : s.getPrice());
        old.setCapacity(s.getCapacity());
        old.setStatus(s.getStatus() == null ? old.getStatus() : s.getStatus());
        scheduleMapper.updateById(old);

        evictSchedules();
        System.out.println(">>> [课程] 编辑排课 id=" + old.getId() + " 课程=" + c.getName()
                + " 名额=" + old.getCapacity() + "（已约 " + booked + "） 开课=" + old.getStartTime());
    }

    /** 名额一变就删缓存，下次读会重新查库（rollback 后删了也无妨，最多多查一次库） */
    private void evictSchedules() {        try {
            redis.delete(CACHE_SCHEDULES);
        } catch (Exception ignore) {
            // 删缓存失败最多脏到 60 秒 TTL 过期
        }
    }

    private CourseScheduleDTO toDTO(CourseSchedule s, Course c, Coach coach) {
        CourseScheduleDTO d = new CourseScheduleDTO();
        d.setId(s.getId());
        d.setCourseId(s.getCourseId());
        d.setCourseName(c == null ? null : c.getName());
        d.setCoachId(s.getCoachId());
        d.setCoachName(coach == null ? null : coach.getName());
        d.setStartTime(s.getStartTime());
        d.setDuration(s.getDuration());
        d.setPrice(s.getPrice() == null ? null : s.getPrice().doubleValue());
        d.setCapacity(s.getCapacity());
        d.setBooked(s.getBooked());
        d.setStatus(s.getStatus());
        return d;
    }
}
