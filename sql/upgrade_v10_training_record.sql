-- ============================================================
-- v10：训练记录（训练日历 / 随心练 / 记录 / 复盘 的数据基础）
-- 结构：training_record 一次训练（计划训练或随心练，status 1进行中 2已完成）
--       training_record_set 这次训练里每一组的重量与次数
-- 说明：只 CREATE TABLE IF NOT EXISTS，不删旧表；演示历史数据只在李娜(member_id=2)
--       一条记录都没有时才插入，可重复执行
-- ============================================================

-- ----------------------------
-- 一次训练
-- ----------------------------
CREATE TABLE IF NOT EXISTS `training_record` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `member_id`    BIGINT       NOT NULL COMMENT '会员 id',
  `plan_id`      BIGINT       DEFAULT NULL COMMENT '训练计划 id；随心练为空',
  `day_no`       INT          DEFAULT NULL COMMENT '计划里的第几个训练日；随心练为空',
  `title`        VARCHAR(100) NOT NULL COMMENT '训练标题：计划训练=当日主题（如 胸+肩中束+三头），随心练=随心练',
  `train_date`   DATE         NOT NULL COMMENT '训练日期（用于训练日历）',
  `start_time`   DATETIME     NOT NULL COMMENT '开始时间',
  `end_time`     DATETIME     DEFAULT NULL COMMENT '结束时间（完成训练时写入）',
  `duration_min` INT          NOT NULL DEFAULT 0 COMMENT '时长（分钟）',
  `total_sets`   INT          NOT NULL DEFAULT 0 COMMENT '完成组数（次数>0 的组）',
  `total_reps`   INT          NOT NULL DEFAULT 0 COMMENT '完成总次数',
  `total_volume` DECIMAL(12,1) NOT NULL DEFAULT 0 COMMENT '总容量 kg = Σ(重量 × 次数)',
  `status`       TINYINT      NOT NULL DEFAULT 1 COMMENT '1进行中 2已完成',
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_member_date` (`member_id`, `train_date`),
  KEY `idx_member_status` (`member_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='训练记录（一次训练）';

