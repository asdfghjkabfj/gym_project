package com.apesource.training.service;

import com.apesource.training.domain.TrainingAction;
import com.apesource.training.dto.TrainingPlanDetailVO;
import com.apesource.training.dto.TrainingPlanVO;

import java.util.List;

public interface ITrainingService {

    /** 推荐训练计划列表（带着会员看哪套是"当前在练"） */
    List<TrainingPlanVO> listPlans(Long memberId);

    /** 训练计划详情：计划信息 + 训练日 + 动作（组数/RM/组歇） */
    TrainingPlanDetailVO getPlanDetail(Long planId, Long memberId);

    /** 选择训练计划：旧计划置为已结束，新计划开始日期为今天 */
    TrainingPlanDetailVO selectPlan(Long memberId, Long planId);

    /** 会员当前正在练的计划（没选过返回 null）；带"今天是周期第几天" */
    TrainingPlanDetailVO myPlan(Long memberId);

    /** 取消当前计划 */
    void cancelMyPlan(Long memberId);

    /** 动作库，可按部位筛选 */
    List<TrainingAction> listActions(String part);
}