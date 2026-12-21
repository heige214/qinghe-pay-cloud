-- ============================================================================
-- 迁移：结算规则可配置化（05 清结算中心 · 任务卡 §十四）
-- 日期：2026-12-21
-- 目标：settlement_rules 从「每租户唯一一条」升级为「每主体可配置多条规则」
-- 特性：MySQL 8 兼容、可重复执行（幂等）、不删数据、保留原单条规则数据
-- 执行：mysql -uroot -proot --default-character-set=utf8mb4 qinghe_pay_cloud < 本文件
-- ============================================================================

SET NAMES utf8mb4;

-- ---------- 1. 加列（MySQL8 无 ADD COLUMN IF NOT EXISTS，用 information_schema 判断）----------
DROP PROCEDURE IF EXISTS sp_add_rule_columns;
DELIMITER $$
CREATE PROCEDURE sp_add_rule_columns()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND COLUMN_NAME = 'name') THEN
        ALTER TABLE settlement_rules ADD COLUMN `name` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '规则名称' AFTER `tenant_id`;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND COLUMN_NAME = 'subject_type') THEN
        ALTER TABLE settlement_rules ADD COLUMN `subject_type` VARCHAR(32) NOT NULL DEFAULT 'CHAIN_STORE' COMMENT '主体类型 CHAIN_STORE/SUB_MERCHANT/HQ/CORPORATE' AFTER `name`;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND COLUMN_NAME = 'scope_type') THEN
        ALTER TABLE settlement_rules ADD COLUMN `scope_type` VARCHAR(16) NOT NULL DEFAULT 'ALL' COMMENT '适用对象范围 ALL/STORE/SUB_MERCHANT' AFTER `subject_type`;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND COLUMN_NAME = 'scope_id') THEN
        ALTER TABLE settlement_rules ADD COLUMN `scope_id` VARCHAR(32) DEFAULT NULL COMMENT '指定门店/子商户ID（scope_type=ALL 时为NULL）' AFTER `scope_type`;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND COLUMN_NAME = 'trigger_mode') THEN
        ALTER TABLE settlement_rules ADD COLUMN `trigger_mode` VARCHAR(16) NOT NULL DEFAULT 'AUTO' COMMENT '触发方式 AUTO/MANUAL' AFTER `cutoff_time`;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND COLUMN_NAME = 'trigger_expr') THEN
        ALTER TABLE settlement_rules ADD COLUMN `trigger_expr` VARCHAR(32) DEFAULT NULL COMMENT '执行时间描述 如 09:00 / 周一 10:00 / 手动触发' AFTER `trigger_mode`;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND COLUMN_NAME = 'updated_at') THEN
        ALTER TABLE settlement_rules ADD COLUMN `updated_at` DATETIME(3) DEFAULT NULL COMMENT '最后修改时间' AFTER `created_at`;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND COLUMN_NAME = 'updated_by') THEN
        ALTER TABLE settlement_rules ADD COLUMN `updated_by` VARCHAR(32) DEFAULT NULL COMMENT '最后修改人' AFTER `updated_at`;
    END IF;
END$$
DELIMITER ;
CALL sp_add_rule_columns();
DROP PROCEDURE sp_add_rule_columns;

-- ---------- 2. 修改 cycle 列注释（扩为 4 周期，列类型 VARCHAR(8) 不变）----------
ALTER TABLE settlement_rules MODIFY COLUMN `cycle` VARCHAR(8) NOT NULL DEFAULT 'T1' COMMENT '结算周期 T0/T1/WEEKLY/MONTHLY';

-- ---------- 3. 唯一键改造：(tenant_id) → (tenant_id, subject_type, scope_type, scope_id) ----------
-- scope_id 可为 NULL，MySQL 唯一键允许多个 NULL，故用 COALESCE 生成列保证幂等唯一
DROP PROCEDURE IF EXISTS sp_change_rule_uk;
DELIMITER $$
CREATE PROCEDURE sp_change_rule_uk()
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.STATISTICS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND INDEX_NAME = 'uk_settlement_rules') THEN
        ALTER TABLE settlement_rules DROP INDEX `uk_settlement_rules`;
    END IF;
    -- 用 scope_key 生成列规避 NULL 多值问题（scope_id 为空时归一为 ''）
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND COLUMN_NAME = 'scope_key') THEN
        ALTER TABLE settlement_rules ADD COLUMN `scope_key` VARCHAR(64)
            GENERATED ALWAYS AS (CONCAT(scope_type, ':', COALESCE(scope_id, ''))) STORED;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules' AND INDEX_NAME = 'uk_rule_scope') THEN
        ALTER TABLE settlement_rules ADD UNIQUE KEY `uk_rule_scope` (`tenant_id`, `subject_type`, `scope_key`);
    END IF;
END$$
DELIMITER ;
CALL sp_change_rule_uk();
DROP PROCEDURE sp_change_rule_uk;

-- ---------- 4. seed 4 条默认规则（幂等，仅当该租户无规则时插入）----------
-- 原单条规则数据保留不删；若已有数据，用 UPDATE 补齐 subject_type 等默认值（第一条→连锁门店）
UPDATE settlement_rules
SET name = '连锁门店 · 标准结算',
    subject_type = 'CHAIN_STORE', scope_type = 'ALL', scope_id = NULL,
    cycle = 'T1', cutoff_time = '09:00:00', trigger_mode = 'AUTO', trigger_expr = '09:00',
    min_amount = 0, status = 1,
    updated_at = NOW(3)
WHERE name = '' AND subject_type = 'CHAIN_STORE';

INSERT INTO settlement_rules
    (id, tenant_id, name, subject_type, scope_type, scope_id, cycle, cutoff_time,
     trigger_mode, trigger_expr, min_amount, status, created_at)
SELECT CONCAT('SR-DEFAULT-', s.subject_type), 'T001', s.rule_name, s.subject_type, 'ALL', NULL,
       s.cycle, s.cutoff_time, 'AUTO', s.exec_time, 0, 1, NOW(3)
FROM (
    SELECT 'SUB_MERCHANT' AS subject_type, '平台子商户 · 标准结算' AS rule_name, 'T0' AS cycle, '22:30:00' AS cutoff_time, '22:30' AS exec_time
    UNION ALL SELECT 'HQ', '集团总部 · 周结', 'WEEKLY', '10:00:00', '周一 10:00'
    UNION ALL SELECT 'CORPORATE', '对公账户 · 月结（手动触发）', 'MONTHLY', NULL, '手动触发'
) s
WHERE NOT EXISTS (SELECT 1 FROM settlement_rules r WHERE r.tenant_id = 'T001' AND r.subject_type = s.subject_type)
  AND EXISTS (SELECT 1 FROM settlement_rules r WHERE r.tenant_id = 'T001');

-- ---------- 5. 验证 ----------
SELECT id, name, subject_type, cycle, cutoff_time, trigger_mode, trigger_expr, min_amount, status
FROM settlement_rules WHERE tenant_id = 'T001' ORDER BY subject_type;
SELECT '列数' AS item, COUNT(*) AS cnt FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'settlement_rules';