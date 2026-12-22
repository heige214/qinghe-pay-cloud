-- 青禾支付云 · 权限模型表结构（最终版 v1.3 · 2026-12-17 定稿）
-- MySQL 8.0 / InnoDB / utf8mb4
-- 定稿口径（与门店终端实际规则一致）：
--   1) 交班：仅当班收银员本人确认（店员或店长被设为当班时均可，shift:close:confirm 两角色都有；
--      非当班的店长仍只读）；班次表保存实收/退款/实点/差异/确认人/确认时间快照。
--   2) 本店流水仅店长：flow:view / flow:detail:view 仅 STORE_MANAGER，店员无。
--   3) 终端设备：店长可登记本店设备并切换在线/离线（device:info:update），店员只读；
--      设备有 name，类型支持 POS / QRCODE / TABLET / PRINTER。
--   4) 商品：店长可新增商品（product:info:create），商品带 color / sort_no，经 product_stores 归属门店。
--   5) 今日售罄：门店级口径，stores.sold_out_date = 当天则全店停单（store_product_soldout 预留按商品口径）。
--   6) 账号：STORE 端登录账号 = 手机号并写入 sys_user.username；在岗由 OPEN 班次推导，
--      store_members 不存 on_duty；角色同时落 store_members.in_store_role 与 sys_user_role（同事务维护）。
--   7) 会员租户级唯一（tenant_id, phone）；等级用 member_levels；储值流水必带 idempotency_key。
--   8) 订单状态 PENDING/SUCCESS/REFUNDED/CLOSED；全额退款更新 orders.status=REFUNDED 并写 refunds。
-- 约定：金额一律 BIGINT 存「分」；时间 DATETIME(3)；主键 VARCHAR(32) 与接口契约 id:string 一致；
--       所有业务表必须带 tenant_id，由 MyBatis-Plus TenantLineInnerInterceptor 强制注入。

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ============================================================
-- 1. 租户与组织
-- ============================================================

