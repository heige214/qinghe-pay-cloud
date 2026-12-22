-- ============================================================
-- 渠道中心（03）可选演示数据 —— 不被任何脚本自动执行
-- 用途：渠道相关三表默认空，执行本文件后可在页面看到演示效果
-- 执行方式（可选，务必指定 utf8mb4，否则 Windows 默认 GBK 客户端会导致中文乱码）：
--   mysql --default-character-set=utf8mb4 -uroot -proot qinghe_pay_cloud < backend/sql/seed-demo-channel.sql
-- 说明：INSERT IGNORE 幂等，重复执行不会产生重复数据；租户 T001。
-- ============================================================

-- 2 个渠道（fee_rate 为万分比整数：38 = 0.38%，60 = 0.60%）
INSERT IGNORE INTO channels (id, tenant_id, code, name, merchant_no, fee_rate, supported_methods, status, is_default, created_at) VALUES
('CH_WECHAT', 'T001', 'WECHAT_PAY', '微信支付', 'WX2026000100012345', 38, 'JSAPI,SCAN', 'ENABLED', 1, NOW()),
('CH_ALIPAY', 'T001', 'ALIPAY', '支付宝', 'ALI2026000100987654', 60, 'JSAPI,SCAN,F2F', 'ENABLED', 0, NOW());

-- 2 条路由规则
INSERT IGNORE INTO channel_route_rules (id, tenant_id, name, trigger_condition, channel_id, priority, status, created_at) VALUES
('RR_DEFAULT', 'T001', '默认主路由', 'amount < 500000', 'CH_WECHAT', 10, 1, NOW()),
('RR_LARGE', 'T001', '大额对公', 'amount >= 5000000 AND b2b = true', 'CH_ALIPAY', 20, 1, NOW());

-- 2 条渠道日志
INSERT IGNORE INTO channel_logs (id, tenant_id, channel_id, level, content, created_at) VALUES
('CL_001', 'T001', 'CH_WECHAT', 'INFO', '路由切换：默认主路由命中微信支付', NOW()),
('CL_002', 'T001', 'CH_ALIPAY', 'WARN', '响应超时：支付宝通道平均响应 1.8s，已标记延迟告警', NOW());
