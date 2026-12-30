-- ============================================================
-- v5：会员钱包流水
-- 为什么要这张表：余额只有一个数字，扣了 / 充了多少、为什么扣，
-- 事后没人说得清。每动一次余额就写一条流水，后台和会员端都能查。
-- ============================================================

CREATE TABLE IF NOT EXISTS `wallet_log` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `member_id`     BIGINT       NOT NULL COMMENT '会员ID',
  `biz_type`      INT          NOT NULL COMMENT '1充值 2买卡 3商城消费 4约课消费 5商品退款 6约课退款',
  `amount`        DECIMAL(10,2) NOT NULL COMMENT '变动金额：正数入账，负数出账',
  `balance_after` DECIMAL(10,2) NOT NULL COMMENT '变动后余额',
  `ref_id`        BIGINT       NULL COMMENT '关联业务ID：卡项ID/订单ID/排课ID/预约ID',
  `remark`        VARCHAR(100) NULL COMMENT '备注',
  `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
  PRIMARY KEY (`id`),
  KEY `idx_member_time` (`member_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员钱包流水';

-- 历史余额变动没有流水可补，这里只从 0 开始记新账。
