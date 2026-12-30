-- v14：清理演示数据里的内部开发备注，避免在移动端钱包明细中直接展示给用户
UPDATE wallet_log SET remark = '历史订单消费' WHERE remark = '历史订单补记（改造前用卡余额支付，未写流水）';