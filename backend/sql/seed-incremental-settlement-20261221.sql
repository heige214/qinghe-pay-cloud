-- 05 清结算模块 · 运行库增量授权 SQL（2026-12-21）
-- 目的：D-1 给财务专员补 reconcile:diff:handle（核销）+ settle:rule:view（规则对照表）。
-- 说明：权限来自查库，不执行本脚本则财务专员核销/看规则接口恒返 20002。可重复执行（INSERT IGNORE）。
-- 基线：04 分支 101 权限点 / 250 授权；执行后 101 权限点 / 252 授权（权限点数不变）。

-- 重要：用 mysql 客户端执行本脚本时必须带 --default-character-set=utf8mb4，否则中文写入会乱码。
SET NAMES utf8mb4;

INSERT IGNORE INTO sys_role_permission (role_id,permission_id) VALUES
  ('FINANCE_SPECIALIST','reconcile:diff:handle'),
  ('FINANCE_SPECIALIST','settle:rule:view');
