-- ============================================================
-- v11 演示数据保鲜脚本（可重复执行）
-- 作用：按执行当天 CURDATE() 重新对齐排课、预约、订单、钱包流水、训练记录，
--      让移动端「近期课程 / 我的预约 / 我的订单 / 训练复盘」打开就是最近的数据。
-- 用法：java -cp ".;mysql-connector-j-8.3.0.jar" RunSql <url> root 123456 upgrade_v11_demo_refresh.sql
-- 执行后需要删除 Redis 缓存 key：gym:course:schedules（重启课程服务或手动 DEL 均可）
-- ============================================================
SET @today = CURDATE();

-- 1) 老排课 1-8 挪到最近一周内（历史预约、已完成记录仍对得上日期）
UPDATE course_schedule
SET start_time = TIMESTAMP(
      DATE_SUB(@today, INTERVAL CASE id
        WHEN 1 THEN 10 WHEN 2 THEN 10 WHEN 3 THEN 9 WHEN 4 THEN 9
        WHEN 5 THEN 8  WHEN 6 THEN 8  WHEN 7 THEN 7 WHEN 8 THEN 7 END DAY),
      TIME(start_time))
WHERE id BETWEEN 1 AND 8;

-- 1.5) 补充 4 门课程，避免 7 天排课只循环 6 门课、看起来像重复数据
INSERT INTO course (id, name, difficulty, duration, price, intro, status, create_time) VALUES
 (7,  '核心燃烧',   2, 40, 209.00, '核心稳定与燃脂循环，改善腰腹发力', 1, NOW()),
 (8,  '肩颈舒缓',   1, 30, 139.00, '久坐人群的肩颈放松与拉伸恢复', 1, NOW()),
 (9,  '臀腿塑形',   2, 50, 229.00, '臀腿力量与线条训练，提升下肢稳定性', 1, NOW()),
 (10, '杠铃塑形',   2, 50, 239.00, '基础杠铃动作组合，练全身力量与控制', 1, NOW())
ON DUPLICATE KEY UPDATE
 name = VALUES(name), difficulty = VALUES(difficulty), duration = VALUES(duration),
 price = VALUES(price), intro = VALUES(intro), status = 1;

-- 2) 未来 7 天排课（id 9-22，固定 id 方便重复执行时覆盖更新）
--    10 门课分散到 14 个时段：每门课一周最多出现 2 次，且不连续两天排同一门课
INSERT INTO course_schedule (id, course_id, coach_id, start_time, duration, price, capacity, booked, status, create_time) VALUES
 (9,  1,  1, TIMESTAMP(@today, '19:00:00'),                         45, 199.00, 8,  2, 1, NOW()),
 (10, 2,  2, TIMESTAMP(@today, '20:00:00'),                         60, 259.00, 6,  1, 1, NOW()),
 (11, 5,  1, TIMESTAMP(DATE_ADD(@today, INTERVAL 1 DAY), '19:00:00'), 50, 219.00, 8,  3, 1, NOW()),
 (12, 6,  2, TIMESTAMP(DATE_ADD(@today, INTERVAL 1 DAY), '20:00:00'), 45, 239.00, 10, 2, 1, NOW()),
 (13, 3,  1, TIMESTAMP(DATE_ADD(@today, INTERVAL 2 DAY), '19:00:00'), 45, 199.00, 8,  1, 1, NOW()),
 (14, 9,  2, TIMESTAMP(DATE_ADD(@today, INTERVAL 2 DAY), '20:00:00'), 50, 229.00, 8,  4, 1, NOW()),
 (15, 10, 2, TIMESTAMP(DATE_ADD(@today, INTERVAL 3 DAY), '19:00:00'), 50, 239.00, 8,  4, 1, NOW()),
 (16, 7,  1, TIMESTAMP(DATE_ADD(@today, INTERVAL 3 DAY), '20:00:00'), 40, 209.00, 10, 2, 1, NOW()),
 (17, 8,  1, TIMESTAMP(DATE_ADD(@today, INTERVAL 4 DAY), '19:00:00'), 30, 139.00, 10, 5, 1, NOW()),
 (18, 6,  2, TIMESTAMP(DATE_ADD(@today, INTERVAL 4 DAY), '20:00:00'), 45, 239.00, 10, 3, 1, NOW()),
 (19, 4,  1, TIMESTAMP(DATE_ADD(@today, INTERVAL 5 DAY), '19:00:00'), 30, 159.00, 6,  2, 1, NOW()),
 (20, 2,  2, TIMESTAMP(DATE_ADD(@today, INTERVAL 5 DAY), '20:00:00'), 60, 259.00, 6,  3, 1, NOW()),
 (21, 1,  1, TIMESTAMP(DATE_ADD(@today, INTERVAL 6 DAY), '19:00:00'), 45, 199.00, 8,  1, 1, NOW()),
 (22, 9,  2, TIMESTAMP(DATE_ADD(@today, INTERVAL 6 DAY), '20:00:00'), 50, 229.00, 8,  2, 1, NOW())
