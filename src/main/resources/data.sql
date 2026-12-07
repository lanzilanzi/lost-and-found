-- 演示数据（幂等：重复启动不会重复插入）
-- 管理员：admin / admin123    普通用户：demo / demo123
INSERT INTO users (username, password_hash, real_name, phone, avatar, credit_score, role, status)
SELECT 'admin', '$2a$10$6gp0jdxIwGYoF4w3Bd2mbOddTGY8Ap7fCiMm5VrTDnMEP1fR93tcq', '平台管理员', '13800000000', NULL, 100, 'admin', 'active'
WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'admin');

INSERT INTO users (username, password_hash, real_name, phone, avatar, credit_score, role, status)
SELECT 'demo', '$2a$10$A1PUsr5VZ6yBI708KdyL9.AqDq08tj5.sJc0vS./C8aQpUKHrLxR6', '演示用户', '13900000000', NULL, 100, 'user', 'active'
WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'demo');

INSERT INTO items (user_id, type, title, category, description, location_name, lat, lng, image_path, status)
SELECT u.id, 'found', '在图书馆捡到一张校园卡', 'id_card', '蓝色卡套，姓名已遮挡，请描述卡号后四位认领。', '图书馆一楼大厅', 31.2304, 121.4737, NULL, 'active'
FROM users u
WHERE u.username = 'demo'
  AND NOT EXISTS (SELECT 1 FROM items WHERE title = '在图书馆捡到一张校园卡');

INSERT INTO items (user_id, type, title, category, description, location_name, lat, lng, image_path, status)
SELECT u.id, 'lost', '丢失黑色长柄雨伞', 'daily', '黑色长柄雨伞，伞柄有白色标记，可能落在教学楼。', '第三教学楼', 31.2320, 121.4750, NULL, 'active'
FROM users u
WHERE u.username = 'demo'
  AND NOT EXISTS (SELECT 1 FROM items WHERE title = '丢失黑色长柄雨伞');

INSERT INTO items (user_id, type, title, category, description, location_name, lat, lng, image_path, status)
SELECT u.id, 'lost', '丢失蓝色蓝牙耳机', 'electronics', '蓝色充电盒，右耳耳机，盒盖有轻微划痕。', '食堂二楼', 31.2280, 121.4700, NULL, 'active'
FROM users u
WHERE u.username = 'admin'
  AND NOT EXISTS (SELECT 1 FROM items WHERE title = '丢失蓝色蓝牙耳机');

INSERT INTO items (user_id, type, title, category, description, location_name, lat, lng, image_path, status)
SELECT u.id, 'found', '捡到一串钥匙', 'other', '共三把钥匙，带一个小熊挂件，在操场看台附近捡到。', '东区操场', 31.2350, 121.4780, NULL, 'active'
FROM users u
WHERE u.username = 'admin'
  AND NOT EXISTS (SELECT 1 FROM items WHERE title = '捡到一串钥匙');
