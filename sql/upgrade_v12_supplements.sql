-- ============================================================
-- v12：商城补充常见补剂（id 101-106，固定 id 方便重复执行）
-- 分类 category=2（补剂），全部上架 status=1
-- 执行后清 Redis 商品缓存：gym:shop:products:*
-- ============================================================
INSERT INTO product (id, name, category, price, stock, description, status) VALUES
 (101, '增肌粉(3kg)',        2, 169.00, 10, '高碳水+乳清蛋白，适合增重困难期补充', 1),
 (102, '酪蛋白(1kg)',        2, 189.00,  8, '缓释蛋白，睡前或长时间无餐时补充',     1),
 (103, '氮泵(300g)',         2, 149.00, 12, '训练前提升专注与泵感，含咖啡因，睡眠敏感者慎用', 1),
 (104, '鱼油软胶囊(100粒)', 2,  89.00, 20, 'EPA/DHA 日常补充，随餐服用',          1),
 (105, '复合维生素(60片)',   2,  69.00, 25, '多种维生素与矿物质，随餐服用',        1),
 (106, '电解质冲剂(30条)',   2,  49.00, 30, '训练出汗后补充钠钾，青柠味',          1)
ON DUPLICATE KEY UPDATE
 name = VALUES(name),
 category = VALUES(category),
 price = VALUES(price),
 stock = VALUES(stock),
 description = VALUES(description),
 status = 1,
 deleted = 0;