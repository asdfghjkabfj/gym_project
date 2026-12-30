ALTER TABLE member ADD COLUMN balance DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '会员钱包余额：办卡/约课/买商品都从这里扣' AFTER role;
ALTER TABLE booking ADD COLUMN pay_amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '钱包支付的单节金额，0 表示扣的是次卡' AFTER card_id;
UPDATE member m JOIN (SELECT member_id, SUM(balance) AS s FROM member_card GROUP BY member_id) c ON m.id = c.member_id SET m.balance = c.s;
UPDATE member_card SET balance = 0;
