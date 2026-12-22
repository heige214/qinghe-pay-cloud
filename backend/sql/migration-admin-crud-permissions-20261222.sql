-- ============================================================================
-- 07 门店与终端 / 08 会员与商品 管理后台 CRUD 权限补齐（幂等迁移）
-- 日期：2026-12-22
-- 内容：
--   1. 新增权限点 member:info:edit（管理后台新建/编辑/注销会员）
--   2. 授予 SUPER_ADMIN、OPERATIONS_MANAGER
-- 执行：mysql -uroot -p --default-character-set=utf8mb4 qinghe_pay_cloud < 本文件
-- 特性：INSERT IGNORE，可重复执行，不删改既有数据
-- ============================================================================
SET NAMES utf8mb4;

INSERT IGNORE INTO sys_permission (id, module, name, is_fund, is_sensitive, description)
VALUES ('member:info:edit', '会员', '编辑会员', 0, 0, '管理后台新建/编辑/软注销会员');

INSERT IGNORE INTO sys_role_permission (role_id, permission_id) VALUES ('SUPER_ADMIN', 'member:info:edit');
INSERT IGNORE INTO sys_role_permission (role_id, permission_id) VALUES ('OPERATIONS_MANAGER', 'member:info:edit');