-- ----------------------------
-- 每组记录
-- ----------------------------
CREATE TABLE IF NOT EXISTS `training_record_set` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `record_id`    BIGINT       NOT NULL COMMENT '所属训练记录 id',
  `action_id`    BIGINT       DEFAULT NULL COMMENT '动作库动作 id',
  `action_name`  VARCHAR(100) NOT NULL COMMENT '动作名称快照',
  `part`         VARCHAR(20)  DEFAULT NULL COMMENT '部位快照：胸/背/腿/肩/手臂/核心',
  `sort`         INT          NOT NULL DEFAULT 0 COMMENT '动作在本次训练里的顺序',
  `set_no`       INT          NOT NULL DEFAULT 1 COMMENT '第几组',
  `weight`       DECIMAL(6,1) NOT NULL DEFAULT 0 COMMENT '重量 kg（自重动作记 0）',
  `reps`         INT          NOT NULL DEFAULT 0 COMMENT '完成次数（0 表示还没做）',
  `target_reps`  VARCHAR(20)  DEFAULT NULL COMMENT '计划目标次数，如 12 或 8-12；随心练为空',
  PRIMARY KEY (`id`),
  KEY `idx_record` (`record_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='训练记录明细（每组重量/次数）';

-- ----------------------------
-- 演示历史数据：李娜(member_id=2) 最近两周的训练，方便直接看到训练日历和复盘效果
-- 只在李娜一条记录都没有时插入
-- ----------------------------
INSERT INTO `training_record`
  (`member_id`, `plan_id`, `day_no`, `title`, `train_date`, `start_time`, `end_time`, `duration_min`, `total_sets`, `total_reps`, `total_volume`, `status`)
SELECT t.* FROM (
  SELECT 2 AS member_id, 1 AS plan_id, 1 AS day_no, '胸+肩中束+三头' AS title, '2026-12-07' AS train_date,
         '2026-12-07 19:00:00' AS start_time, '2026-12-07 20:20:00' AS end_time, 80 AS duration_min,
         15 AS total_sets, 171 AS total_reps, 3486 AS total_volume, 2 AS status
  UNION ALL
  SELECT 2, 1, 2, '背+二头', '2026-12-09', '2026-12-09 19:05:00', '2026-12-09 20:15:00', 70, 11, 135, 3870, 2
  UNION ALL
  SELECT 2, 1, 3, '腿+肩', '2026-12-11', '2026-12-11 18:40:00', '2026-12-11 19:55:00', 75, 12, 144, 3720, 2
  UNION ALL
  SELECT 2, NULL, NULL, '随心练', '2026-12-14', '2026-12-14 20:00:00', '2026-12-14 20:50:00', 50, 10, 116, 2940, 2
  UNION ALL
  SELECT 2, 1, 1, '胸+肩中束+三头', '2026-12-16', '2026-12-16 19:20:00', '2026-12-16 20:40:00', 80, 14, 168, 4474, 2
) t
WHERE NOT EXISTS (SELECT 1 FROM `training_record` r WHERE r.`member_id` = 2);

-- 12-07 Day1 胸+肩中束+三头
SET @r1 = (SELECT id FROM `training_record` WHERE member_id = 2 AND train_date = '2026-12-07' ORDER BY id DESC LIMIT 1);
INSERT INTO `training_record_set` (`record_id`, `action_id`, `action_name`, `part`, `sort`, `set_no`, `weight`, `reps`, `target_reps`)
SELECT * FROM (
  SELECT @r1 AS rid, 1 AS aid, '杠铃卧推' AS an, '胸' AS pt, 1 AS so, 1 AS sn, 50 AS w, 15 AS r, '15' AS tr
  UNION ALL SELECT @r1, 1, '杠铃卧推', '胸', 1, 2, 55, 12, '12'
  UNION ALL SELECT @r1, 1, '杠铃卧推', '胸', 1, 3, 60, 10, '10'
  UNION ALL SELECT @r1, 1, '杠铃卧推', '胸', 1, 4, 60, 8, '8'
  UNION ALL SELECT @r1, 2, '哑铃上斜卧推', '胸', 2, 1, 16, 12, '12'
  UNION ALL SELECT @r1, 2, '哑铃上斜卧推', '胸', 2, 2, 16, 12, '12'
  UNION ALL SELECT @r1, 2, '哑铃上斜卧推', '胸', 2, 3, 18, 12, '12'
  UNION ALL SELECT @r1, 2, '哑铃上斜卧推', '胸', 2, 4, 18, 12, '12'
  UNION ALL SELECT @r1, 3, '双杠臂屈伸', '胸', 3, 1, 0, 12, '12'
  UNION ALL SELECT @r1, 3, '双杠臂屈伸', '胸', 3, 2, 0, 12, '12'
  UNION ALL SELECT @r1, 3, '双杠臂屈伸', '胸', 3, 3, 0, 12, '12'
  UNION ALL SELECT @r1, 3, '双杠臂屈伸', '胸', 3, 4, 0, 12, '12'
  UNION ALL SELECT @r1, 5, 'Y字侧平举', '肩', 4, 1, 6, 10, '10'
  UNION ALL SELECT @r1, 5, 'Y字侧平举', '肩', 4, 2, 6, 10, '10'
  UNION ALL SELECT @r1, 5, 'Y字侧平举', '肩', 4, 3, 6, 10, '10'
) t
WHERE @r1 IS NOT NULL AND NOT EXISTS (SELECT 1 FROM `training_record_set` s WHERE s.`record_id` = @r1);

-- 12-09 Day2 背+二头
SET @r2 = (SELECT id FROM `training_record` WHERE member_id = 2 AND train_date = '2026-12-09' ORDER BY id DESC LIMIT 1);
INSERT INTO `training_record_set` (`record_id`, `action_id`, `action_name`, `part`, `sort`, `set_no`, `weight`, `reps`, `target_reps`)
SELECT * FROM (
  SELECT @r2 AS rid, 6 AS aid, '单手钢线下拉' AS an, '背' AS pt, 1 AS so, 1 AS sn, 25 AS w, 12 AS r, '12' AS tr
  UNION ALL SELECT @r2, 6, '单手钢线下拉', '背', 1, 2, 25, 12, '12'
  UNION ALL SELECT @r2, 6, '单手钢线下拉', '背', 1, 3, 30, 12, '12'
  UNION ALL SELECT @r2, 6, '单手钢线下拉', '背', 1, 4, 30, 15, '15'
  UNION ALL SELECT @r2, 8, '对握高位下拉', '背', 2, 1, 40, 12, '12'
  UNION ALL SELECT @r2, 8, '对握高位下拉', '背', 2, 2, 40, 12, '12'
  UNION ALL SELECT @r2, 8, '对握高位下拉', '背', 2, 3, 40, 12, '12'
  UNION ALL SELECT @r2, 8, '对握高位下拉', '背', 2, 4, 40, 12, '12'
  UNION ALL SELECT @r2, 10, '钢线弯举', '手臂', 3, 1, 15, 12, '12'
  UNION ALL SELECT @r2, 10, '钢线弯举', '手臂', 3, 2, 15, 12, '12'
  UNION ALL SELECT @r2, 10, '钢线弯举', '手臂', 3, 3, 15, 12, '12'
) t
WHERE @r2 IS NOT NULL AND NOT EXISTS (SELECT 1 FROM `training_record_set` s WHERE s.`record_id` = @r2);

-- 12-11 Day3 腿+肩
SET @r3 = (SELECT id FROM `training_record` WHERE member_id = 2 AND train_date = '2026-12-11' ORDER BY id DESC LIMIT 1);
INSERT INTO `training_record_set` (`record_id`, `action_id`, `action_name`, `part`, `sort`, `set_no`, `weight`, `reps`, `target_reps`)
SELECT * FROM (
  SELECT @r3 AS rid, 13 AS aid, '哑铃高脚杯深蹲' AS an, '腿' AS pt, 1 AS so, 1 AS sn, 20 AS w, 15 AS r, '15' AS tr
  UNION ALL SELECT @r3, 13, '哑铃高脚杯深蹲', '腿', 1, 2, 20, 15, '15'
  UNION ALL SELECT @r3, 13, '哑铃高脚杯深蹲', '腿', 1, 3, 20, 15, '15'
  UNION ALL SELECT @r3, 14, '杠铃罗马尼亚硬拉', '腿', 2, 1, 50, 15, '15'
  UNION ALL SELECT @r3, 14, '杠铃罗马尼亚硬拉', '腿', 2, 2, 55, 15, '15'
  UNION ALL SELECT @r3, 14, '杠铃罗马尼亚硬拉', '腿', 2, 3, 55, 15, '15'
  UNION ALL SELECT @r3, 12, '哑铃单腿分腿蹲', '腿', 3, 1, 14, 10, '10'
  UNION ALL SELECT @r3, 12, '哑铃单腿分腿蹲', '腿', 3, 2, 14, 10, '10'
  UNION ALL SELECT @r3, 12, '哑铃单腿分腿蹲', '腿', 3, 3, 14, 10, '10'
  UNION ALL SELECT @r3, 15, '山羊挺身', '腿', 4, 1, 0, 8, '8'
  UNION ALL SELECT @r3, 15, '山羊挺身', '腿', 4, 2, 0, 8, '8'
  UNION ALL SELECT @r3, 15, '山羊挺身', '腿', 4, 3, 0, 8, '8'
) t
WHERE @r3 IS NOT NULL AND NOT EXISTS (SELECT 1 FROM `training_record_set` s WHERE s.`record_id` = @r3);

-- 12-14 随心练（plan_id 为空）
SET @r4 = (SELECT id FROM `training_record` WHERE member_id = 2 AND train_date = '2026-12-14' ORDER BY id DESC LIMIT 1);
INSERT INTO `training_record_set` (`record_id`, `action_id`, `action_name`, `part`, `sort`, `set_no`, `weight`, `reps`, `target_reps`)
SELECT * FROM (
  SELECT @r4 AS rid, 2 AS aid, '哑铃上斜卧推' AS an, '胸' AS pt, 1 AS so, 1 AS sn, 18 AS w, 12 AS r, NULL AS tr
  UNION ALL SELECT @r4, 2, '哑铃上斜卧推', '胸', 1, 2, 18, 12, NULL
  UNION ALL SELECT @r4, 2, '哑铃上斜卧推', '胸', 1, 3, 18, 12, NULL
  UNION ALL SELECT @r4, 2, '哑铃上斜卧推', '胸', 1, 4, 18, 12, NULL
  UNION ALL SELECT @r4, 1, '杠铃卧推', '胸', 2, 1, 55, 12, NULL
  UNION ALL SELECT @r4, 1, '杠铃卧推', '胸', 2, 2, 60, 10, NULL
  UNION ALL SELECT @r4, 1, '杠铃卧推', '胸', 2, 3, 60, 10, NULL
  UNION ALL SELECT @r4, 5, 'Y字侧平举', '肩', 3, 1, 6, 12, NULL
  UNION ALL SELECT @r4, 5, 'Y字侧平举', '肩', 3, 2, 6, 12, NULL
  UNION ALL SELECT @r4, 5, 'Y字侧平举', '肩', 3, 3, 6, 12, NULL
) t
WHERE @r4 IS NOT NULL AND NOT EXISTS (SELECT 1 FROM `training_record_set` s WHERE s.`record_id` = @r4);

-- 12-16 Day1 胸+肩中束+三头
SET @r5 = (SELECT id FROM `training_record` WHERE member_id = 2 AND train_date = '2026-12-16' ORDER BY id DESC LIMIT 1);
INSERT INTO `training_record_set` (`record_id`, `action_id`, `action_name`, `part`, `sort`, `set_no`, `weight`, `reps`, `target_reps`)
SELECT * FROM (
  SELECT @r5 AS rid, 1 AS aid, '杠铃卧推' AS an, '胸' AS pt, 1 AS so, 1 AS sn, 50 AS w, 15 AS r, '15' AS tr
  UNION ALL SELECT @r5, 1, '杠铃卧推', '胸', 1, 2, 55, 12, '12'
  UNION ALL SELECT @r5, 1, '杠铃卧推', '胸', 1, 3, 60, 10, '10'
  UNION ALL SELECT @r5, 1, '杠铃卧推', '胸', 1, 4, 62.5, 8, '8'
  UNION ALL SELECT @r5, 2, '哑铃上斜卧推', '胸', 2, 1, 18, 12, '12'
  UNION ALL SELECT @r5, 2, '哑铃上斜卧推', '胸', 2, 2, 18, 12, '12'
  UNION ALL SELECT @r5, 2, '哑铃上斜卧推', '胸', 2, 3, 18, 12, '12'
  UNION ALL SELECT @r5, 2, '哑铃上斜卧推', '胸', 2, 4, 18, 12, '12'
  UNION ALL SELECT @r5, 4, '杠铃仰卧臂屈伸', '手臂', 3, 1, 20, 15, '15'
  UNION ALL SELECT @r5, 4, '杠铃仰卧臂屈伸', '手臂', 3, 2, 20, 15, '15'
  UNION ALL SELECT @r5, 4, '杠铃仰卧臂屈伸', '手臂', 3, 3, 20, 15, '15'
  UNION ALL SELECT @r5, 5, 'Y字侧平举', '肩', 4, 1, 6, 10, '10'
  UNION ALL SELECT @r5, 5, 'Y字侧平举', '肩', 4, 2, 6, 10, '10'
  UNION ALL SELECT @r5, 5, 'Y字侧平举', '肩', 4, 3, 8, 10, '10'
) t
WHERE @r5 IS NOT NULL AND NOT EXISTS (SELECT 1 FROM `training_record_set` s WHERE s.`record_id` = @r5);