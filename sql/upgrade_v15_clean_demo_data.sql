-- v15：清理演示库里的测试会员与失效商品的历史订单，避免演示时出现突兀的测试痕迹
-- 1) 测试会员 id=12（昵称“山东”，手机号 13900000009）及其取消预约、退款订单
DELETE FROM booking WHERE id = 1028 AND member_id = 12;
DELETE FROM order_item WHERE order_id = 22;
DELETE FROM orders WHERE id = 22 AND member_id = 12;
DELETE FROM member WHERE id = 12 AND phone = '13900000009';

-- 2) 已取消的 BCAA 历史订单（商品表已无该商品，且该订单不涉及钱包流水）
DELETE FROM order_item WHERE order_id = 19;
DELETE FROM orders WHERE id = 19 AND order_no = 'GO202612161820205674';