-- ============================================================
-- 开放平台（11）演示数据 —— 租户 T001
-- 幂等：INSERT IGNORE，重复执行不产生重复数据
-- 执行方式（务必指定 utf8mb4，避免 Windows 默认 GBK 客户端中文乱码）：
--   mysql --default-character-set=utf8mb4 -uroot -p111111 qinghe_pay_cloud < backend/sql/seed-demo-open.sql
-- 内容：2 个应用、2 条 api_keys（可识别 key_prefix + 占位 hash，明文不可恢复）、
--       2 条 webhook_endpoints（占位 signing_secret）、6 条 api_call_logs
-- ============================================================
SET NAMES utf8mb4;

-- 2 个应用（app_secret_hash 为占位 SHA-256，占位明文不可恢复；APP_DEMO_002 停用演示）
INSERT IGNORE INTO open_apps (id, tenant_id, name, app_key, app_secret_hash, status, last_used_at, created_at) VALUES
('APP_DEMO_001', 'T001', '门店点餐小程序', 'AK_DEMO_7F3A9C21',
 '36c58d8189beb840916449a9ae17847637c92c8a763c64ac31bbfee5b35199f7', 1, '2026-12-23 15:30:00', '2026-12-10 10:00:00'),
('APP_DEMO_002', 'T001', '连锁会员数据同步', 'AK_DEMO_2B8E4D60',
 'f2ce23d875f0d11098fda21998b6e221811891fee48b00b0d566655222c42d86', 0, NULL, '2026-11-28 14:20:00');

-- 2 条 API 密钥（key_prefix 可识别，key_hash 为占位 SHA-256，明文不可恢复）
INSERT IGNORE INTO api_keys (id, tenant_id, app_id, name, key_prefix, key_hash, status, last_used_at, created_at) VALUES
('KEY_DEMO_001', 'T001', 'APP_DEMO_001', '小程序收银密钥', 'sk_7F3A9C21',
 '7a2004587b19869c44aa9540dd2b8b8521e63c98e3348c8de7baa531a58f14a5', 1, '2026-12-23 15:30:00', '2026-12-10 10:05:00'),
('KEY_DEMO_002', 'T001', 'APP_DEMO_002', '数据同步密钥', 'sk_2B8E4D60',
 '9c6a75532972f1a47e41e8af43764eca537a232ede4dbac413c3f48191220055', 1, NULL, '2026-11-28 14:25:00');

-- 2 条 Webhook 端点（signing_secret 为占位，仅演示）
INSERT IGNORE INTO webhook_endpoints (id, tenant_id, app_id, url, signing_secret, subscribed_events, status, created_at) VALUES
('WH_DEMO_001', 'T001', 'APP_DEMO_001', 'https://open.example.com/webhooks/qinghe',
 'whsec_demo_placeholder_001_not_a_real_secret', 'ORDER_PAID,SETTLEMENT_DONE', 1, '2026-12-10 10:10:00'),
('WH_DEMO_002', 'T001', 'APP_DEMO_002', 'https://partner.example.com/hooks/pay',
 'whsec_demo_placeholder_002_not_a_real_secret', 'REFUND_SUCCESS', 0, '2026-11-28 14:30:00');

-- 6 条 API 调用日志
INSERT IGNORE INTO api_call_logs (id, tenant_id, api_key_id, endpoint, status_code, cost_ms, created_at) VALUES
('CALL_DEMO_001', 'T001', 'KEY_DEMO_001', '/api/v1/open/orders', 200, 32, '2026-12-23 15:28:12'),
('CALL_DEMO_002', 'T001', 'KEY_DEMO_001', '/api/v1/open/members', 200, 45, '2026-12-23 15:20:05'),
('CALL_DEMO_003', 'T001', 'KEY_DEMO_001', '/api/v1/open/orders', 400, 18, '2026-12-23 14:55:40'),
('CALL_DEMO_004', 'T001', 'KEY_DEMO_002', '/api/v1/open/members', 200, 61, '2026-12-22 18:10:22'),
('CALL_DEMO_005', 'T001', 'KEY_DEMO_002', '/api/v1/open/refunds', 500, 122, '2026-12-22 17:42:09'),
('CALL_DEMO_006', 'T001', 'KEY_DEMO_001', '/api/v1/open/webhooks/test', 429, 9, '2026-12-22 16:05:33');
