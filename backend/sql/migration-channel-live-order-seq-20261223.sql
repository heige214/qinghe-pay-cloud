-- 2026-12-23 渠道中心真实化（03）+ 订单号原子序列（F01）本地库补齐
-- 来源：frontend/docs/渠道中心-真实渠道配置与监控修复任务卡.md §七、企业收款与平台分账-遗留缺陷修复任务卡.md §四
-- 说明：对应提交 origin/main 33f33e0 / b40c73f，代码已引用以下列与表。

ALTER TABLE channels
  ADD COLUMN secret_ref VARCHAR(128) DEFAULT NULL COMMENT '密钥引用/密文标识，禁止明文',
  ADD COLUMN key_expires_at DATETIME(3) DEFAULT NULL COMMENT '密钥到期时间',
  ADD COLUMN latency_threshold_ms INT DEFAULT 3000 COMMENT '延迟告警阈值(ms)',
  ADD COLUMN alert_status VARCHAR(16) DEFAULT 'ONLINE' COMMENT 'ONLINE/ALERT/DISABLED',
  ADD COLUMN updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3);

ALTER TABLE channel_route_rules
  ADD COLUMN conditions JSON DEFAULT NULL COMMENT '结构化触发条件',
  ADD COLUMN channel_sequence JSON DEFAULT NULL COMMENT '有序通道列表',
  ADD COLUMN effective_from DATETIME(3) DEFAULT NULL COMMENT '生效时间，仅对新订单生效',
  ADD COLUMN version INT NOT NULL DEFAULT 1;

ALTER TABLE channel_logs
  ADD COLUMN event_type VARCHAR(64) DEFAULT NULL,
  ADD COLUMN response_ms INT DEFAULT NULL,
  ADD COLUMN trace_id VARCHAR(64) DEFAULT NULL,
  MODIFY COLUMN channel_id VARCHAR(32) DEFAULT NULL COMMENT '允许全局事件为空';

CREATE TABLE IF NOT EXISTS channel_metrics_minute (
  id VARCHAR(32) NOT NULL,
  tenant_id VARCHAR(32) NOT NULL,
  channel_id VARCHAR(32) NOT NULL,
  minute_at DATETIME(3) NOT NULL,
  req_count INT NOT NULL DEFAULT 0,
  success_count INT NOT NULL DEFAULT 0,
  fail_count INT NOT NULL DEFAULT 0,
  avg_response_ms INT NOT NULL DEFAULT 0,
  failover_count INT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_channel_metric (tenant_id, channel_id, minute_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS order_no_seq (
  tenant_id VARCHAR(32) NOT NULL,
  stat_date VARCHAR(8) NOT NULL,
  next_val  BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (tenant_id, stat_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT IGNORE INTO sys_role_permission (role_id, permission_id) VALUES
  ('OPERATIONS_MANAGER',      'channel:log:view'),
  ('OPERATIONS_MANAGER',      'channel:route:edit'),
  ('PLATFORM_MERCHANT_ADMIN', 'channel:view'),
  ('PLATFORM_MERCHANT_ADMIN', 'channel:route:view'),
  ('PLATFORM_MERCHANT_ADMIN', 'channel:log:view'),
  ('PLATFORM_MERCHANT_ADMIN', 'channel:route:edit');
