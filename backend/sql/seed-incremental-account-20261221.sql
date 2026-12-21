-- 04 账户与分账模块 · 运行库增量授权 SQL（2026-12-21）
-- 目的：D-1 给平台商户管理员补 account:edit；D-2 新增 split:compensation:operate 并授权财务总监/超管。
-- 说明：权限点来自查库，不执行本脚本则新权限接口恒返 20002。可重复执行（INSERT IGNORE）。
-- 执行后：sys_permission 100→101；sys_role_permission 授权 +3（D-1 一条 + D-2 两条）。

-- 重要：用 mysql 客户端执行本脚本时必须带 --default-character-set=utf8mb4，否则中文描述写入会乱码。
SET NAMES utf8mb4;

-- D-2：新权限点（资金类，强制审计）
INSERT IGNORE INTO sys_permission (id,module,name,is_fund,is_sensitive,description)
VALUES ('split:compensation:operate','分账','异常补偿操作','1','0','资金类，强制审计');

-- D-1：平台商户管理员可新增账户（需求口径）
INSERT IGNORE INTO sys_role_permission (role_id,permission_id)
VALUES ('PLATFORM_MERCHANT_ADMIN','account:edit');

-- D-2：财务总监 + 超管可处理异常补偿
INSERT IGNORE INTO sys_role_permission (role_id,permission_id) VALUES
  ('FINANCE_DIRECTOR','split:compensation:operate'),
  ('SUPER_ADMIN','split:compensation:operate');
