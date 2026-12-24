-- ============================================================
-- 04 账户与分账：split_rules 补适用业务类型 / 主体范围字段（F15）
-- 幂等：先查 information_schema，已存在列则跳过（兼容本地已手工补列的库）
-- 执行：mysql --default-character-set=utf8mb4 -uroot -p111111 qinghe_pay_cloud < 本文件
-- ============================================================
SET NAMES utf8mb4;

SET @db := DATABASE();

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'split_rules' AND COLUMN_NAME = 'biz_type') = 0,
  'ALTER TABLE split_rules ADD COLUMN biz_type VARCHAR(32) NOT NULL DEFAULT ''ALL'' COMMENT ''适用业务类型：ALL 或 orders.pay_method（F15）'' AFTER created_at',
  'SELECT ''split_rules.biz_type already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'split_rules' AND COLUMN_NAME = 'subject_scope') = 0,
  'ALTER TABLE split_rules ADD COLUMN subject_scope VARCHAR(64) NOT NULL DEFAULT ''ALL'' COMMENT ''适用主体范围：ALL / TENANT:<tenantId> / STORE:<storeId>（F15）'' AFTER biz_type',
  'SELECT ''split_rules.subject_scope already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 历史规则默认 ALL/ALL，保持原有全量适用语义
UPDATE split_rules SET biz_type = 'ALL' WHERE biz_type IS NULL OR biz_type = '';
UPDATE split_rules SET subject_scope = 'ALL' WHERE subject_scope IS NULL OR subject_scope = '';
