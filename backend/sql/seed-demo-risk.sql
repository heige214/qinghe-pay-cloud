-- ============================================================
-- 风控预警（10）演示数据 —— 租户 T001
-- 幂等：INSERT IGNORE，重复执行不产生重复数据
-- 执行方式（务必指定 utf8mb4，避免 Windows 默认 GBK 客户端中文乱码）：
--   mysql --default-character-set=utf8mb4 -uroot -p111111 qinghe_pay_cloud < backend/sql/seed-demo-risk.sql
-- 内容：4 条规则（3 启用 / 1 停用）、5 条预警（3 PENDING / 1 HANDLED / 1 IGNORED）、4 条黑白名单
-- ============================================================
SET NAMES utf8mb4;

-- 4 条风控规则（RR_DEMO_001..004）
INSERT IGNORE INTO risk_rules (id, tenant_id, name, scenario, condition_threshold, alert_level, status, created_at) VALUES
('RR_DEMO_001', 'T001', '大额交易预警', '大额支付', '单笔交易金额 >= 5000 元（500000 分）', 'ERROR', 1, '2026-12-18 09:00:00'),
('RR_DEMO_002', 'T001', '高频交易预警', '高频支付', '同一会员 10 分钟内交易 >= 5 笔', 'WARN', 1, '2026-12-18 09:10:00'),
('RR_DEMO_003', 'T001', '异常登录预警', '登录安全', '异地登录且 1 小时内登录失败 >= 3 次', 'CRITICAL', 1, '2026-12-18 09:20:00'),
('RR_DEMO_004', 'T001', '退款异常预警', '退款异常', '单日退款笔数 >= 10 或退款率 > 30%', 'WARN', 0, '2026-12-18 09:30:00');

-- 5 条预警（3 PENDING / 1 HANDLED / 1 IGNORED）
INSERT IGNORE INTO risk_alerts (id, tenant_id, rule_id, level, target_type, target_id, order_id, handle_status, handled_by, handled_at, detail, created_at) VALUES
('RA_DEMO_001', 'T001', 'RR_DEMO_001', 'ERROR', 'MEMBER', 'm2', 'o4', 'PENDING', NULL, NULL, '订单 QH202612170004 单笔金额 6800 元，超过大额阈值 5000 元', '2026-12-23 09:12:00'),
('RA_DEMO_002', 'T001', 'RR_DEMO_002', 'WARN', 'PHONE', '13900001002', NULL, 'PENDING', NULL, NULL, '手机号 13900001002 在 10 分钟内产生 6 笔支付，超过频次阈值 5 笔', '2026-12-23 10:05:30'),
('RA_DEMO_003', 'T001', 'RR_DEMO_003', 'CRITICAL', 'DEVICE', 'd2', NULL, 'PENDING', NULL, NULL, '设备 POS-GM-002 异地登录且 1 小时内登录失败 4 次', '2026-12-23 11:20:00'),
('RA_DEMO_004', 'T001', 'RR_DEMO_004', 'WARN', 'MEMBER', 'm3', NULL, 'HANDLED', 'U010', '2026-12-22 16:40:00', '会员 m3 当日退款 12 笔；处理结果：HANDLED；处理备注：已联系门店核实，属正常团购退单', '2026-12-22 16:10:00'),
('RA_DEMO_005', 'T001', 'RR_DEMO_001', 'ERROR', 'MEMBER', 'm4', NULL, 'IGNORED', 'U010', '2026-12-21 15:05:00', '会员 m4 单笔金额 5200 元；处理结果：IGNORED；处理备注：客户已实名认证，确认正常消费', '2026-12-21 14:30:00');

-- 4 条黑白名单（2 BLACK / 2 WHITE）
INSERT IGNORE INTO risk_lists (id, tenant_id, list_type, object_type, object_value, reason, expire_at, created_by, created_at) VALUES
('RL_DEMO_001', 'T001', 'BLACK', 'MEMBER', 'm5', '多次拒付与恶意投诉', NULL, 'U001', '2026-12-20 10:00:00'),
('RL_DEMO_002', 'T001', 'BLACK', 'PHONE', '13800009999', '疑似黑产手机号，多次异常注册', '2027-06-30 23:59:59', 'U010', '2026-12-21 11:00:00'),
('RL_DEMO_003', 'T001', 'WHITE', 'MEMBER', 'm1', '优质老客，白名单免打扰', NULL, 'U010', '2026-12-19 09:30:00'),
('RL_DEMO_004', 'T001', 'WHITE', 'DEVICE', 'd1', '门店主收银设备，免拦截', NULL, 'U001', '2026-12-20 14:00:00');
