package com.apesource.training.controller;

import com.apesource.common.BizException;
import com.apesource.common.Result;
import com.apesource.common.security.AuthConst;
import com.apesource.training.domain.TrainingAction;
import com.apesource.training.dto.TrainingPlanDetailVO;
import com.apesource.training.dto.TrainingPlanVO;
import com.apesource.training.service.ITrainingService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 训练模块接口（网关前缀 /api/training/**，StripPrefix=1 后到这里是 /training/**）
 * 会员身份取网关注入的 X-User-Id；直连 8083 调试时也允许用 memberId 参数兜底。
 */
@RestController
@RequestMapping("/training")
public class TrainingController {

    private final ITrainingService trainingService;

    public TrainingController(ITrainingService trainingService) {
        this.trainingService = trainingService;
    }

    /** 推荐训练计划列表（选择训练计划弹层） */
    @GetMapping("/plan/list")
    public Result<List<TrainingPlanVO>> planList(
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId, false);
        return Result.ok(trainingService.listPlans(uid));
    }

    /** 训练计划详情（计划详情页） */
    @GetMapping("/plan/{id}")
    public Result<TrainingPlanDetailVO> planDetail(
            @PathVariable Long id,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId, false);
        return Result.ok(trainingService.getPlanDetail(id, uid));
    }

    /** 选择训练计划：选择后进入计划详情，确认后开始练 */
    @PostMapping("/plan/{id}/select")
    public Result<TrainingPlanDetailVO> selectPlan(
            @PathVariable Long id,
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId, true);
        return Result.ok("已选择训练计划", trainingService.selectPlan(uid, id));
    }

    /** 我的当前训练计划（没选过返回 data=null） */
    @GetMapping("/my-plan")
    public Result<TrainingPlanDetailVO> myPlan(
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId, true);
        return Result.ok(trainingService.myPlan(uid));
    }

    /** 取消当前训练计划 */
    @DeleteMapping("/my-plan")
    public Result<Void> cancelMyPlan(
            @RequestHeader(value = AuthConst.HEADER_USER_ID, required = false) Long headerUid,
            @RequestParam(required = false) Long memberId) {
        Long uid = resolveUid(headerUid, memberId, true);
        trainingService.cancelMyPlan(uid);
        return Result.ok();
    }

    /** 动作库列表，可按部位筛选：/training/action/list?part=胸 */
    @GetMapping("/action/list")
    public Result<List<TrainingAction>> actionList(@RequestParam(required = false) String part) {
        return Result.ok(trainingService.listActions(part));
    }

    private Long resolveUid(Long headerUid, Long paramMemberId, boolean required) {
        Long uid = headerUid != null ? headerUid : paramMemberId;
        if (required && uid == null) {
            throw new BizException(401, "请先登录");
        }
        return uid;
    }
}