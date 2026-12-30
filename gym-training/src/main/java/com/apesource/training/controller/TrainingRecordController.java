package com.apesource.training.controller;

import com.apesource.common.BizException;
import com.apesource.common.Result;
import com.apesource.common.security.AuthConst;
import com.apesource.training.dto.TrainingRecordVO;
import com.apesource.training.dto.TrainingStatsVO;
import com.apesource.training.service.ITrainingWorkoutService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/**
 * 训练记录接口：随心练 / 计划训练的开始、记组、完成，以及训练日历、记录、复盘
 * 网关前缀 /api/training/**，StripPrefix=1 后到这里是 /training/**
 */
@RestController
@RequestMapping("/training")
public class TrainingRecordController {

    private final ITrainingWorkoutService workoutService;

    public TrainingRecordController(ITrainingWorkoutService workoutService) {
        this.workoutService = workoutService;
    }

    /** 开始训练：不传 planId 就是随心练；传 planId + dayNo 则按计划当日动作预填 */
    @PostMapping("/workout/start")
    public Result<TrainingRecordVO> start(
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId,
            @RequestParam(required = false) Long planId,
            @RequestParam(required = false) Integer dayNo) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok(workoutService.startWorkout(uid, planId, dayNo));
    }

    /** 当前进行中的训练（没有返回 data=null） */
    @GetMapping("/workout/active")
    public Result<TrainingRecordVO> active(
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok(workoutService.activeWorkout(uid));
    }

    /** 往进行中的训练里加一个动作（随心练） */
    @PostMapping("/workout/{recordId}/action")
    public Result<TrainingRecordVO> addAction(
            @PathVariable Long recordId,
            @RequestParam Long actionId,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok("已添加动作", workoutService.addAction(uid, recordId, actionId));
    }

    /** 给某个动作再加一组 */
    @PostMapping("/workout/{recordId}/action/{actionId}/set")
    public Result<TrainingRecordVO> addSet(
            @PathVariable Long recordId,
            @PathVariable Long actionId,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok(workoutService.addSet(uid, recordId, actionId));
    }

    /** 修改一组的重量 / 次数 */
    @PutMapping("/workout/set/{setId}")
    public Result<TrainingRecordVO> updateSet(
            @PathVariable Long setId,
            @RequestParam(required = false) BigDecimal weight,
            @RequestParam(required = false) Integer reps,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok(workoutService.updateSet(uid, setId, weight, reps));
    }

    /** 删除某一组 */
    @DeleteMapping("/workout/set/{setId}")
    public Result<TrainingRecordVO> removeSet(
            @PathVariable Long setId,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok("已删除这一组", workoutService.removeSet(uid, setId));
    }

    /** 移除整个动作（连同它的所有组） */
    @DeleteMapping("/workout/{recordId}/action/{actionId}")
    public Result<TrainingRecordVO> removeAction(
            @PathVariable Long recordId,
            @PathVariable Long actionId,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok("已移除动作", workoutService.removeAction(uid, recordId, actionId));
    }

    /** 完成训练 */
    @PostMapping("/workout/{recordId}/finish")
    public Result<TrainingRecordVO> finish(
            @PathVariable Long recordId,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok("训练完成，已记录", workoutService.finishWorkout(uid, recordId));
    }

    /** 取消进行中的训练 */
    @DeleteMapping("/workout/{recordId}")
    public Result<Void> cancel(
            @PathVariable Long recordId,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        workoutService.cancelWorkout(uid, recordId);
        return Result.ok();
    }

    /** 已完成的训练记录列表 */
    @GetMapping("/record/list")
    public Result<List<TrainingRecordVO>> recordList(
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId,
            @RequestParam(required = false) Integer limit) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok(workoutService.listRecords(uid, limit));
    }

    /** 某次训练的详情 */
    @GetMapping("/record/{recordId}")
    public Result<TrainingRecordVO> recordDetail(
            @PathVariable Long recordId,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok(workoutService.recordDetail(uid, recordId));
    }

    /** 训练日历：某年某月每天的已完成训练 */
    @GetMapping("/calendar")
    public Result<List<TrainingRecordVO>> calendar(
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok(workoutService.calendar(uid, year, month));
    }

    /** 复盘统计 */
    @GetMapping("/stats")
    public Result<TrainingStatsVO> stats(
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId);
        return Result.ok(workoutService.stats(uid));
    }

    private Long resolveUid(Long headerUid, Long paramMemberId) {
        Long uid = headerUid != null ? headerUid : paramMemberId;
        if (uid == null) {
            throw new BizException(401, "请先登录");
        }
        return uid;
    }
}