ON DUPLICATE KEY UPDATE
 course_id = VALUES(course_id), coach_id = VALUES(coach_id), start_time = VALUES(start_time),
 duration = VALUES(duration), price = VALUES(price), capacity = VALUES(capacity),
 booked = VALUES(booked), status = 1;

-- 3) 会员李娜保留一条「待上课」预约：今天 20:00 增肌力量（对应排课 10，用次卡）
INSERT INTO booking (id, member_id, schedule_id, card_id, pay_amount, status, create_time)
VALUES (2001, 2, 10, 12, 0.00, 0, NOW())
ON DUPLICATE KEY UPDATE schedule_id = 10, card_id = 12, pay_amount = 0.00, status = 0, create_time = NOW();

-- 4) 历史订单 18-29：最近两单放今天，其余按两天一档往前排；订单号同步成新的日期时间
UPDATE orders
SET create_time = TIMESTAMP(DATE_SUB(@today, INTERVAL FLOOR((29 - id) / 2) DAY), TIME(create_time)),
    pay_time = IF(pay_time IS NULL, NULL,
                  TIMESTAMP(DATE_SUB(@today, INTERVAL FLOOR((29 - id) / 2) DAY), TIME(pay_time)))
WHERE id BETWEEN 18 AND 29;

UPDATE orders
SET order_no = CONCAT('GO', DATE_FORMAT(create_time, '%Y%m%d%H%i%s'), RIGHT(order_no, 4))
WHERE id BETWEEN 18 AND 29;

-- 5) 钱包流水跟着订单日期走
UPDATE wallet_log
SET create_time = TIMESTAMP(
      DATE_SUB(@today, INTERVAL CASE
        WHEN id IN (8, 9) THEN 0
        WHEN id BETWEEN 1 AND 6 THEN 1
        WHEN id = 7 THEN 2
        ELSE 0 END DAY),
      TIME(create_time))
WHERE id BETWEEN 1 AND 9;

-- 6) 训练记录：最新一条对齐到昨天，历史记录保持原来的间隔
UPDATE training_record
SET train_date = DATE_SUB(@today, INTERVAL CASE id
      WHEN 1 THEN 11 WHEN 2 THEN 9 WHEN 3 THEN 7 WHEN 4 THEN 4
      WHEN 5 THEN 2
      WHEN 8 THEN 1 WHEN 10 THEN 1 WHEN 11 THEN 1 WHEN 13 THEN 1 WHEN 14 THEN 1
      ELSE 1 END DAY)
WHERE id IN (1, 2, 3, 4, 5, 8, 10, 11, 13, 14);

-- 7) 训练计划名称产品化（去掉教练昵称，更适合展示）
UPDATE training_plan SET title = '三分化增肌 · 基础期', coach = '谭教练' WHERE id = 1;
UPDATE training_plan SET title = '四分化塑形 · 进阶', coach = '谭教练' WHERE id = 2;
UPDATE training_plan SET title = '推拉蹲循环 · 力量强化', coach = '谭教练' WHERE id = 3;
UPDATE training_plan SET title = '四分化体态雕刻', coach = '赵教练' WHERE id = 4;
UPDATE training_plan SET title = '私教定制 · 综合提升', coach = '谭教练' WHERE id = 5;