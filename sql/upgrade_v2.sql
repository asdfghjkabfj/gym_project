-- ============================================================
-- v2 升级：分类管理 + 商品逻辑删除 + 课包（套餐）
-- 执行方式：对 gym 库执行本文件（可重复执行，都是 IF NOT EXISTS / 幂等写法）
-- ============================================================

-- ----------------------------
-- 1. 分类表（对应老师清单的「分类管理」）
--    type: 1 商品分类  2 课程分类（留位，当前只用到 1）
-- ----------------------------
CREATE TABLE IF NOT EXISTS `category` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(50) NOT NULL COMMENT '分类名',
  `type` TINYINT NOT NULL DEFAULT 1 COMMENT '1商品分类 2课程分类',
  `sort` INT NOT NULL DEFAULT 0 COMMENT '排序，小的在前',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '0停用 1启用',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name_type` (`name`, `type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分类';

-- 商品原来的 category 是写死的 1/2/3，这里把三行补进分类表，id 保持一致，老数据不用改
INSERT INTO `category` (`id`,`name`,`type`,`sort`,`status`) VALUES
(1,'健身餐',1,1,1),
(2,'补剂',1,2,1),
(3,'装备',1,3,1)
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `sort` = VALUES(`sort`);

-- ----------------------------
-- 2. 商品加逻辑删除标记（对应「菜品管理-删除」）
-- ----------------------------
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
                   WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'deleted');
SET @ddl = IF(@col_exists = 0,
  'ALTER TABLE `product` ADD COLUMN `deleted` TINYINT NOT NULL DEFAULT 0 COMMENT ''0正常 1已删除''',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ----------------------------
-- 3. 课包（套餐）
--    结构照 setmeal + setmeal_dish：一个课包含若干课程与次数
-- ----------------------------
CREATE TABLE IF NOT EXISTS `setmeal` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(100) NOT NULL COMMENT '课包名',
  `price` DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  `total_times` INT NOT NULL DEFAULT 0 COMMENT '总次数（买完生成等次数的会员卡）',
  `valid_days` INT NOT NULL DEFAULT 90 COMMENT '有效天数',
  `description` VARCHAR(500) DEFAULT NULL,
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '0停售 1起售',
  `deleted` TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 1已删除',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课包';

CREATE TABLE IF NOT EXISTS `setmeal_item` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `setmeal_id` BIGINT NOT NULL,
  `course_id` BIGINT NOT NULL,
  `course_name` VARCHAR(100) NOT NULL COMMENT '快照，课程改名不影响已售课包',
  `times` INT NOT NULL DEFAULT 1 COMMENT '该课程包含几次',
  `sort` INT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_setmeal` (`setmeal_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课包明细';

-- 演示数据：两个课包，明细里挂的是 course 表的课程
INSERT INTO `setmeal` (`id`,`name`,`price`,`total_times`,`valid_days`,`description`,`status`) VALUES
(1,'10 次私教卡（减脂+增肌）',1500.00,10,90,'减脂塑形 5 次 + 增肌力量 5 次，90 天内有效',1),
(2,'月度畅练卡',399.00,30,30,'30 天内任意课程约 30 次，适合高频训练',1)
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `price` = VALUES(`price`),
                        `total_times` = VALUES(`total_times`), `valid_days` = VALUES(`valid_days`);

DELETE FROM `setmeal_item` WHERE `setmeal_id` IN (1,2);

INSERT INTO `setmeal_item` (`setmeal_id`,`course_id`,`course_name`,`times`,`sort`) VALUES
(1,1,'减脂塑形',5,1),
(1,2,'增肌力量',5,2),
(2,1,'减脂塑形',10,1),
(2,2,'增肌力量',10,2),
(2,3,'体态矫正',10,3);
