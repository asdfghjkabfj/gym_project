package com.apesource.training.service.impl;

import com.apesource.common.BizException;
import com.apesource.training.domain.TrainingAction;
import com.apesource.training.domain.TrainingPlan;
import com.apesource.training.domain.TrainingPlanDay;
import com.apesource.training.domain.TrainingPlanItem;
import com.apesource.training.domain.TrainingPlanWarmup;
import com.apesource.training.domain.TrainingUserPlan;
import com.apesource.training.dto.TrainingDayVO;
import com.apesource.training.dto.TrainingItemVO;
import com.apesource.training.dto.TrainingPlanDetailVO;
import com.apesource.training.dto.TrainingPlanVO;
import com.apesource.training.dto.TrainingWarmupVO;
import com.apesource.training.mapper.TrainingActionMapper;
import com.apesource.training.mapper.TrainingPlanDayMapper;
import com.apesource.training.mapper.TrainingPlanItemMapper;
import com.apesource.training.mapper.TrainingPlanMapper;
import com.apesource.training.mapper.TrainingPlanWarmupMapper;
import com.apesource.training.mapper.TrainingUserPlanMapper;
import com.apesource.training.service.ITrainingService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class TrainingServiceImpl implements ITrainingService {

    private final TrainingPlanMapper planMapper;
    private final TrainingPlanDayMapper dayMapper;
    private final TrainingPlanItemMapper itemMapper;
    private final TrainingActionMapper actionMapper;
    private final TrainingPlanWarmupMapper warmupMapper;
    private final TrainingUserPlanMapper userPlanMapper;

    public TrainingServiceImpl(TrainingPlanMapper planMapper,
                               TrainingPlanDayMapper dayMapper,
                               TrainingPlanItemMapper itemMapper,
                               TrainingActionMapper actionMapper,
                               TrainingPlanWarmupMapper warmupMapper,
                               TrainingUserPlanMapper userPlanMapper) {
        this.planMapper = planMapper;
        this.dayMapper = dayMapper;
        this.itemMapper = itemMapper;
        this.actionMapper = actionMapper;
        this.warmupMapper = warmupMapper;
        this.userPlanMapper = userPlanMapper;
    }

    /** 会员当前进行中的计划（同一会员同时只会有一条 status=1） */
    private TrainingUserPlan activePlan(Long memberId) {
        if (memberId == null) {
            return null;
        }
        return userPlanMapper.selectOne(new LambdaQueryWrapper<TrainingUserPlan>()
                .eq(TrainingUserPlan::getMemberId, memberId)
                .eq(TrainingUserPlan::getStatus, 1)
                .orderByDesc(TrainingUserPlan::getId)
                .last("LIMIT 1"));
    }

    @Override
    public List<TrainingPlanVO> listPlans(Long memberId) {
        List<TrainingPlan> plans = planMapper.selectList(new LambdaQueryWrapper<TrainingPlan>()
                .eq(TrainingPlan::getStatus, 1)
                .orderByAsc(TrainingPlan::getSort)
                .orderByAsc(TrainingPlan::getId));
        if (plans.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> planIds = plans.stream().map(TrainingPlan::getId).collect(Collectors.toList());

        // 一次把所有计划的训练日、动作明细查出来，在内存里按计划分组统计（数据量小，避免 N+1 查询）
        List<TrainingPlanDay> allDays = dayMapper.selectList(new LambdaQueryWrapper<TrainingPlanDay>()
                .in(TrainingPlanDay::getPlanId, planIds));
        List<Long> trainDayIds = allDays.stream()
                .filter(d -> !Integer.valueOf(1).equals(d.getIsRest()))
                .map(TrainingPlanDay::getId)
                .collect(Collectors.toList());
        List<TrainingPlanItem> allItems = trainDayIds.isEmpty() ? Collections.emptyList()
                : itemMapper.selectList(new LambdaQueryWrapper<TrainingPlanItem>()
                        .in(TrainingPlanItem::getDayId, trainDayIds));

        Map<Long, Long> dayPlanMap = allDays.stream()
                .collect(Collectors.toMap(TrainingPlanDay::getId, TrainingPlanDay::getPlanId, (a, b) -> a));

        // planId -> 训练日数（不含休息日）
        Map<Long, Integer> dayCountMap = new HashMap<>();
        for (TrainingPlanDay d : allDays) {
            if (!Integer.valueOf(1).equals(d.getIsRest())) {
                dayCountMap.merge(d.getPlanId(), 1, Integer::sum);
            }
        }
        // planId -> 动作数（各训练日动作明细条数之和，和详情页的"22 个动作 · 4 个训练日"口径一致）
        Map<Long, Integer> actionCountMap = new HashMap<>();
        for (TrainingPlanItem it : allItems) {
            Long pid = dayPlanMap.get(it.getDayId());
            if (pid != null) {
                actionCountMap.merge(pid, 1, Integer::sum);
            }
        }

        TrainingUserPlan active = activePlan(memberId);
        Long activePlanId = active == null ? null : active.getPlanId();

        List<TrainingPlanVO> result = new ArrayList<>();
        for (TrainingPlan p : plans) {
            TrainingPlanVO vo = new TrainingPlanVO();
            vo.setId(p.getId());
            vo.setTitle(p.getTitle());
            vo.setSubtitle(p.getSubtitle());
            vo.setTags(splitTags(p.getTags()));
            vo.setRhythm(p.getRhythm());
            vo.setDurationMin(p.getDurationMin());
            vo.setCoach(p.getCoach());
            vo.setDayCount(dayCountMap.getOrDefault(p.getId(), 0));
            vo.setActionCount(actionCountMap.getOrDefault(p.getId(), 0));
            vo.setSelected(p.getId().equals(activePlanId));
            result.add(vo);
        }
        return result;
    }

    @Override
    public TrainingPlanDetailVO getPlanDetail(Long planId, Long memberId) {
        TrainingPlan plan = planMapper.selectById(planId);
        if (plan == null || !Integer.valueOf(1).equals(plan.getStatus())) {
            throw new BizException("训练计划不存在或已下架");
        }
        List<TrainingPlanDay> days = dayMapper.selectList(new LambdaQueryWrapper<TrainingPlanDay>()
                .eq(TrainingPlanDay::getPlanId, planId)
                .orderByAsc(TrainingPlanDay::getDayNo)
                .orderByAsc(TrainingPlanDay::getId));

        List<Long> trainDayIds = days.stream()
                .filter(d -> !Integer.valueOf(1).equals(d.getIsRest()))
                .map(TrainingPlanDay::getId)
                .collect(Collectors.toList());
        List<TrainingPlanItem> items = trainDayIds.isEmpty() ? Collections.emptyList()
                : itemMapper.selectList(new LambdaQueryWrapper<TrainingPlanItem>()
                        .in(TrainingPlanItem::getDayId, trainDayIds)
                        .orderByAsc(TrainingPlanItem::getSort)
                        .orderByAsc(TrainingPlanItem::getId));

        Set<Long> actionIds = items.stream().map(TrainingPlanItem::getActionId).collect(Collectors.toSet());
        Map<Long, TrainingAction> actionMap = actionIds.isEmpty() ? Collections.emptyMap()
                : actionMapper.selectBatchIds(actionIds).stream()
                        .collect(Collectors.toMap(TrainingAction::getId, a -> a, (a, b) -> a));

        // 热身动作按训练日分组
        List<TrainingPlanWarmup> warmups = trainDayIds.isEmpty() ? Collections.emptyList()
                : warmupMapper.selectList(new LambdaQueryWrapper<TrainingPlanWarmup>()
                        .in(TrainingPlanWarmup::getDayId, trainDayIds)
                        .orderByAsc(TrainingPlanWarmup::getSort)
                        .orderByAsc(TrainingPlanWarmup::getId));
        Map<Long, List<TrainingWarmupVO>> warmupMap = new LinkedHashMap<>();
        for (TrainingPlanWarmup w : warmups) {
            TrainingWarmupVO wv = new TrainingWarmupVO();
            wv.setId(w.getId());
            wv.setName(w.getName());
            wv.setSetsText(w.getSetsText());
            warmupMap.computeIfAbsent(w.getDayId(), k -> new ArrayList<>()).add(wv);
        }

        // dayId -> 动作明细 VO 列表
        Map<Long, List<TrainingItemVO>> itemMap = new LinkedHashMap<>();
        for (TrainingPlanItem it : items) {
            TrainingAction act = actionMap.get(it.getActionId());
            TrainingItemVO iv = new TrainingItemVO();
            iv.setId(it.getId());
            iv.setActionId(it.getActionId());
            iv.setName(act == null ? ("动作 #" + it.getActionId()) : act.getName());
            iv.setPart(act == null ? null : act.getPart());
            iv.setEquipment(act == null ? null : act.getEquipment());
            iv.setIntro(act == null ? null : act.getIntro());
            iv.setSort(it.getSort());
            iv.setSets(parseSets(it.getSets()));
            iv.setSetsCount(iv.getSets().size());
            iv.setRestSec(it.getRestSec());
            iv.setRm(it.getRm());
            iv.setGroupType(it.getGroupType() == null ? 0 : it.getGroupType());
            iv.setTip(it.getTip());
            itemMap.computeIfAbsent(it.getDayId(), k -> new ArrayList<>()).add(iv);
        }

        List<TrainingDayVO> dayVOs = new ArrayList<>();
        int trainDayCount = 0;
        for (TrainingPlanDay d : days) {
            boolean rest = Integer.valueOf(1).equals(d.getIsRest());
            TrainingDayVO dv = new TrainingDayVO();
            dv.setId(d.getId());
            dv.setDayNo(d.getDayNo());
            dv.setTitle(d.getTitle());
            dv.setRest(rest);
            dv.setWarmups(rest ? Collections.emptyList() : warmupMap.getOrDefault(d.getId(), Collections.emptyList()));
            dv.setActions(rest ? Collections.emptyList() : itemMap.getOrDefault(d.getId(), Collections.emptyList()));
            if (!rest) {
                trainDayCount++;
            }
            dayVOs.add(dv);
        }

        TrainingUserPlan active = activePlan(memberId);

        TrainingPlanDetailVO vo = new TrainingPlanDetailVO();
        vo.setId(plan.getId());
        vo.setTitle(plan.getTitle());
        vo.setSubtitle(plan.getSubtitle());
        vo.setTags(splitTags(plan.getTags()));
        vo.setRhythm(plan.getRhythm());
        vo.setDurationMin(plan.getDurationMin());
        vo.setCoach(plan.getCoach());
        vo.setDayCount(trainDayCount);
        vo.setActionCount(items.size());
        vo.setSelected(active != null && planId.equals(active.getPlanId()));
        vo.setDays(dayVOs);
        // 当前在练的计划：顺手把"今天是周期第几天"一起算好，计划详情里才能标出「今天」按钮
        if (Boolean.TRUE.equals(vo.getSelected())) {
            fillToday(vo, active);
            vo.setMyPlanId(active.getId());
            vo.setStartDate(active.getStartDate());
        }
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrainingPlanDetailVO selectPlan(Long memberId, Long planId) {
        if (memberId == null) {
            throw new BizException(401, "请先登录");
        }
        TrainingPlan plan = planMapper.selectById(planId);
        if (plan == null || !Integer.valueOf(1).equals(plan.getStatus())) {
            throw new BizException("训练计划不存在或已下架");
        }
        TrainingUserPlan active = activePlan(memberId);
        if (active != null && planId.equals(active.getPlanId())) {
            // 已经选了这套计划：幂等返回，不重置开始日期
            return myPlan(memberId);
        }
        if (active != null) {
            // 换计划：旧的置为已结束
            TrainingUserPlan end = new TrainingUserPlan();
            end.setId(active.getId());
            end.setStatus(0);
            userPlanMapper.updateById(end);
        }
        TrainingUserPlan up = new TrainingUserPlan();
        up.setMemberId(memberId);
        up.setPlanId(planId);
        up.setStatus(1);
        up.setStartDate(LocalDate.now());
        userPlanMapper.insert(up);
        return myPlan(memberId);
    }

    @Override
    public TrainingPlanDetailVO myPlan(Long memberId) {
        TrainingUserPlan active = activePlan(memberId);
        if (active == null) {
            return null;
        }
        TrainingPlanDetailVO vo = getPlanDetail(active.getPlanId(), memberId);
        vo.setMyPlanId(active.getId());
        vo.setStartDate(active.getStartDate());
        fillToday(vo, active);
        return vo;
    }

    /** 按开始日期推算今天是周期里的第几天：Day1..DayN 循环（休息日也算一天） */
    private void fillToday(TrainingPlanDetailVO vo, TrainingUserPlan active) {
        if (active == null || active.getStartDate() == null || vo == null) {
            return;
        }
        List<TrainingDayVO> days = vo.getDays();
        if (days == null || days.isEmpty()) {
            return;
        }
        int total = days.stream().mapToInt(TrainingDayVO::getDayNo).max().orElse(1);
        long elapsed = ChronoUnit.DAYS.between(active.getStartDate(), LocalDate.now());
        int todayNo = (int) ((elapsed % total + total) % total) + 1;
        vo.setTodayDayNo(todayNo);
        for (TrainingDayVO d : days) {
            if (d.getDayNo() != null && d.getDayNo() == todayNo) {
                vo.setTodayTitle(d.getTitle());
                vo.setTodayRest(Boolean.TRUE.equals(d.getRest()));
                break;
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelMyPlan(Long memberId) {
        if (memberId == null) {
            throw new BizException(401, "请先登录");
        }
        TrainingUserPlan active = activePlan(memberId);
        if (active == null) {
            return;
        }
        TrainingUserPlan end = new TrainingUserPlan();
        end.setId(active.getId());
        end.setStatus(0);
        userPlanMapper.updateById(end);
    }

    @Override
    public List<TrainingAction> listActions(String part) {
        LambdaQueryWrapper<TrainingAction> qw = new LambdaQueryWrapper<>();
        if (part != null && !part.isBlank()) {
            qw.eq(TrainingAction::getPart, part.trim());
        }
        qw.orderByAsc(TrainingAction::getId);
        return actionMapper.selectList(qw);
    }

    private List<String> splitTags(String tags) {
        if (tags == null || tags.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(tags.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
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
                // 非法数字直接忽略，不让一条脏数据把整个详情接口打挂
            }
        }
        return list;
    }
}