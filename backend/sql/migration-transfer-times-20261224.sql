-- ============================================================
-- 06 转账付款：补齐真实审批处理时间 / 出账时间字段
--   transfer_requests.paid_at       实际出账时间（历史空值由代码回退 createdAt）
--   transfer_approvals.decided_at   审批通过/驳回时间（历史空值由代码回退 createdAt）
--   transfer_approvals.updated_at   审批记录最近更新时间
-- 幂等：先查 information_schema，已存在列则跳过
-- 执行：mysql --default-character-set=utf8mb4 -uroot -p111111 qinghe_pay_cloud < 本文件
-- ============================================================
SET NAMES utf8mb4;

SET @db := DATABASE();

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'transfer_requests' AND COLUMN_NAME = 'paid_at') = 0,
  'ALTER TABLE transfer_requests ADD COLUMN paid_at DATETIME(3) DEFAULT NULL COMMENT ''实际出账时间（PAID 时写入）'' AFTER receipt_no',
  'SELECT ''transfer_requests.paid_at already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'transfer_approvals' AND COLUMN_NAME = 'decided_at') = 0,
  'ALTER TABLE transfer_approvals ADD COLUMN decided_at DATETIME(3) DEFAULT NULL COMMENT ''审批处理时间（通过/驳回写入）'' AFTER opinion',
  'SELECT ''transfer_approvals.decided_at already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'transfer_approvals' AND COLUMN_NAME = 'updated_at') = 0,
  'ALTER TABLE transfer_approvals ADD COLUMN updated_at DATETIME(3) DEFAULT NULL COMMENT ''审批记录最近更新时间'' AFTER decided_at',
  'SELECT ''transfer_approvals.updated_at already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