CREATE TABLE IF NOT EXISTS sys_tenant (
  id            VARCHAR(32)  NOT NULL COMMENT '租户ID',
  name          VARCHAR(128) NOT NULL COMMENT '企业名称',
  status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='企业租户';

-- 数据范围可选的组织节点，scope_ids 引用此表
CREATE TABLE IF NOT EXISTS sys_scope_resource (
  id            VARCHAR(32)  NOT NULL COMMENT '组织节点ID',
  tenant_id     VARCHAR(32)  NOT NULL COMMENT '租户ID',
  parent_id     VARCHAR(32)  DEFAULT NULL COMMENT '父节点',
  scope_type    VARCHAR(24)  NOT NULL COMMENT 'REGION / PLATFORM_ENTITY / STORE',
  name          VARCHAR(128) NOT NULL,
  status        TINYINT      NOT NULL DEFAULT 1,
  PRIMARY KEY (id),
  KEY idx_scope_tenant (tenant_id, scope_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='数据范围组织节点';

-- ============================================================
-- 2. 用户 / 角色 / 权限点（RBAC 功能权限维度）
-- ============================================================

CREATE TABLE IF NOT EXISTS sys_user (
  id            VARCHAR(32)  NOT NULL COMMENT '用户ID',
  tenant_id     VARCHAR(32)  NOT NULL COMMENT '租户ID，跨企业隔离根字段',
  username      VARCHAR(64)  NOT NULL COMMENT '登录账号（STORE 端 = 手机号，与 username 同值）',
  password_hash VARCHAR(128) NOT NULL COMMENT 'BCrypt 哈希，禁止明文',
  real_name     VARCHAR(64)  NOT NULL COMMENT '姓名',
  phone         VARCHAR(20)  DEFAULT NULL COMMENT '手机号，店员账号即以此登录',
  store_id      VARCHAR(32)  DEFAULT NULL COMMENT '门店账号绑定的门店，STORE 范围必填',
  status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  perm_version  INT          NOT NULL DEFAULT 1 COMMENT '权限版本，授权变更后自增使令牌失效',
  last_login_at DATETIME(3)  DEFAULT NULL,
  created_by    VARCHAR(32)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_tenant_username (tenant_id, username),
  KEY idx_user_store (tenant_id, store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='员工/用户账号';

CREATE TABLE IF NOT EXISTS sys_role (
  id            VARCHAR(32)  NOT NULL COMMENT '角色编码，如 STORE_MANAGER',
  tenant_id     VARCHAR(32)  NOT NULL DEFAULT 'SYSTEM' COMMENT 'SYSTEM=内置角色；企业自定义角色填租户ID',
  name          VARCHAR(64)  NOT NULL COMMENT '角色名称',
  portal        VARCHAR(16)  NOT NULL COMMENT 'ADMIN 管理后台 / STORE 门店终端',
  is_builtin    TINYINT      NOT NULL DEFAULT 1 COMMENT '1内置不可改 0可自定义',
  description   VARCHAR(255) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_role_portal (portal)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色（带端属性）';

CREATE TABLE IF NOT EXISTS sys_permission (
  id            VARCHAR(64)  NOT NULL COMMENT '权限点编码 模块:资源:动作',
  module        VARCHAR(32)  NOT NULL COMMENT '所属模块',
  name          VARCHAR(64)  NOT NULL,
  is_fund       TINYINT      NOT NULL DEFAULT 0 COMMENT '1=资金类动作，强制审计',
  is_sensitive  TINYINT      NOT NULL DEFAULT 0 COMMENT '1=授权变更类动作，强制审计',
  description   VARCHAR(255) DEFAULT NULL,
  PRIMARY KEY (id),
  KEY idx_perm_module (module)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='权限点';

CREATE TABLE IF NOT EXISTS sys_role_permission (
  role_id       VARCHAR(32) NOT NULL,
  permission_id VARCHAR(64) NOT NULL,
  PRIMARY KEY (role_id, permission_id),
  KEY idx_rp_perm (permission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色→权限点';

-- 用户×角色授权：多对多，兼任两端即新增一条不同 portal 的记录
CREATE TABLE IF NOT EXISTS sys_user_role (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  user_id       VARCHAR(32)  NOT NULL,
  role_id       VARCHAR(32)  NOT NULL,
  scope_type    VARCHAR(24)  NOT NULL DEFAULT 'STORE' COMMENT 'ALL_GROUP/REGION/PLATFORM_ENTITY/STORE',
  scope_ids     JSON         DEFAULT NULL COMMENT '范围节点ID数组，ALL_GROUP 时为 null',
  granted_by    VARCHAR(32)  DEFAULT NULL COMMENT '授权人，须为 SUPER_ADMIN',
  granted_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_role (tenant_id, user_id, role_id),
  KEY idx_ur_scope (tenant_id, scope_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户角色授权（含数据范围）';

-- 互斥权限对：授权时校验，实现「钱和权分开」
CREATE TABLE IF NOT EXISTS sys_sod_constraint (
  id              VARCHAR(32) NOT NULL,
  permission_a    VARCHAR(64) NOT NULL COMMENT '可用通配符前缀，如 risk:%',
  permission_b    VARCHAR(64) NOT NULL COMMENT '可用通配符前缀，如 %:initiate',
  scope_note      VARCHAR(128) DEFAULT NULL COMMENT '约束说明',
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='职责分离互斥约束';

-- ============================================================
-- 3. 审批链（业务规则维度，不进角色表）
-- ============================================================

CREATE TABLE IF NOT EXISTS sys_approval_group (
  id            VARCHAR(32) NOT NULL,
  tenant_id     VARCHAR(32) NOT NULL,
  level         INT         NOT NULL COMMENT '1主管复核 2财务总监 3CFO终审',
  name          VARCHAR(64) NOT NULL,
  amount_min    BIGINT      NOT NULL DEFAULT 0 COMMENT '触发该级的最小金额，单位分',
  PRIMARY KEY (id),
  UNIQUE KEY uk_group_level (tenant_id, level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审批组（按级）';

CREATE TABLE IF NOT EXISTS sys_approval_group_member (
  group_id      VARCHAR(32) NOT NULL,
  user_id       VARCHAR(32) NOT NULL,
  PRIMARY KEY (group_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审批组成员';

CREATE TABLE IF NOT EXISTS approval_instance (
  id            VARCHAR(32)  NOT NULL COMMENT '审批实例ID',
  tenant_id     VARCHAR(32)  NOT NULL,
  biz_type      VARCHAR(24)  NOT NULL COMMENT 'TRANSFER / REFUND',
  biz_id        VARCHAR(32)  NOT NULL COMMENT '业务单据ID',
  amount        BIGINT       NOT NULL COMMENT '金额，单位分',
  creator_id    VARCHAR(32)  NOT NULL COMMENT '发起人',
  current_level INT          NOT NULL DEFAULT 1 COMMENT '当前审批级',
  max_level     INT          NOT NULL DEFAULT 3 COMMENT '按金额确定的最高级',
  status        VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/REJECTED',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  finished_at   DATETIME(3)  DEFAULT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_instance_biz (tenant_id, biz_type, biz_id),
  KEY idx_instance_status (tenant_id, status, current_level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审批实例';

CREATE TABLE IF NOT EXISTS approval_step (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  instance_id   VARCHAR(32)  NOT NULL,
  level         INT          NOT NULL,
  approver_id   VARCHAR(32)  DEFAULT NULL COMMENT '实际操作人',
  creator_id    VARCHAR(32)  NOT NULL COMMENT '单据发起人（冗余用于 DB 约束）',
  action        VARCHAR(16)  DEFAULT NULL COMMENT 'APPROVE / REJECT',
  reason        VARCHAR(255) DEFAULT NULL COMMENT '驳回原因必填',
  operated_at   DATETIME(3)  DEFAULT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_step_level (instance_id, level),
  KEY idx_step_approver (tenant_id, approver_id),
  CONSTRAINT ck_step_not_creator CHECK (approver_id IS NULL OR approver_id <> creator_id),
  CONSTRAINT ck_reject_reason CHECK (action IS NULL OR action <> 'REJECT' OR (reason IS NOT NULL AND reason <> ''))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审批步骤（R1 SoD 由 CHECK 保证）';

-- ============================================================
-- 4. 审计
-- ============================================================

CREATE TABLE IF NOT EXISTS audit_log (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  tenant_id     VARCHAR(32)  NOT NULL,
  store_id      VARCHAR(32)  DEFAULT NULL COMMENT '操作门店（门店端必填，后台跨店可空）',
  actor_id      VARCHAR(32)  NOT NULL,
  portal        VARCHAR(16)  NOT NULL,
  role_snapshot JSON         DEFAULT NULL COMMENT '操作时角色快照',
  permission    VARCHAR(64)  DEFAULT NULL,
  resource_type VARCHAR(32)  DEFAULT NULL,
  resource_id   VARCHAR(64)  DEFAULT NULL,
  action        VARCHAR(48)  NOT NULL,
  before_value  JSON         DEFAULT NULL,
  after_value   JSON         DEFAULT NULL,
  amount        BIGINT       DEFAULT NULL COMMENT '涉及金额，单位分',
  result        VARCHAR(16)  NOT NULL COMMENT 'SUCCESS / DENIED',
  deny_code     VARCHAR(16)  DEFAULT NULL COMMENT '拒绝时的错误码',
  ip            VARCHAR(64)  DEFAULT NULL,
  user_agent    VARCHAR(255) DEFAULT NULL,
  trace_id      VARCHAR(64)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_audit_tenant_time (tenant_id, created_at),
  KEY idx_audit_store_time (tenant_id, store_id, created_at),
  KEY idx_audit_actor (tenant_id, actor_id),
  KEY idx_audit_trace (trace_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='只追加审计日志';

-- ============================================================
-- 5. 业务表 v1.2（统一复数命名，全部带 tenant_id，金额 BIGINT 存「分」）
--    K1: tenant_id = company_id 业务别名，禁止双隔离键
--    K2: 规则类 JSON 已拆明细表；split_records.rule_snapshot 为只读历史快照
--    与 docs/openapi.yaml v1.2.0 的端点一一对应
-- ============================================================

-- ---- 5.1 组织与系统 ----

CREATE TABLE IF NOT EXISTS stores (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  code               VARCHAR(64)  NOT NULL COMMENT '门店编码',
  name               VARCHAR(128) NOT NULL,
  type               VARCHAR(16)  NOT NULL DEFAULT 'DIRECT' COMMENT 'DIRECT 直营 / FRANCHISE 加盟',
  region_id          VARCHAR(32)  DEFAULT NULL COMMENT '数据范围 REGION 关联',
  address            VARCHAR(255) DEFAULT NULL,
  status             VARCHAR(16)  NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN / CLOSED / SUSPENDED',
  sold_out_date      DATE         DEFAULT NULL COMMENT '本店今日售罄日期（=当天则全店停单，隔天自动失效）',
  today_amount       BIGINT       NOT NULL DEFAULT 0 COMMENT '当日营业额，单位分',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_stores_code (tenant_id, code),
  KEY idx_stores_region (tenant_id, region_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门店档案';

CREATE TABLE IF NOT EXISTS store_members (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  store_id           VARCHAR(32)  NOT NULL COMMENT '数据范围过滤字段',
  user_id            VARCHAR(32)  NOT NULL COMMENT '关联 sys_user',
  in_store_role      VARCHAR(16)  NOT NULL DEFAULT 'CLERK' COMMENT 'MANAGER / CLERK，与 sys_user_role 同事务同步',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_store_members (tenant_id, store_id, user_id),
  KEY idx_store_members_user (tenant_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门店成员（员工与门店绑定；在岗状态由 shifts 中 OPEN 班次的 cashier_id 推导，不存本表）';

CREATE TABLE IF NOT EXISTS terminals (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  store_id           VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL COMMENT '设备名称，如 POS 一体机 #1',
  type               VARCHAR(16)  NOT NULL COMMENT 'POS / QRCODE / TABLET / PRINTER',
  code               VARCHAR(64)  NOT NULL COMMENT '设备编号',
  status             VARCHAR(16)  NOT NULL DEFAULT 'ONLINE' COMMENT 'ONLINE / OFFLINE / DISABLED',
  last_heartbeat_at  DATETIME(3)  DEFAULT NULL COMMENT '最近活跃时间',
  firmware_version   VARCHAR(32)  DEFAULT NULL COMMENT '固件版本，设备详情抽屉展示',
  network_signal     VARCHAR(16)  DEFAULT NULL COMMENT '网络信号',
  today_trade_count  INT          NOT NULL DEFAULT 0 COMMENT '今日交易笔数',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_terminals_code (tenant_id, code),
  KEY idx_terminals_store (tenant_id, store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='终端设备';

CREATE TABLE IF NOT EXISTS terminal_events (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  terminal_id        VARCHAR(32)  NOT NULL,
  store_id           VARCHAR(32)  NOT NULL,
  event_type         VARCHAR(32)  NOT NULL COMMENT 'ALERT / STATUS_CHANGE / HEARTBEAT_LOST',
  level              VARCHAR(16)  NOT NULL DEFAULT 'INFO',
  detail             VARCHAR(512) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_terminal_events (tenant_id, terminal_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备事件（告警与状态变化）';

CREATE TABLE IF NOT EXISTS company_invoice_settings (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  invoice_title      VARCHAR(128) NOT NULL COMMENT '开票主体',
  tax_no             VARCHAR(64)  NOT NULL,
  bank_name          VARCHAR(128) DEFAULT NULL,
  bank_account       VARCHAR(64)  DEFAULT NULL,
  bank_address       VARCHAR(255) DEFAULT NULL,
  tax_rate           INT          NOT NULL DEFAULT 0 COMMENT '税率，万分比整数',
  invoice_flow       VARCHAR(64)  DEFAULT NULL COMMENT '开票流程设置',
  updated_by         VARCHAR(32)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_invoice_settings (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='开票与税务设置';

CREATE TABLE IF NOT EXISTS company_settings (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  config_key         VARCHAR(64)  NOT NULL,
  config_value       TEXT         DEFAULT NULL,
  updated_by         VARCHAR(32)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_company_settings (tenant_id, config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='企业设置（安全策略、通知开关）';

CREATE TABLE IF NOT EXISTS notification_templates (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  channel            VARCHAR(16)  NOT NULL COMMENT 'SMS / EMAIL / WECOM',
  trigger_event      VARCHAR(64)  NOT NULL,
  content            TEXT         NOT NULL,
  status             TINYINT      NOT NULL DEFAULT 1,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_notification_tpl (tenant_id, trigger_event)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='通知模板';

CREATE TABLE IF NOT EXISTS compliance_documents (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  doc_type           VARCHAR(32)  NOT NULL COMMENT '证照类型',
  file_name          VARCHAR(128) NOT NULL,
  file_url           VARCHAR(255) NOT NULL,
  expire_date        DATE         DEFAULT NULL,
  uploaded_by        VARCHAR(32)  NOT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_compliance_expire (tenant_id, expire_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='合规资料';

CREATE TABLE IF NOT EXISTS login_logs (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  user_id            VARCHAR(32)  DEFAULT NULL COMMENT '命中账号（账号不存在时为空）',
  store_id           VARCHAR(32)  DEFAULT NULL COMMENT '登录账号所属门店（门店端）',
  username           VARCHAR(64)  NOT NULL,
  login_method       VARCHAR(16)  NOT NULL DEFAULT 'PASSWORD' COMMENT 'PASSWORD / CODE / FACE',
  login_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  ip                 VARCHAR(64)  DEFAULT NULL,
  result             VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS / FAIL / ABNORMAL',
  user_agent         VARCHAR(255) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_login_logs (tenant_id, login_at),
  KEY idx_login_logs_store (tenant_id, store_id, login_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='登录日志';

-- ---- 5.2 商品与会员 ----

CREATE TABLE IF NOT EXISTS products (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  category           VARCHAR(32)  DEFAULT NULL,
  price              BIGINT       NOT NULL COMMENT '售价，单位分',
  color              VARCHAR(16)  DEFAULT NULL COMMENT '收银台色块，如 #cfe0c3',
  sort_no            INT          NOT NULL DEFAULT 0 COMMENT '收银台排序',
  spec               VARCHAR(128) DEFAULT NULL COMMENT '规格',
  image_url          VARCHAR(255) DEFAULT NULL,
  status             VARCHAR(16)  NOT NULL DEFAULT 'ON' COMMENT 'ON / OFF 上下架',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_products_name (tenant_id, name),
  KEY idx_products_category (tenant_id, category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品（适用门店见 product_stores；名称租户内唯一）';

CREATE TABLE IF NOT EXISTS product_stores (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  product_id         VARCHAR(32)  NOT NULL,
  store_id           VARCHAR(32)  NOT NULL,
  status             TINYINT      NOT NULL DEFAULT 1,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_product_stores (tenant_id, product_id, store_id),
  KEY idx_product_stores_store (tenant_id, store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品适用门店（多对多）';

CREATE TABLE IF NOT EXISTS store_product_soldout (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  store_id           VARCHAR(32)  NOT NULL,
  product_id         VARCHAR(32)  NOT NULL,
  stat_date          DATE         NOT NULL,
  sold_out           TINYINT      NOT NULL DEFAULT 0,
  operator_id        VARCHAR(32)  NOT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_soldout (tenant_id, store_id, product_id, stat_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='按商品今日售罄（预留：当前门店级口径见 stores.sold_out_date）';

CREATE TABLE IF NOT EXISTS member_levels (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  discount_rate      INT          NOT NULL DEFAULT 100 COMMENT '折扣，百分比整数（95=95折）',
  upgrade_condition  VARCHAR(255) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_member_levels (tenant_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='会员等级';

CREATE TABLE IF NOT EXISTS members (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  member_no          VARCHAR(32)  NOT NULL COMMENT '会员号',
  name               VARCHAR(64)  NOT NULL,
  phone              VARCHAR(20)  NOT NULL,
  level_id           VARCHAR(32)  DEFAULT NULL,
  store_id           VARCHAR(32)  DEFAULT NULL COMMENT '归属门店',
  balance            BIGINT       NOT NULL DEFAULT 0 COMMENT '储值余额，单位分，由流水累加',
  total_consumed     BIGINT       NOT NULL DEFAULT 0 COMMENT '累计消费，单位分',
  status             TINYINT      NOT NULL DEFAULT 1,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_members_no (tenant_id, member_no),
  UNIQUE KEY uk_members_phone (tenant_id, phone),
  KEY idx_members_store (tenant_id, store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='会员档案';

CREATE TABLE IF NOT EXISTS member_wallet_transactions (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  member_id          VARCHAR(32)  NOT NULL,
  store_id           VARCHAR(32)  DEFAULT NULL,
  type               VARCHAR(16)  NOT NULL COMMENT 'RECHARGE / CONSUME / REFUND_REVERSE',
  amount             BIGINT       NOT NULL COMMENT '变动金额，单位分，冲正为负',
  balance_after      BIGINT       NOT NULL,
  order_id           VARCHAR(32)  DEFAULT NULL COMMENT '关联订单',
  operator_id        VARCHAR(32)  NOT NULL,
  idempotency_key    VARCHAR(128) NOT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_wallet_idem (tenant_id, idempotency_key),
  KEY idx_wallet_member (tenant_id, member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='储值流水（余额可逐笔重算）';

-- ---- 5.3 渠道与交易 ----

CREATE TABLE IF NOT EXISTS channels (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  code               VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  merchant_no        VARCHAR(64)  DEFAULT NULL COMMENT '商户号',
  fee_rate           INT          NOT NULL DEFAULT 0 COMMENT '费率，万分比整数',
  supported_methods  VARCHAR(255) DEFAULT NULL COMMENT '支持的支付方式',
  status             VARCHAR(16)  NOT NULL DEFAULT 'ENABLED',
  is_default         TINYINT      NOT NULL DEFAULT 0 COMMENT '是否默认渠道',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_channels_code (tenant_id, code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='支付渠道';

CREATE TABLE IF NOT EXISTS channel_route_rules (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  trigger_condition  VARCHAR(255) NOT NULL,
  channel_id         VARCHAR(32)  NOT NULL COMMENT '目标渠道',
  priority           INT          NOT NULL DEFAULT 1 COMMENT '目标渠道先后顺序',
  status             TINYINT      NOT NULL DEFAULT 1,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_channel_route (tenant_id, trigger_condition, priority)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='渠道路由策略（明细化，取代 channel.config）';

CREATE TABLE IF NOT EXISTS channel_logs (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  channel_id         VARCHAR(32)  NOT NULL,
  level              VARCHAR(16)  NOT NULL DEFAULT 'INFO',
  content            VARCHAR(512) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_channel_logs (tenant_id, channel_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='渠道日志';

CREATE TABLE IF NOT EXISTS orders (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  order_no           VARCHAR(32)  NOT NULL,
  trade_no           VARCHAR(64)  DEFAULT NULL COMMENT '渠道流水号',
  store_id           VARCHAR(32)  NOT NULL,
  channel_id         VARCHAR(32)  DEFAULT NULL,
  pay_method         VARCHAR(16)  NOT NULL COMMENT 'SCAN / CARD / BALANCE',
  item_summary       VARCHAR(255) DEFAULT NULL COMMENT '商品摘要',
  original_amount    BIGINT       NOT NULL DEFAULT 0 COMMENT '原价，单位分',
  discount_amount    BIGINT       NOT NULL DEFAULT 0 COMMENT '优惠金额，单位分',
  receivable_amount  BIGINT       NOT NULL DEFAULT 0 COMMENT '应收，单位分',
  fee_amount         BIGINT       NOT NULL DEFAULT 0 COMMENT '手续费，单位分',
  paid_amount        BIGINT       NOT NULL DEFAULT 0 COMMENT '实收，单位分',
  status             VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SUCCESS / REFUNDED / CLOSED',
  member_id          VARCHAR(32)  DEFAULT NULL,
  member_level_name  VARCHAR(64)  DEFAULT NULL COMMENT '下单时会员等级名称快照',
  member_discount_rate INT          DEFAULT NULL COMMENT '下单时折扣率快照',
  cashier_id         VARCHAR(32)  NOT NULL COMMENT '收银员',
  shift_id           VARCHAR(32)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_orders_no (tenant_id, order_no),
  KEY idx_orders_store_time (tenant_id, store_id, created_at),
  KEY idx_orders_shift (tenant_id, shift_id),
  KEY idx_orders_member (tenant_id, member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='交易订单（合并 store_order 与 transaction_ledger）';

CREATE TABLE IF NOT EXISTS order_items (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  order_id           VARCHAR(32)  NOT NULL,
  product_id         VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL COMMENT '下单时商品名快照',
  price              BIGINT       NOT NULL COMMENT '下单时单价快照，单位分',
  spec               VARCHAR(128) DEFAULT NULL COMMENT '规格快照',
  qty                INT          NOT NULL,
  amount             BIGINT       NOT NULL COMMENT '小计，单位分',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_order_items (tenant_id, order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单明细（名称与单价为快照）';

CREATE TABLE IF NOT EXISTS refunds (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  order_id           VARCHAR(32)  NOT NULL COMMENT '原订单',
  store_id           VARCHAR(32)  NOT NULL,
  amount             BIGINT       NOT NULL COMMENT '单位分',
  reason             VARCHAR(255) DEFAULT NULL,
  status             VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED / DONE',
  operator_id        VARCHAR(32)  NOT NULL,
  approver_id        VARCHAR(32)  DEFAULT NULL COMMENT '超额退款复核人',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_refunds_order (tenant_id, order_id),
  KEY idx_refunds_store (tenant_id, store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='退款单';

CREATE TABLE IF NOT EXISTS order_events (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  order_id           VARCHAR(32)  NOT NULL,
  event_type         VARCHAR(32)  NOT NULL COMMENT 'CALLBACK / STATUS_CHANGE / RETRY',
  status_code        VARCHAR(32)  DEFAULT NULL,
  description        VARCHAR(512) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_order_events (tenant_id, order_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='回调与状态日志';

-- ---- 5.4 分账与账户 ----

CREATE TABLE IF NOT EXISTS accounts (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  type               VARCHAR(24)  NOT NULL COMMENT 'MAIN / PROFIT / PLATFORM_FEE / STORE_SUB / SUB_MERCHANT',
  owner_id           VARCHAR(32)  DEFAULT NULL COMMENT '归属对象',
  balance            BIGINT       NOT NULL DEFAULT 0 COMMENT '余额，单位分，由 account_ledger 累加',
  parent_id          VARCHAR(32)  DEFAULT NULL COMMENT '上级账户',
  status             VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_accounts_owner (tenant_id, owner_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账户';

CREATE TABLE IF NOT EXISTS account_ledger (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  account_id         VARCHAR(32)  NOT NULL,
  direction          VARCHAR(8)   NOT NULL COMMENT 'IN / OUT',
  amount             BIGINT       NOT NULL COMMENT '单位分',
  balance_after      BIGINT       NOT NULL,
  biz_type           VARCHAR(24)  NOT NULL COMMENT 'SPLIT / REFUND_REVERSE / SETTLEMENT / TRANSFER',
  biz_no             VARCHAR(64)  DEFAULT NULL COMMENT '业务单号',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_account_ledger (tenant_id, account_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账户流水';

CREATE TABLE IF NOT EXISTS split_rules (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  status             VARCHAR(16)  NOT NULL DEFAULT 'DRAFT',
  effective_at       DATETIME(3)  DEFAULT NULL COMMENT '生效时间',
  created_by         VARCHAR(32)  NOT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_split_rules (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分账规则';

CREATE TABLE IF NOT EXISTS split_rule_items (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  rule_id            VARCHAR(32)  NOT NULL,
  receiver_type      VARCHAR(16)  NOT NULL COMMENT 'PLATFORM / HQ / STORE',
  ratio              INT          NOT NULL DEFAULT 0 COMMENT '比例，万分比整数',
  fixed_amount       BIGINT       NOT NULL DEFAULT 0 COMMENT '固定金额，单位分，与 ratio 二选一',
  account_id         VARCHAR(32)  DEFAULT NULL,
  priority           INT          NOT NULL DEFAULT 1,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_split_rule_items (tenant_id, rule_id, priority)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='规则明细（拆自 split_rule.receivers）';

CREATE TABLE IF NOT EXISTS split_records (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  order_id           VARCHAR(32)  NOT NULL,
  rule_id            VARCHAR(32)  DEFAULT NULL,
  rule_snapshot      JSON         DEFAULT NULL COMMENT '只读历史快照，不随规则变更',
  receiver_account_id VARCHAR(32)  NOT NULL,
  ratio              INT          NOT NULL DEFAULT 0 COMMENT '当时比例快照',
  amount             BIGINT       NOT NULL COMMENT '单位分',
  status             VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SUCCESS / FAILED',
  fail_reason        VARCHAR(255) DEFAULT NULL,
  retry_count        INT          NOT NULL DEFAULT 0,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_split_records (tenant_id, order_id),
  KEY idx_split_records_status (tenant_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分账记录（保存当时规则与比例快照）';

CREATE TABLE IF NOT EXISTS sub_merchants (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  platform_entity_id VARCHAR(32)  DEFAULT NULL COMMENT '所属平台主体',
  name               VARCHAR(128) NOT NULL,
  merchant_no        VARCHAR(64)  NOT NULL,
  status             VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
  apply_material     JSON         DEFAULT NULL COMMENT '进件资料',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_sub_merchants (tenant_id, merchant_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='子商户';

-- ---- 5.5 清结算与对账 ----

CREATE TABLE IF NOT EXISTS settlement_rules (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '规则名称',
  subject_type       VARCHAR(32)  NOT NULL DEFAULT 'CHAIN_STORE' COMMENT '主体类型 CHAIN_STORE/SUB_MERCHANT/HQ/CORPORATE',
  scope_type         VARCHAR(16)  NOT NULL DEFAULT 'ALL' COMMENT '适用对象范围 ALL/STORE/SUB_MERCHANT',
  scope_id           VARCHAR(32)  DEFAULT NULL COMMENT '指定门店/子商户ID（scope_type=ALL 时为NULL）',
  cycle              VARCHAR(8)   NOT NULL DEFAULT 'T1' COMMENT '结算周期 T0/T1/WEEKLY/MONTHLY',
  cutoff_time        TIME         DEFAULT NULL COMMENT '截止时间',
  trigger_mode       VARCHAR(16)  NOT NULL DEFAULT 'AUTO' COMMENT '触发方式 AUTO/MANUAL',
  trigger_expr       VARCHAR(32)  DEFAULT NULL COMMENT '执行时间描述 如 09:00 / 周一 10:00 / 手动触发',
  min_amount         BIGINT       NOT NULL DEFAULT 0 COMMENT '最低结算金额，单位分（未达门槛顺延下一期）',
  status             TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at         DATETIME(3)  DEFAULT NULL COMMENT '最后修改时间',
  updated_by         VARCHAR(32)  DEFAULT NULL COMMENT '最后修改人',
  scope_key          VARCHAR(64)  GENERATED ALWAYS AS (CONCAT(scope_type, ':', COALESCE(scope_id, ''))) STORED,
  PRIMARY KEY (id),
  UNIQUE KEY uk_rule_scope (tenant_id, subject_type, scope_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结算规则（可配置化，任务卡§14）';

CREATE TABLE IF NOT EXISTS settlement_batches (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  batch_no           VARCHAR(32)  NOT NULL,
  period_start       DATE         NOT NULL,
  period_end         DATE         NOT NULL,
  total_amount       BIGINT       NOT NULL DEFAULT 0 COMMENT '单位分',
  total_fee          BIGINT       NOT NULL DEFAULT 0 COMMENT '单位分',
  status             VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / CONFIRMED / PAID',
  confirmed_by       VARCHAR(32)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_settlement_batches (tenant_id, batch_no),
  KEY idx_settlement_batches (tenant_id, period_end)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结算批次';

CREATE TABLE IF NOT EXISTS settlement_items (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  batch_id           VARCHAR(32)  NOT NULL,
  account_id         VARCHAR(32)  DEFAULT NULL,
  store_id           VARCHAR(32)  DEFAULT NULL,
  due_amount         BIGINT       NOT NULL DEFAULT 0 COMMENT '应结金额，单位分',
  fee_amount         BIGINT       NOT NULL DEFAULT 0 COMMENT '手续费，单位分',
  split_amount       BIGINT       NOT NULL DEFAULT 0 COMMENT '分账金额，单位分',
  status             VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_settlement_items (tenant_id, batch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结算明细';

CREATE TABLE IF NOT EXISTS reconciliation_batches (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  stat_date          DATE         NOT NULL,
  channel_id         VARCHAR(32)  DEFAULT NULL,
  platform_amount    BIGINT       NOT NULL DEFAULT 0 COMMENT '平台总额，单位分',
  channel_amount     BIGINT       NOT NULL DEFAULT 0 COMMENT '渠道总额，单位分',
  diff_count         INT          NOT NULL DEFAULT 0,
  status             VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_recon_batches (tenant_id, stat_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对账批次';

CREATE TABLE IF NOT EXISTS reconciliation_diffs (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  batch_id           VARCHAR(32)  NOT NULL,
  order_no           VARCHAR(32)  DEFAULT NULL,
  diff_type          VARCHAR(16)  NOT NULL COMMENT 'LONG 长款 / SHORT 短款 / FEE 手续费差异',
  platform_amount    BIGINT       NOT NULL DEFAULT 0 COMMENT '单位分',
  channel_amount     BIGINT       NOT NULL DEFAULT 0 COMMENT '单位分',
  handle_status      VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
  handled_by         VARCHAR(32)  DEFAULT NULL,
  remark             VARCHAR(255) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_recon_diffs (tenant_id, batch_id, diff_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对账差异';

-- ---- 5.6 转账审批 ----

CREATE TABLE IF NOT EXISTS transfer_requests (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  request_no         VARCHAR(32)  NOT NULL,
  payee_name         VARCHAR(128) NOT NULL,
  payee_account      VARCHAR(64)  NOT NULL,
  biz_type           VARCHAR(32)  NOT NULL,
  amount             BIGINT       NOT NULL COMMENT '单位分',
  purpose            VARCHAR(255) DEFAULT NULL,
  from_account_id    VARCHAR(32)  NOT NULL COMMENT '付款账户外键',
  creator_id         VARCHAR(32)  NOT NULL,
  current_level      INT          NOT NULL DEFAULT 1,
  max_level          INT          NOT NULL DEFAULT 1 COMMENT '由金额查 sys_approval_group.amount_min 得出',
  status             VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED / PAID',
  receipt_no         VARCHAR(64)  DEFAULT NULL COMMENT '回执号',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_transfer_requests (tenant_id, request_no),
  KEY idx_transfer_requests (tenant_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='转账单';

CREATE TABLE IF NOT EXISTS transfer_approvals (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  request_id         VARCHAR(32)  NOT NULL,
  level              INT          NOT NULL COMMENT '第几级',
  approve_role       VARCHAR(64)  NOT NULL COMMENT '审批角色',
  approver_id        VARCHAR(32)  DEFAULT NULL,
  result             VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED',
  opinion            VARCHAR(255) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_transfer_approvals (tenant_id, request_id, level),
  KEY idx_transfer_approvals (tenant_id, approver_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审批记录';

CREATE TABLE IF NOT EXISTS approval_flows (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  status             VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / PUBLISHED',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审批链配置';

CREATE TABLE IF NOT EXISTS approval_flow_steps (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  flow_id            VARCHAR(32)  NOT NULL,
  level              INT          NOT NULL,
  approver_role      VARCHAR(64)  NOT NULL COMMENT '该级由谁审批',
  approver_scope     VARCHAR(64)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_approval_flow_steps (tenant_id, flow_id, level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='审批链步骤（拆自 flow_definition.steps）';

-- ---- 5.7 风控与开放平台 ----

CREATE TABLE IF NOT EXISTS risk_rules (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  scenario           VARCHAR(64)  NOT NULL COMMENT '适用场景',
  condition_threshold VARCHAR(255) NOT NULL COMMENT '条件阈值',
  alert_level        VARCHAR(16)  NOT NULL DEFAULT 'WARN',
  status             TINYINT      NOT NULL DEFAULT 1,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_risk_rules (tenant_id, scenario)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='风控规则';

CREATE TABLE IF NOT EXISTS risk_alerts (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  rule_id            VARCHAR(32)  DEFAULT NULL COMMENT '命中规则，外键指向 risk_rules',
  level              VARCHAR(16)  NOT NULL DEFAULT 'WARN',
  target_type        VARCHAR(32)  DEFAULT NULL COMMENT '对象类型',
  target_id          VARCHAR(32)  DEFAULT NULL,
  order_id           VARCHAR(32)  DEFAULT NULL COMMENT '关联订单',
  handle_status      VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
  handled_by         VARCHAR(32)  DEFAULT NULL,
  handled_at         DATETIME(3)  DEFAULT NULL,
  detail             VARCHAR(512) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_risk_alerts (tenant_id, created_at),
  KEY idx_risk_alerts_order (tenant_id, order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='风险预警';

CREATE TABLE IF NOT EXISTS risk_lists (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  list_type          VARCHAR(8)   NOT NULL COMMENT 'BLACK / WHITE',
  object_type        VARCHAR(32)  NOT NULL,
  object_value       VARCHAR(128) NOT NULL,
  reason             VARCHAR(255) DEFAULT NULL,
  expire_at          DATETIME(3)  DEFAULT NULL COMMENT '有效期',
  created_by         VARCHAR(32)  NOT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_risk_lists (tenant_id, list_type, object_value)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='黑白名单';

CREATE TABLE IF NOT EXISTS open_apps (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  app_key            VARCHAR(64)  NOT NULL,
  app_secret_hash    VARCHAR(128) NOT NULL COMMENT '禁止明文',
  status             TINYINT      NOT NULL DEFAULT 1,
  last_used_at       DATETIME(3)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_open_apps_key (app_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='开放平台应用';

CREATE TABLE IF NOT EXISTS api_keys (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  app_id             VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  key_prefix         VARCHAR(16)  NOT NULL,
  key_hash           VARCHAR(128) NOT NULL,
  status             TINYINT      NOT NULL DEFAULT 1,
  last_used_at       DATETIME(3)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_api_keys (tenant_id, app_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='开发者密钥';

CREATE TABLE IF NOT EXISTS webhook_endpoints (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  app_id             VARCHAR(32)  NOT NULL,
  url                VARCHAR(255) NOT NULL COMMENT '接收地址',
  signing_secret     VARCHAR(128) NOT NULL COMMENT '签名密钥',
  subscribed_events  VARCHAR(255) DEFAULT NULL COMMENT '订阅事件',
  status             TINYINT      NOT NULL DEFAULT 1,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_webhook_endpoints (tenant_id, app_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='回调地址';

CREATE TABLE IF NOT EXISTS api_call_logs (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  api_key_id         VARCHAR(32)  DEFAULT NULL COMMENT '使用的密钥',
  endpoint           VARCHAR(255) NOT NULL,
  status_code        INT          NOT NULL,
  cost_ms            INT          NOT NULL DEFAULT 0,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_api_call_logs (tenant_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='接口调用日志';

-- ---- 5.8 其他 ----

CREATE TABLE IF NOT EXISTS export_tasks (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  file_name          VARCHAR(128) NOT NULL,
  file_url           VARCHAR(255) DEFAULT NULL,
  biz_type           VARCHAR(32)  NOT NULL,
  status             VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SUCCESS / FAILED',
  row_count          INT          NOT NULL DEFAULT 0,
  operator_id        VARCHAR(32)  NOT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_export_tasks (tenant_id, operator_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='导出任务';

-- ---- 5.9 门店闭环必需（清单未列） ----

CREATE TABLE IF NOT EXISTS payments (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  order_id           VARCHAR(32)  NOT NULL,
  pay_method         VARCHAR(16)  NOT NULL COMMENT 'SCAN / CARD / BALANCE',
  amount             BIGINT       NOT NULL COMMENT '单位分',
  status             VARCHAR(16)  NOT NULL COMMENT 'PENDING / SUCCESS / FAILED / REFUNDED',
  channel_id         VARCHAR(32)  DEFAULT NULL,
  idempotency_key    VARCHAR(128) NOT NULL COMMENT '幂等号，重复请求返回首次结果',
  paid_at            DATETIME(3)  DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_payments_idem (tenant_id, idempotency_key),
  KEY idx_payments_order (tenant_id, order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='支付流水（门店收银闭环落库点）';

CREATE TABLE IF NOT EXISTS shifts (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  store_id           VARCHAR(32)  NOT NULL,
  cashier_id         VARCHAR(32)  NOT NULL COMMENT '当班收银员',
  start_at           DATETIME(3)  NOT NULL,
  end_at             DATETIME(3)  DEFAULT NULL,
  order_count        INT          NOT NULL DEFAULT 0 COMMENT '当班订单数（交班时快照）',
  received_amount    BIGINT       NOT NULL DEFAULT 0 COMMENT '当班实收：SUCCESS 订单金额合计（交班时快照），分',
  refund_amount      BIGINT       NOT NULL DEFAULT 0 COMMENT '当班退款：REFUNDED 订单金额合计（交班时快照），分',
  counted_amount     BIGINT       DEFAULT NULL COMMENT '实点金额（交班时填写），分',
  difference_amount  BIGINT       DEFAULT NULL COMMENT '差异 = 实点金额 -（实收 - 退款），分',
  status             VARCHAR(16)  NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN 当班中 / CLOSED 已交班',
  confirmed_by       VARCHAR(32)  DEFAULT NULL COMMENT '确认交班人（当班收银员本人）',
  confirmed_at       DATETIME(3)  DEFAULT NULL COMMENT '交班确认时间',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_shifts_store_time (tenant_id, store_id, start_at),
  KEY idx_shifts_store_status (tenant_id, store_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='班次与交班记录（每店同时最多一个 OPEN 班次，由业务事务保证）';

CREATE TABLE IF NOT EXISTS report_daily_summaries (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  store_id           VARCHAR(32)  NOT NULL,
  stat_date          DATE         NOT NULL,
  order_count        INT          NOT NULL DEFAULT 0,
  amount             BIGINT       NOT NULL DEFAULT 0 COMMENT '单位分',
  refund_amount      BIGINT       NOT NULL DEFAULT 0 COMMENT '单位分',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_report_daily_summaries (tenant_id, store_id, stat_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='经营日报汇总（预聚合缓存，实时汇总为准，允许重算）';

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================
-- 落地备注
-- ============================================================
-- 1. 所有业务表必须带 tenant_id；MyBatis-Plus TenantLineInnerInterceptor 统一注入。
--    仅 sys_permission / sys_sod_constraint / sys_role_permission / sys_approval_group_member
--    为系统级或关联表，无需 tenant_id，需加入租户拦截器忽略列表；
--    audit_log 与 sys_* 内置表按需加入忽略列表。
-- 2. 数据范围条件由 DataPermissionInterceptor 依据 sys_user_role.scope_type/scope_ids 追加，
--    STORE 范围时直接取 sys_user.store_id。
-- 3. 审批级 max_level 由金额查 sys_approval_group.amount_min 得出；
--    current_level 只允许对应组成员操作（R2），SoD 由 approval_step CHECK 保证（R1）。
-- 4. 额度规则：店长单笔退款 ≤ 50000 分直退，超过走 refund:approve；
--    会员充值单笔 ≤ 100000 分；误充走原单冲正，不直接改余额。
-- 5. 授权接口须先查 sys_sod_constraint，命中互斥则拒绝并记审计（deny_code=20005）。
-- 6. 交班规则（v1.3）：仅当班收银员本人可确认交班（shifts.cashier_id = 当前用户且 OPEN）；
--    店员/店长都可被设为当班收银员；非当班时的店长只读交班记录（即使持有权限点，
--    业务层按 cashier_id 判定也确认不了别人的班次）。
--    交班后该班次置 CLOSED，写快照；当班清空，待店长在「本店店员」重新指定当班收银员开新班次（插入新的 OPEN 行）。
-- 7. 本店流水（v1.3）：flow:view / flow:detail:view 仅 STORE_MANAGER，STORE_CLERK 无。
-- 8. 设备（v1.3）：店长持 device:info:update，可登记本店设备、切换 ONLINE/OFFLINE；店员只读 device:view。
-- 9. 今日售罄（v1.3）：全店口径——UPDATE stores SET sold_out_date = CURDATE() / NULL；
--    store_product_soldout 预留按商品口径，当前不写入。
-- 10. 账号（v1.3）：STORE 端 sys_user.username = 手机号；store_members.in_store_role 与
--     sys_user_role.role_id 同事务同步维护；在岗 = 该店存在 status='OPEN' 且 cashier_id=user_id 的班次。
-- 11. 会员（v1.3）：members 按 (tenant_id, phone) 唯一；level_id 关联 member_levels；
--     member_wallet_transactions.idempotency_key 必填（如 RECHARGE:订单号、CONSUME:order_id、REFUND:退款单ID）。
-- 12. 订单与退款（v1.3）：orders.status 用 PENDING/SUCCESS/REFUNDED/CLOSED；
--     全额退款时 refunds 插入/更新为 DONE，同时 orders.status=REFUNDED（原单仍保留 paid_amount 供对账）。
-- 13. 注意：按门店终端实际页面规则，STORE_MANAGER 额外持有 member:info:delete /
--     member:level:discount:edit（可删除会员、修改等级折扣）；商品上下架 product:info:publish 仍仅后台。
-- 14. JWT 只带 user_id / tenant_id / portal / perm_version，权限点由服务端按版本加载。
