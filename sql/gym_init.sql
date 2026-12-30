-- ============================================================
-- 健身房线上门店 gym 库初始化脚本（UTF-8）
-- 用法：用 Navicat / DataGrip 直接运行本文件，或执行 RunSqlFile.java
-- 注意：会先 DROP 再建，只在开发阶段用
-- ============================================================

DROP DATABASE IF EXISTS `gym`;
CREATE DATABASE `gym` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE `gym`;

-- ----------------------------
-- 会员
-- ----------------------------
CREATE TABLE `member` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  `phone` VARCHAR(20) NOT NULL COMMENT '手机号（登录账号）',
  `password` VARCHAR(64) NOT NULL COMMENT 'BCrypt 哈希（$2a$ 开头，60 字符），不存明文',
  `nickname` VARCHAR(50) DEFAULT NULL COMMENT '昵称',
  `avatar` VARCHAR(255) DEFAULT NULL COMMENT '头像',
  `gender` TINYINT DEFAULT 0 COMMENT '0未知 1男 2女',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '0禁用 1正常',
  `role` VARCHAR(20) NOT NULL DEFAULT 'MEMBER' COMMENT '角色：ADMIN店长 MEMBER会员',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_phone` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员';

-- ----------------------------
-- 会员卡
-- ----------------------------
CREATE TABLE `member_card` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  `member_id` BIGINT NOT NULL COMMENT '会员id',
  `card_name` VARCHAR(50) NOT NULL COMMENT '卡名，如10次私教卡',
  `total_count` INT NOT NULL DEFAULT 0 COMMENT '总次数',
  `remain_count` INT NOT NULL DEFAULT 0 COMMENT '剩余次数（跨服务扣减的对象）',
  `balance` DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '余额',
  `expire_date` DATE DEFAULT NULL COMMENT '到期日',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '0失效 1有效',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_member` (`member_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员卡';

-- ----------------------------
-- 教练
-- ----------------------------
CREATE TABLE `coach` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(50) NOT NULL COMMENT '教练名',
  `phone` VARCHAR(20) DEFAULT NULL,
  `specialty` VARCHAR(100) DEFAULT NULL COMMENT '专长，如减脂/增肌/康复',
  `intro` VARCHAR(500) DEFAULT NULL COMMENT '简介',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '0离职 1在职',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教练';

-- ----------------------------
-- 课程模板
-- ----------------------------
CREATE TABLE `course` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '课程模板id',
  `name` VARCHAR(50) NOT NULL COMMENT '课程名，如减脂塑形',
  `difficulty` TINYINT DEFAULT 1 COMMENT '难度 1初级 2中级 3高级',
  `duration` INT NOT NULL DEFAULT 45 COMMENT '时长（分钟）',
  `price` DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '单节价格',
  `intro` VARCHAR(500) DEFAULT NULL,
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '0停用 1启用',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程模板';

-- ----------------------------
-- 排课（可预约的具体一节，capacity/booked 是名额关键字段）
-- ----------------------------
CREATE TABLE `course_schedule` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '排课id',
  `course_id` BIGINT NOT NULL,
  `coach_id` BIGINT NOT NULL,
  `start_time` DATETIME NOT NULL COMMENT '开课时间',
  `duration` INT NOT NULL DEFAULT 45,
  `price` DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  `capacity` INT NOT NULL DEFAULT 8 COMMENT '总名额',
  `booked` INT NOT NULL DEFAULT 0 COMMENT '已约人数（跨服务扣减的对象）',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '0未开放 1可预约 2已结束',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_course` (`course_id`),
  KEY `idx_start` (`start_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='排课';

-- ----------------------------
-- 预约记录
-- ----------------------------
CREATE TABLE `booking` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `member_id` BIGINT NOT NULL,
  `schedule_id` BIGINT NOT NULL,
  `card_id` BIGINT DEFAULT NULL COMMENT '扣的哪张卡',
  `status` TINYINT NOT NULL DEFAULT 0 COMMENT '0待上课 1已完成 2已取消',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_member_schedule` (`member_id`,`schedule_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='预约记录（唯一键防重复约）';

-- ----------------------------
-- 商品
-- ----------------------------
CREATE TABLE `product` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(100) NOT NULL COMMENT '商品名',
  `category` TINYINT NOT NULL DEFAULT 1 COMMENT '1健身餐 2补剂 3周边',
  `price` DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  `stock` INT NOT NULL DEFAULT 0 COMMENT '库存（跨服务扣减的对象）',
  `description` VARCHAR(500) DEFAULT NULL,
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '0下架 1在售',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品';

-- ----------------------------
-- 订单主表 / 明细
-- ----------------------------
CREATE TABLE `orders` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `order_no` VARCHAR(32) NOT NULL COMMENT '订单号',
  `member_id` BIGINT NOT NULL,
  `card_id` BIGINT DEFAULT NULL COMMENT '支付用的会员卡',
  `total_amount` DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  `status` TINYINT NOT NULL DEFAULT 0 COMMENT '0待支付 1已支付 2已取消 3已退款',
  `remark` VARCHAR(255) DEFAULT NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `pay_time` DATETIME DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  KEY `idx_member` (`member_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单主表';

CREATE TABLE `order_item` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `order_id` BIGINT NOT NULL,
  `product_id` BIGINT NOT NULL,
  `product_name` VARCHAR(100) NOT NULL COMMENT '下单时的快照',
  `price` DECIMAL(10,2) NOT NULL,
  `num` INT NOT NULL DEFAULT 1,
  `amount` DECIMAL(10,2) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单明细';

-- ============================================================
-- 测试数据
-- ============================================================
-- 密码统一是 BCrypt 哈希（明文都是 123456）。BCrypt 每次加密盐不同，
-- 所以五个账号的哈希看起来完全不一样，这是正常的；库里不能存明文。
INSERT INTO `member` (`id`,`phone`,`password`,`nickname`,`gender`,`status`,`role`) VALUES
(1,'13800000001','$2a$10$.lOhwIsK4UXiJUiMalamnOeRuulQp/qa2arzm9mH6GWKzMZHNgQQG','张伟',1,1,'ADMIN'),
(2,'13800000002','$2a$10$n3Qg3ctMt.NF9j53L6JPJOQU45p7LK7/AeVVhnCerp2aGTgo6OO.e','李娜',2,1,'MEMBER'),
(3,'13800000003','$2a$10$CEPNL4PUYdtUbQr/K1fwBOqNpqC.Yj4j1xmbF/AB84ld17k0YEdlu','王强',1,1,'MEMBER'),
(4,'13800000004','$2a$10$IWpFi1R/XpK/WDLQdh4S9O13Ny8fkCx29c0wX1VtyXqMEXRc6tUN6','刘敏',2,1,'MEMBER'),
(5,'13800000005','$2a$10$nt26GMoCvGo1qXRs8TTMnOn1QCU5gawWtVfu3b8O3QtkmKXMzSPf2','陈晨',1,1,'MEMBER');

INSERT INTO `member_card` (`member_id`,`card_name`,`total_count`,`remain_count`,`balance`,`expire_date`) VALUES
(1,'10次私教卡',10,10,0.00,'2027-12-31'),
(2,'20次私教卡',20,20,500.00,'2027-12-31'),
(3,'10次私教卡',10,3,0.00,'2027-06-30'),
(4,'月卡',30,30,200.00,'2027-01-31'),
(5,'10次私教卡',10,10,0.00,'2027-12-31');

INSERT INTO `coach` (`id`,`name`,`phone`,`specialty`,`intro`,`status`) VALUES
(1,'张教练','13900000001','减脂塑形','国家健身教练认证，5年私教经验',1),
(2,'李教练','13900000002','增肌力量','省级健美比赛前三名',1);

INSERT INTO `course` (`id`,`name`,`difficulty`,`duration`,`price`,`intro`,`status`) VALUES
(1,'减脂塑形',1,45,199.00,'高强度间歇+核心训练',1),
(2,'增肌力量',2,60,259.00,'大重量复合动作指导',1),
(3,'体态矫正',1,45,199.00,'改善骨盆前倾、圆肩驼背',1),
(4,'康复训练',1,30,159.00,'针对旧伤的功能性恢复',1),
(5,'普拉提',2,50,219.00,'核心稳定与柔韧',1),
(6,'搏击燃脂',3,45,239.00,'拳击基础+体能',1);

INSERT INTO `course_schedule` (`id`,`course_id`,`coach_id`,`start_time`,`duration`,`price`,`capacity`,`booked`,`status`) VALUES
(1,1,1,'2026-12-12 19:00:00',45,199.00,8,0,1),
(2,2,2,'2026-12-12 20:00:00',60,259.00,6,0,1),
(3,3,1,'2026-12-13 10:00:00',45,199.00,8,0,1),
(4,4,2,'2026-12-13 15:00:00',30,159.00,4,0,1),
(5,5,1,'2026-12-14 19:00:00',50,219.00,8,0,1),
(6,6,2,'2026-12-14 20:00:00',45,239.00,10,0,1),
(7,1,1,'2026-12-15 19:00:00',45,199.00,8,0,1),
(8,2,2,'2026-12-15 20:00:00',60,259.00,6,0,1);

INSERT INTO `product` (`id`,`name`,`category`,`price`,`stock`,`description`,`status`) VALUES
(1,'鸡胸肉沙拉',1,29.90,20,'高蛋白低脂，约35g蛋白',1),
(2,'牛肉糙米饭',1,39.90,15,'慢碳+优质蛋白',1),
(3,'三文鱼藜麦碗',1,49.90,10,'Omega-3丰富',1),
(4,'乳清蛋白粉(1kg)',2,299.00,12,'每份24g蛋白',1),
(5,'肌酸(300g)',2,129.00,8,'提升力量表现',1),
(6,'BCAA支链氨基酸',2,159.00,6,'训练中补充',1),
(7,'健身摇摇杯',3,39.00,30,'600ml 带刻度',1),
(8,'助力带',3,59.00,25,'硬拉引体辅助',1);
