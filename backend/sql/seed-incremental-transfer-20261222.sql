-- 06 转账付款 D-1 补授权：L1 主管复核可执行审批
-- 执行：mysql -uroot -p --default-character-set=utf8mb4 qinghe_pay_cloud < 本文件
-- 幂等：INSERT IGNORE，重复执行不新增
SET NAMES utf8mb4;

-- DEPT_SUPERVISOR 补授 transfer:approve（101/255 → 101/256）
INSERT IGNORE INTO sys_role_permission (role_id, permission_id) VALUES ('DEPT_SUPERVISOR', 'transfer:approve');

-- D-1 闭环补授 transfer:view：主管菜单可见「转账付款」，且页面 load() 可请求 overview/list
-- （复验新 P1：主管有 approve 无 view，菜单隐藏且页面加载失败，无法完成审批闭环）
-- 授权 101/256 → 101/257
INSERT IGNORE INTO sys_role_permission (role_id, permission_id) VALUES ('DEPT_SUPERVISOR', 'transfer:view');
