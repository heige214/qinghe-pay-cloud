-- ============================================================
-- 组织与系统（12）演示数据 —— 租户 T001
-- 幂等：INSERT IGNORE，重复执行不产生重复数据
-- 执行方式（务必指定 utf8mb4，避免 Windows 默认 GBK 客户端中文乱码）：
--   mysql --default-character-set=utf8mb4 -uroot -p111111 qinghe_pay_cloud < backend/sql/seed-demo-org.sql
-- 内容：1 条开票设置、2 条通知模板、2 条合规资料、2 条 company_settings
-- 说明：员工、角色、审批组、登录日志已有存量数据，本脚本不重复生成。
-- ============================================================
SET NAMES utf8mb4;

-- 1 条开票设置（tax_rate 为万分比整数：600 = 6%）
INSERT IGNORE INTO company_invoice_settings
(id, tenant_id, invoice_title, tax_no, bank_name, bank_account, bank_address, tax_rate, invoice_flow, updated_by, created_at) VALUES
('INV_DEMO_T001', 'T001', '上海青禾茶饮有限公司', '91310000MA1FL0DEMO', '招商银行上海分行', '121909876510001',
 '上海市黄浦区人民路 100 号', 600, '电子发票，支付成功后自动开具', 'U001', '2026-12-23 10:00:00');

-- 2 条通知模板
INSERT IGNORE INTO notification_templates (id, tenant_id, channel, trigger_event, content, status, created_at) VALUES
('NT_DEMO_001', 'T001', 'SMS', 'ORDER_PAID',
 '【青禾支付云】您的订单 {{orderNo}} 已支付成功，金额 {{amount}} 元，感谢您的惠顾。', 1, '2026-12-23 10:05:00'),
('NT_DEMO_002', 'T001', 'EMAIL', 'SETTLEMENT_DONE',
 '您好，结算批次 {{batchNo}} 已于 {{settledAt}} 完成结算，结算金额 {{amount}} 元，请登录后台查看明细。', 1, '2026-12-23 10:06:00');

-- 2 条合规资料（仅存文件 URL，不做真实上传）
INSERT IGNORE INTO compliance_documents
(id, tenant_id, doc_type, file_name, file_url, expire_date, uploaded_by, created_at) VALUES
('CD_DEMO_001', 'T001', '营业执照', '青禾茶饮营业执照.pdf',
 'https://example.com/compliance/business-license.pdf', '2030-12-31', 'U001', '2026-12-23 10:10:00'),
('CD_DEMO_002', 'T001', '支付业务许可证', '青禾支付业务许可证.pdf',
 'https://example.com/compliance/payment-license.pdf', '2028-06-30', 'U001', '2026-12-23 10:11:00');

-- 2 条企业设置
INSERT IGNORE INTO company_settings (id, tenant_id, config_key, config_value, updated_by, created_at) VALUES
('CS_DEMO_001', 'T001', 'security.session_timeout_minutes', '30', 'U001', '2026-12-23 10:15:00'),
('CS_DEMO_002', 'T001', 'notification.retry_enabled', 'true', 'U001', '2026-12-23 10:16:00');
