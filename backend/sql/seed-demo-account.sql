-- 04 账户与分账模块 · 演示数据（可选执行，验证后请回滚）
-- 用途：填充账户树 + 一条标准分账规则，供页面演示规则编排与账户层级。
-- 注意：本脚本只建账户与规则，不预置分账流水；执行分账请在页面点「执行」或调 /split-records/execute。
-- 回滚：DELETE FROM split_rule_items WHERE rule_id LIKE 'DEMO-%';
--       DELETE FROM split_rules WHERE id LIKE 'DEMO-%';
--       DELETE FROM account_ledger WHERE account_id LIKE 'DEMO-%';
--       DELETE FROM accounts WHERE id LIKE 'DEMO-%';
--       DELETE FROM split_records WHERE id LIKE 'DEMO-SPL-%';

-- 重要：用 mysql 客户端执行本脚本时必须带 --default-character-set=utf8mb4，
-- 否则中文名称写入会乱码（命令行默认 latin1）。
SET NAMES utf8mb4;

INSERT IGNORE INTO accounts (id,tenant_id,name,type,owner_id,balance,parent_id,status,created_at) VALUES
  ('DEMO-AC-MAIN','T001','青禾主体账户','MAIN',NULL,0,NULL,'ACTIVE',NOW(3)),
  ('DEMO-AC-PLAT','T001','平台技术服务','PLATFORM_FEE',NULL,0,'DEMO-AC-MAIN','ACTIVE',NOW(3)),
  ('DEMO-AC-HQ','T001','总部分润','PROFIT',NULL,0,'DEMO-AC-MAIN','ACTIVE',NOW(3)),
  ('DEMO-AC-STORE','T001','门店子账户','STORE_SUB','S001',0,'DEMO-AC-MAIN','ACTIVE',NOW(3));

INSERT IGNORE INTO split_rules (id,tenant_id,name,status,effective_at,created_by,created_at) VALUES
  ('DEMO-SR-001','T001','连锁茶饮 · 标准分账模板','ACTIVE',NULL,'U001',NOW(3));

INSERT IGNORE INTO split_rule_items (id,tenant_id,rule_id,receiver_type,ratio,fixed_amount,account_id,priority,created_at) VALUES
  ('DEMO-SI-1','T001','DEMO-SR-001','PLATFORM',2000,0,'DEMO-AC-PLAT',1,NOW(3)),
  ('DEMO-SI-2','T001','DEMO-SR-001','HQ',3000,0,'DEMO-AC-HQ',2,NOW(3)),
  ('DEMO-SI-3','T001','DEMO-SR-001','STORE',5000,0,'DEMO-AC-STORE',3,NOW(3));
