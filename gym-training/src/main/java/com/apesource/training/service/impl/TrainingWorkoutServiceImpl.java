package com.apesource.training.service.impl;

import com.apesource.common.BizException;
import com.apesource.training.domain.TrainingAction;
import com.apesource.training.domain.TrainingPlan;
import com.apesource.training.domain.TrainingPlanDay;
import com.apesource.training.domain.TrainingPlanItem;
import com.apesource.training.domain.TrainingRecord;
import com.apesource.training.domain.TrainingRecordSet;
import com.apesource.training.dto.TrainingRecordVO;
import com.apesource.training.dto.TrainingStatsVO;
import com.apesource.training.mapper.TrainingActionMapper;
import com.apesource.training.mapper.TrainingPlanDayMapper;
import com.apesource.training.mapper.TrainingPlanItemMapper;
import com.apesource.training.mapper.TrainingPlanMapper;
import com.apesource.training.mapper.TrainingRecordMapper;
import com.apesource.training.mapper.TrainingRecordSetMapper;
import com.apesource.training.service.ITrainingWorkoutService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class TrainingWorkoutServiceImpl implements ITrainingWorkoutService {

    private static final int STATUS_ACTIVE = 1;
    private static final int STATUS_DONE = 2;
    private static final BigDecimal MAX_WEIGHT = new BigDecimal("2000");

    private final TrainingRecordMapper recordMapper;
    private final TrainingRecordSetMapper setMapper;
    private final TrainingPlanMapper planMapper;
    private final TrainingPlanDayMapper dayMapper;
    private final TrainingPlanItemMapper itemMapper;
    private final TrainingActionMapper actionMapper;

    public TrainingWorkoutServiceImpl(TrainingRecordMapper recordMapper,
                                      TrainingRecordSetMapper setMapper,
                                      TrainingPlanMapper planMapper,
                                      TrainingPlanDayMapper dayMapper,
                                      TrainingPlanItemMapper itemMapper,
                                      TrainingActionMapper actionMapper) {
        this.recordMapper = recordMapper;
        this.setMapper = setMapper;
        this.planMapper = planMapper;
        this.dayMapper = dayMapper;
        this.itemMapper = itemMapper;
        this.actionMapper = actionMapper;
    }

    // ------------------------------------------------------------------
    // 开始 / 继续 / 完成 / 取消
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrainingRecordVO startWorkout(Long memberId, Long planId, Integer dayNo) {
        requireLogin(memberId);
        boolean free = planId == null;

        // 同一会员只允许一场进行中的训练：目标相同直接续上，目标不同提示先结束
        TrainingRecord active = activeRecord(memberId);
        if (active != null) {
            boolean same = free ? active.getPlanId() == null
                    : (planId.equals(active.getPlanId()) && dayNo != null && dayNo.equals(active.getDayNo()));
            if (same) {
                return toVO(active, true);
            }
            throw new BizException("你还有一场进行中的训练「" + active.getTitle() + "」，先完成或取消它");
        }

        LocalDateTime now = LocalDateTime.now();
        TrainingRecord rec = new TrainingRecord();
        rec.setMemberId(memberId);
        rec.setTrainDate(now.toLocalDate());
        rec.setStartTime(now);
        rec.setDurationMin(0);
        rec.setTotalSets(0);
        rec.setTotalReps(0);
        rec.setTotalVolume(BigDecimal.ZERO);
        rec.setStatus(STATUS_ACTIVE);

        if (free) {
            rec.setTitle("随心练");
            recordMapper.insert(rec);
            return toVO(rec, true);
        }

        // 计划训练：按计划当日动作预填组数，每组带目标次数（RM 文案优先，否则用该组次数）
        if (dayNo == null) {
            throw new BizException("缺少训练日编号 dayNo");
        }
        TrainingPlan plan = planMapper.selectById(planId);
        if (plan == null || !Integer.valueOf(1).equals(plan.getStatus())) {
            throw new BizException("训练计划不存在或已下架");
        }
        TrainingPlanDay day = dayMapper.selectOne(new LambdaQueryWrapper<TrainingPlanDay>()
                .eq(TrainingPlanDay::getPlanId, planId)
                .eq(TrainingPlanDay::getDayNo, dayNo)
                .last("LIMIT 1"));
        if (day == null) {
            throw new BizException("训练日不存在");
        }
        if (Integer.valueOf(1).equals(day.getIsRest())) {
            throw new BizException("Day " + dayNo + " 是休息日，好好恢复，或者试试随心练");
        }

        rec.setPlanId(planId);
        rec.setDayNo(dayNo);
        rec.setTitle(day.getTitle() == null ? ("Day " + dayNo) : day.getTitle());
        recordMapper.insert(rec);

        List<TrainingPlanItem> items = itemMapper.selectList(new LambdaQueryWrapper<TrainingPlanItem>()
                .eq(TrainingPlanItem::getDayId, day.getId())
                .orderByAsc(TrainingPlanItem::getSort)
                .orderByAsc(TrainingPlanItem::getId));
        if (!items.isEmpty()) {
            Set<Long> actionIds = items.stream().map(TrainingPlanItem::getActionId).collect(Collectors.toSet());
            Map<Long, TrainingAction> actionMap = actionMapper.selectBatchIds(actionIds).stream()
                    .collect(Collectors.toMap(TrainingAction::getId, a -> a, (a, b) -> a));
            int sort = 1;
            for (TrainingPlanItem it : items) {
                TrainingAction act = actionMap.get(it.getActionId());
                List<Integer> targetSets = parseSets(it.getSets());
                int count = Math.max(1, targetSets.size());
                for (int i = 0; i < count; i++) {
                    TrainingRecordSet row = new TrainingRecordSet();
                    row.setRecordId(rec.getId());
                    row.setActionId(it.getActionId());
                    row.setActionName(act == null ? ("动作 #" + it.getActionId()) : act.getName());
                    row.setPart(act == null ? null : act.getPart());
                    row.setSort(sort);
                    row.setSetNo(i + 1);
                    row.setWeight(BigDecimal.ZERO);
                    row.setReps(0);
                    String target = it.getRm() != null && !it.getRm().isBlank()
                            ? it.getRm() : String.valueOf(targetSets.get(Math.min(i, targetSets.size() - 1)));
                    row.setTargetReps(target);
                    setMapper.insert(row);
                }
                sort++;
            }
        }
        return toVO(rec, true);
    }

    @Override
    public TrainingRecordVO activeWorkout(Long memberId) {
        if (memberId == null) {
            return null;
        }
        TrainingRecord active = activeRecord(memberId);
        return active == null ? null : toVO(active, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrainingRecordVO finishWorkout(Long memberId, Long recordId) {
        TrainingRecord rec = requireOwnedRecord(memberId, recordId);
        if (!Integer.valueOf(STATUS_ACTIVE).equals(rec.getStatus())) {
            throw new BizException("这次训练已经结束了");
        }
        List<TrainingRecordSet> sets = setsOf(recordId);

        int totalSets = 0;
        int totalReps = 0;
        BigDecimal totalVolume = BigDecimal.ZERO;
        for (TrainingRecordSet s : sets) {
            int reps = s.getReps() == null ? 0 : s.getReps();
            if (reps <= 0) {
                continue; // 没填次数的组算没做，不计入统计
            }
            BigDecimal w = s.getWeight() == null ? BigDecimal.ZERO : s.getWeight();
            totalSets++;
            totalReps += reps;
            totalVolume = totalVolume.add(w.multiply(BigDecimal.valueOf(reps)));
        }
        if (totalSets == 0) {
            throw new BizException("还没有记录任何一组，填上次数再完成训练吧");
        }

        LocalDateTime now = LocalDateTime.now();
        long minutes = rec.getStartTime() == null ? 0 : Duration.between(rec.getStartTime(), now).toMinutes();
        rec.setEndTime(now);
        rec.setDurationMin((int) Math.max(1, minutes));
        rec.setTotalSets(totalSets);
        rec.setTotalReps(totalReps);
        rec.setTotalVolume(totalVolume.setScale(1, RoundingMode.HALF_UP));
        rec.setStatus(STATUS_DONE);
        recordMapper.updateById(rec);
        return toVO(rec, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelWorkout(Long memberId, Long recordId) {
        TrainingRecord rec = requireOwnedRecord(memberId, recordId);
        if (!Integer.valueOf(STATUS_ACTIVE).equals(rec.getStatus())) {
            throw new BizException("已完成的训练不能取消");
        }
        setMapper.delete(new LambdaQueryWrapper<TrainingRecordSet>().eq(TrainingRecordSet::getRecordId, recordId));
        recordMapper.deleteById(recordId);
    }

    // ------------------------------------------------------------------
    // 训练过程中：加动作、加组、改组、删组、删动作
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrainingRecordVO addAction(Long memberId, Long recordId, Long actionId) {
        TrainingRecord rec = requireActiveRecord(memberId, recordId);
        if (actionId == null) {
            throw new BizException("请选择一个动作");
        }
        TrainingAction act = actionMapper.selectById(actionId);
        if (act == null) {
            throw new BizException("动作不存在");
        }
        List<TrainingRecordSet> sets = setsOf(recordId);
        boolean exists = sets.stream().anyMatch(s -> actionId.equals(s.getActionId()));
        if (exists) {
            throw new BizException("「" + act.getName() + "」已经在这次训练里了，直接给它加组就行");
        }
        int maxSort = sets.stream().mapToInt(s -> s.getSort() == null ? 0 : s.getSort()).max().orElse(0);

        TrainingRecordSet row = new TrainingRecordSet();
        row.setRecordId(rec.getId());
        row.setActionId(actionId);
        row.setActionName(act.getName());
        row.setPart(act.getPart());
        row.setSort(maxSort + 1);
        row.setSetNo(1);
        row.setWeight(BigDecimal.ZERO);
        row.setReps(0);
        row.setTargetReps(null);
        setMapper.insert(row);
        return toVO(rec, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrainingRecordVO addSet(Long memberId, Long recordId, Long actionId) {
        TrainingRecord rec = requireActiveRecord(memberId, recordId);
        List<TrainingRecordSet> sets = setsOf(recordId);
        List<TrainingRecordSet> mine = sets.stream()
                .filter(s -> actionId != null && actionId.equals(s.getActionId()))
                .sorted(Comparator.comparing(s -> s.getSetNo() == null ? 0 : s.getSetNo()))
                .collect(Collectors.toList());
        if (mine.isEmpty()) {
            throw new BizException("这个动作不在本次训练里");
        }
        TrainingRecordSet last = mine.get(mine.size() - 1);
        TrainingRecordSet row = new TrainingRecordSet();
        row.setRecordId(recordId);
        row.setActionId(last.getActionId());
        row.setActionName(last.getActionName());
        row.setPart(last.getPart());
        row.setSort(last.getSort());
        row.setSetNo(last.getSetNo() + 1);
        // 默认沿用上一组的重量；次数留空（0），填了才计入完成组数
        row.setWeight(last.getWeight() == null ? BigDecimal.ZERO : last.getWeight());
        row.setReps(0);
        row.setTargetReps(last.getTargetReps());
        setMapper.insert(row);
        return toVO(rec, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrainingRecordVO updateSet(Long memberId, Long setId, BigDecimal weight, Integer reps) {
        TrainingRecordSet row = setMapper.selectById(setId);
        if (row == null) {
            throw new BizException("这组记录不存在");
        }
        TrainingRecord rec = requireActiveRecord(memberId, row.getRecordId());
        BigDecimal w = weight == null ? BigDecimal.ZERO : weight;
        if (w.compareTo(BigDecimal.ZERO) < 0 || w.compareTo(MAX_WEIGHT) > 0) {
            throw new BizException("重量要在 0 ~ 2000 kg 之间");
        }
        int r = reps == null ? 0 : reps;
        if (r < 0 || r > 999) {
            throw new BizException("次数要在 0 ~ 999 之间");
        }
        row.setWeight(w.setScale(1, RoundingMode.HALF_UP));
        row.setReps(r);
        setMapper.updateById(row);
        return toVO(rec, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrainingRecordVO removeSet(Long memberId, Long setId) {
        TrainingRecordSet row = setMapper.selectById(setId);
        if (row == null) {
            throw new BizException("这组记录不存在");
        }
        TrainingRecord rec = requireActiveRecord(memberId, row.getRecordId());
        Long actionId = row.getActionId();
        Long recordId = row.getRecordId();
        setMapper.deleteById(setId);

        // 同一动作剩下的组重新按 1..N 编号，避免出现"第 1 组、第 3 组"这种断号
        List<TrainingRecordSet> rest = setsOf(recordId).stream()
                .filter(s -> actionId == null ? s.getActionId() == null && row.getActionName().equals(s.getActionName())
                        : actionId.equals(s.getActionId()))
                .sorted(Comparator.comparing(s -> s.getSetNo() == null ? 0 : s.getSetNo()))
                .collect(Collectors.toList());
        for (int i = 0; i < rest.size(); i++) {
            TrainingRecordSet s = rest.get(i);
            if (!Integer.valueOf(i + 1).equals(s.getSetNo())) {
                TrainingRecordSet upd = new TrainingRecordSet();
                upd.setId(s.getId());
                upd.setSetNo(i + 1);
                setMapper.updateById(upd);
            }
        }
        return toVO(rec, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrainingRecordVO removeAction(Long memberId, Long recordId, Long actionId) {
        TrainingRecord rec = requireActiveRecord(memberId, recordId);
        if (actionId == null) {
            throw new BizException("缺少动作 id");
        }
        setMapper.delete(new LambdaQueryWrapper<TrainingRecordSet>()
                .eq(TrainingRecordSet::getRecordId, recordId)
                .eq(TrainingRecordSet::getActionId, actionId));
        return toVO(rec, true);
    }

    // ------------------------------------------------------------------
    // 记录 / 日历 / 复盘
    // ------------------------------------------------------------------

    @Override
    public List<TrainingRecordVO> listRecords(Long memberId, Integer limit) {
        requireLogin(memberId);
        int n = limit == null || limit <= 0 ? 50 : Math.min(limit, 200);
        List<TrainingRecord> records = recordMapper.selectList(new LambdaQueryWrapper<TrainingRecord>()
                .eq(TrainingRecord::getMemberId, memberId)
                .eq(TrainingRecord::getStatus, STATUS_DONE)
                .orderByDesc(TrainingRecord::getTrainDate)
                .orderByDesc(TrainingRecord::getStartTime)
                .orderByDesc(TrainingRecord::getId)
                .last("LIMIT " + n));
        return toSummaryList(records);
    }

    @Override
    public List<TrainingRecordVO> calendar(Long memberId, Integer year, Integer month) {
        requireLogin(memberId);
        YearMonth ym = (year == null || month == null) ? YearMonth.now() : YearMonth.of(year, month);
        LocalDate first = ym.atDay(1);
        LocalDate last = ym.atEndOfMonth();
        List<TrainingRecord> records = recordMapper.selectList(new LambdaQueryWrapper<TrainingRecord>()
                .eq(TrainingRecord::getMemberId, memberId)
                .eq(TrainingRecord::getStatus, STATUS_DONE)
                .between(TrainingRecord::getTrainDate, first, last)
                .orderByAsc(TrainingRecord::getTrainDate)
                .orderByAsc(TrainingRecord::getStartTime)
                .orderByAsc(TrainingRecord::getId));
        return toSummaryList(records);
    }

    @Override
    public TrainingRecordVO recordDetail(Long memberId, Long recordId) {
        TrainingRecord rec = requireOwnedRecord(memberId, recordId);
        return toVO(rec, true);
    }

    @Override
    public TrainingStatsVO stats(Long memberId) {
        requireLogin(memberId);
        List<TrainingRecord> records = recordMapper.selectList(new LambdaQueryWrapper<TrainingRecord>()
                .eq(TrainingRecord::getMemberId, memberId)
                .eq(TrainingRecord::getStatus, STATUS_DONE)
                .orderByDesc(TrainingRecord::getTrainDate));
        TrainingStatsVO vo = new TrainingStatsVO();
        vo.setTotalCount(records.size());
        vo.setTotalDays((int) records.stream().map(TrainingRecord::getTrainDate).filter(d -> d != null).distinct().count());
        BigDecimal totalVolume = BigDecimal.ZERO;
        int totalSets = records.stream().mapToInt(r -> r.getTotalSets() == null ? 0 : r.getTotalSets()).sum();
        int totalReps = records.stream().mapToInt(r -> r.getTotalReps() == null ? 0 : r.getTotalReps()).sum();
        for (TrainingRecord r : records) {
            if (r.getTotalVolume() != null) {
                totalVolume = totalVolume.add(r.getTotalVolume());
            }
        }
        vo.setTotalSets(totalSets);
        vo.setTotalReps(totalReps);
        vo.setTotalVolume(totalVolume);
        vo.setLastTrainDate(records.isEmpty() ? null : records.get(0).getTrainDate());

        // 本月（服务器本地日期）
        YearMonth now = YearMonth.now();
        int monthCount = 0;
        BigDecimal monthVolume = BigDecimal.ZERO;
        for (TrainingRecord r : records) {
            if (r.getTrainDate() != null && YearMonth.from(r.getTrainDate()).equals(now)) {
                monthCount++;
                if (r.getTotalVolume() != null) {
                    monthVolume = monthVolume.add(r.getTotalVolume());
                }
            }
        }
        vo.setMonthCount(monthCount);
        vo.setMonthVolume(monthVolume);

        // 近 7 天（今天往前 6 天 … 今天）：先铺满 0，再把有训练的日子累加上去
        LocalDate today = LocalDate.now();
        Map<LocalDate, TrainingStatsVO.DayStat> dayMap = new LinkedHashMap<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            TrainingStatsVO.DayStat ds = new TrainingStatsVO.DayStat();
            ds.setDate(d);
            ds.setCount(0);
            ds.setSets(0);
            ds.setVolume(BigDecimal.ZERO);
            dayMap.put(d, ds);
        }
        int weekCount = 0;
        for (TrainingRecord r : records) {
            TrainingStatsVO.DayStat ds = r.getTrainDate() == null ? null : dayMap.get(r.getTrainDate());
            if (ds == null) {
                continue;
            }
            ds.setCount(ds.getCount() + 1);
            ds.setSets(ds.getSets() + (r.getTotalSets() == null ? 0 : r.getTotalSets()));
            ds.setVolume(ds.getVolume().add(r.getTotalVolume() == null ? BigDecimal.ZERO : r.getTotalVolume()));
            weekCount++;
        }
        vo.setWeekCount(weekCount);
        vo.setWeek(new ArrayList<>(dayMap.values()));

        // 常用动作排行：把已完成记录的每组拉出来按动作聚合（个人数据量小，内存里算足够）
        List<Long> ids = records.stream().map(TrainingRecord::getId).collect(Collectors.toList());
        List<TrainingRecordSet> sets = ids.isEmpty() ? Collections.emptyList()
                : setMapper.selectList(new LambdaQueryWrapper<TrainingRecordSet>()
                        .in(TrainingRecordSet::getRecordId, ids)
                        .gt(TrainingRecordSet::getReps, 0));
        Map<String, TrainingStatsVO.TopAction> topMap = new HashMap<>();
        for (TrainingRecordSet s : sets) {
            String key = s.getActionId() != null ? ("i" + s.getActionId()) : ("n" + s.getActionName());
            TrainingStatsVO.TopAction ta = topMap.computeIfAbsent(key, k -> {
                TrainingStatsVO.TopAction t = new TrainingStatsVO.TopAction();
                t.setActionId(s.getActionId());
                t.setName(s.getActionName());
                t.setPart(s.getPart());
                t.setSets(0);
                t.setVolume(BigDecimal.ZERO);
                t.setMaxWeight(BigDecimal.ZERO);
                return t;
            });
            int reps = s.getReps() == null ? 0 : s.getReps();
            BigDecimal w = s.getWeight() == null ? BigDecimal.ZERO : s.getWeight();
            ta.setSets(ta.getSets() + 1);
            ta.setVolume(ta.getVolume().add(w.multiply(BigDecimal.valueOf(reps))));
            if (w.compareTo(ta.getMaxWeight()) > 0) {
                ta.setMaxWeight(w);
            }
        }
        List<TrainingStatsVO.TopAction> top = new ArrayList<>(topMap.values());
        top.sort(Comparator.comparing(TrainingStatsVO.TopAction::getSets).reversed()
                .thenComparing(TrainingStatsVO.TopAction::getVolume, Comparator.reverseOrder()));
        vo.setTopActions(top.size() > 6 ? new ArrayList<>(top.subList(0, 6)) : top);
        return vo;
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private void requireLogin(Long memberId) {
        if (memberId == null) {
            throw new BizException(401, "请先登录");
        }
    }

    private TrainingRecord activeRecord(Long memberId) {
        return recordMapper.selectOne(new LambdaQueryWrapper<TrainingRecord>()
                .eq(TrainingRecord::getMemberId, memberId)
                .eq(TrainingRecord::getStatus, STATUS_ACTIVE)
                .orderByDesc(TrainingRecord::getId)
                .last("LIMIT 1"));
    }

    /** 记录存在且属于当前会员 */
    private TrainingRecord requireOwnedRecord(Long memberId, Long recordId) {
        requireLogin(memberId);
        TrainingRecord rec = recordId == null ? null : recordMapper.selectById(recordId);
        if (rec == null || !memberId.equals(rec.getMemberId())) {
            throw new BizException("训练记录不存在");
        }
        return rec;
    }

    /** 记录存在、属于当前会员、而且是进行中的（已完成的不允许再改） */
    private TrainingRecord requireActiveRecord(Long memberId, Long recordId) {
        TrainingRecord rec = requireOwnedRecord(memberId, recordId);
        if (!Integer.valueOf(STATUS_ACTIVE).equals(rec.getStatus())) {
            throw new BizException("这次训练已经结束了，不能再修改");
        }
        return rec;
    }

    private List<TrainingRecordSet> setsOf(Long recordId) {
        return setMapper.selectList(new LambdaQueryWrapper<TrainingRecordSet>()
                .eq(TrainingRecordSet::getRecordId, recordId)
                .orderByAsc(TrainingRecordSet::getSort)
                .orderByAsc(TrainingRecordSet::getSetNo)
                .orderByAsc(TrainingRecordSet::getId));
    }

    /** 列表 / 日历用：不带 actions，只带 actionCount（去重动作数） */
    private List<TrainingRecordVO> toSummaryList(List<TrainingRecord> records) {
        if (records.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> ids = records.stream().map(TrainingRecord::getId).collect(Collectors.toList());
        List<TrainingRecordSet> allSets = setMapper.selectList(new LambdaQueryWrapper<TrainingRecordSet>()
                .in(TrainingRecordSet::getRecordId, ids));
        Map<Long, Set<String>> keyMap = new HashMap<>();
        for (TrainingRecordSet s : allSets) {
            // 没填次数的组算没练：动作数和记录详情里"实际练了几个动作"保持同一口径
            if (s.getReps() == null || s.getReps() <= 0) {
                continue;
            }
            String key = s.getActionId() != null ? ("i" + s.getActionId()) : ("n" + s.getActionName());
            keyMap.computeIfAbsent(s.getRecordId(), k -> new java.util.HashSet<>()).add(key);
        }
        List<TrainingRecordVO> result = new ArrayList<>();
        for (TrainingRecord r : records) {
            TrainingRecordVO vo = toVO(r, false);
            vo.setActionCount(keyMap.getOrDefault(r.getId(), Collections.emptySet()).size());
            result.add(vo);
        }
        return result;
    }

    private TrainingRecordVO toVO(TrainingRecord rec, boolean withActions) {
        TrainingRecordVO vo = new TrainingRecordVO();
        vo.setId(rec.getId());
        vo.setPlanId(rec.getPlanId());
        vo.setDayNo(rec.getDayNo());
        vo.setTitle(rec.getTitle());
        vo.setTrainDate(rec.getTrainDate());
        vo.setStartTime(rec.getStartTime());
        vo.setEndTime(rec.getEndTime());
        vo.setDurationMin(rec.getDurationMin());
        vo.setTotalSets(rec.getTotalSets());
        vo.setTotalReps(rec.getTotalReps());
        vo.setTotalVolume(rec.getTotalVolume());
        vo.setStatus(rec.getStatus());
        if (rec.getPlanId() != null) {
            TrainingPlan plan = planMapper.selectById(rec.getPlanId());
            vo.setPlanTitle(plan == null ? null : plan.getTitle());
        }
        if (withActions) {
            List<TrainingRecordSet> sets = setsOf(rec.getId());
            // 动作库里的器材类型一次查出来：前端重量输入框按器材显示「自重」或「kg」占位
            List<Long> actIds = sets.stream().map(TrainingRecordSet::getActionId)
                    .filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
            Map<Long, TrainingAction> actMap = actIds.isEmpty() ? Collections.emptyMap()
                    : actionMapper.selectBatchIds(actIds).stream()
                            .collect(Collectors.toMap(TrainingAction::getId, a -> a, (a, b) -> a));
            Map<String, TrainingRecordVO.WorkoutActionVO> map = new LinkedHashMap<>();
            for (TrainingRecordSet s : sets) {
                String key = s.getActionId() != null ? ("i" + s.getActionId()) : ("n" + s.getActionName());
                TrainingRecordVO.WorkoutActionVO a = map.computeIfAbsent(key, k -> {
                    TrainingRecordVO.WorkoutActionVO x = new TrainingRecordVO.WorkoutActionVO();
                    x.setActionId(s.getActionId());
                    x.setActionName(s.getActionName());
                    x.setPart(s.getPart());
                    TrainingAction act = s.getActionId() == null ? null : actMap.get(s.getActionId());
                    x.setEquipment(act == null ? null : act.getEquipment());
                    x.setSort(s.getSort());
                    x.setSets(new ArrayList<>());
                    return x;
                });
                TrainingRecordVO.WorkoutSetVO sv = new TrainingRecordVO.WorkoutSetVO();
                sv.setId(s.getId());
                sv.setSetNo(s.getSetNo());
                sv.setWeight(s.getWeight());
                sv.setReps(s.getReps());
                sv.setTargetReps(s.getTargetReps());
                a.getSets().add(sv);
            }
            vo.setActions(new ArrayList<>(map.values()));
            vo.setActionCount(map.size());
        }
        return vo;
    }

    private List<Integer> parseSets(String sets) {
        List<Integer> list = new ArrayList<>();
        if (sets == null || sets.isBlank()) {
            return list;
        }
        for (String s : sets.split(",")) {
            try {
                list.add(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
                // 脏数据忽略
            }
        }
        return list;
    }
}