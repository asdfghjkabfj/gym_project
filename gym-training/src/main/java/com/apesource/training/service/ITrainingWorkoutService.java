package com.apesource.training.service;

import com.apesource.training.dto.TrainingRecordVO;
import com.apesource.training.dto.TrainingStatsVO;

import java.math.BigDecimal;
import java.util.List;

/**
 * 训练记录：随心练 / 计划训练的开始、记组、完成，以及训练日历、记录列表、复盘统计
 */
public interface ITrainingWorkoutService {

    /** 开始训练：planId 和 dayNo 都为空 = 随心练；否则按当天计划动作预填每组目标次数 */
    TrainingRecordVO startWorkout(Long memberId, Long planId, Integer dayNo);

    /** 当前进行中的训练（没在训练返回 null），训练页用来显示"继续训练" */
    TrainingRecordVO activeWorkout(Long memberId);

    /** 随心练里往本次训练加一个动作（默认带 1 组空记录） */
    TrainingRecordVO addAction(Long memberId, Long recordId, Long actionId);

    /** 给某个动作再加一组（默认沿用上一组的重量，次数留空等填） */
    TrainingRecordVO addSet(Long memberId, Long recordId, Long actionId);

    /** 修改一组的重量 / 次数 */
    TrainingRecordVO updateSet(Long memberId, Long setId, BigDecimal weight, Integer reps);

    /** 删除某一组（同一动作剩下的组自动重新编号） */
    TrainingRecordVO removeSet(Long memberId, Long setId);

    /** 移除整个动作（连同它的所有组） */
    TrainingRecordVO removeAction(Long memberId, Long recordId, Long actionId);

    /** 完成训练：按填了次数的组汇总组数 / 次数 / 容量，写入时长并置为已完成 */
    TrainingRecordVO finishWorkout(Long memberId, Long recordId);

    /** 取消进行中的训练（直接删掉这条记录和它的组） */
    void cancelWorkout(Long memberId, Long recordId);

    /** 已完成的训练记录列表（按日期从新到旧） */
    List<TrainingRecordVO> listRecords(Long memberId, Integer limit);

    /** 训练日历：某年某月每一天已完成的训练（不传年月默认本月） */
    List<TrainingRecordVO> calendar(Long memberId, Integer year, Integer month);

    /** 某次训练的详情（含每个动作每一组的重量 / 次数） */
    TrainingRecordVO recordDetail(Long memberId, Long recordId);

    /** 复盘统计：累计、本月、近 7 天、常用动作排行 */
    TrainingStatsVO stats(Long memberId);
}