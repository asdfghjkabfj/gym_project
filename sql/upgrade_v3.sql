ALTER TABLE setmeal ADD COLUMN type TINYINT NOT NULL DEFAULT 1 COMMENT '1次数卡 2时长卡(不限次)' AFTER price;
INSERT INTO setmeal (name, price, type, total_times, valid_days, description, status, deleted, create_time) SELECT '月卡', 199.00, 2, 0, 30, '30 天内不限次约课，适合刚开始规律训练', 1, 0, NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM setmeal WHERE name = '月卡');
INSERT INTO setmeal (name, price, type, total_times, valid_days, description, status, deleted, create_time) SELECT '季卡', 499.00, 2, 0, 90, '90 天内不限次约课，平均每月比月卡便宜', 1, 0, NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM setmeal WHERE name = '季卡');
INSERT INTO setmeal (name, price, type, total_times, valid_days, description, status, deleted, create_time) SELECT '年卡', 1499.00, 2, 0, 365, '365 天内不限次约课，长期训练最划算', 1, 0, NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM setmeal WHERE name = '年卡');
INSERT INTO setmeal (name, price, type, total_times, valid_days, description, status, deleted, create_time) SELECT '20 次卡', 699.00, 1, 20, 180, '20 次私教课，180 天内用完', 1, 0, NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM setmeal WHERE name = '20 次卡');
UPDATE setmeal SET status = 0 WHERE name = '月度畅练卡';
