-- ============================================================
-- 03 渠道中心：补齐记账式（无真实网关）银行卡 / 会员储值离线渠道，统一订单渠道归因
--   CH_BANK_CARD：CARD / TRANSFER；CH_BALANCE：BALANCE；费率 0（记账式，不伪造真实通道）
-- 同时回填 T001 历史订单/支付单中 channel_id 为空的 CARD / BALANCE 记录
-- 幂等：INSERT IGNORE + 仅回填 NULL，可重复执行
-- 执行：mysql --default-character-set=utf8mb4 -uroot -p111111 qinghe_pay_cloud < 本文件
-- ============================================================
SET NAMES utf8mb4;

INSERT IGNORE INTO channels
(id, tenant_id, code, name, merchant_no, fee_rate, supported_methods, status, is_default, created_at) VALUES
('CH_BANK_CARD', 'T001', 'BANK_CARD', '银行卡（记账式）', NULL, 0, 'CARD,TRANSFER', 'ENABLED', 0, NOW()),
('CH_BALANCE', 'T001', 'BALANCE', '会员储值（记账式）', NULL, 0, 'BALANCE', 'ENABLED', 0, NOW());

-- 历史订单回填（仅 T001 演示租户；其它租户按需在各自渠道配置后同样适用路由决策）
UPDATE orders SET channel_id = 'CH_BANK_CARD'
WHERE tenant_id = 'T001' AND pay_method = 'CARD' AND channel_id IS NULL;
UPDATE orders SET channel_id = 'CH_BALANCE'
WHERE tenant_id = 'T001' AND pay_method = 'BALANCE' AND channel_id IS NULL;
UPDATE orders SET channel_id = 'CH_WECHAT'
WHERE tenant_id = 'T001' AND pay_method = 'SCAN' AND channel_id IS NULL;
UPDATE payments p JOIN orders o ON o.id = p.order_id
SET p.channel_id = o.channel_id
WHERE p.tenant_id = 'T001' AND p.channel_id IS NULL AND o.channel_id IS NOT NULL;
