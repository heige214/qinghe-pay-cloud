-- 青禾支付云 · 权限模型表结构初稿
-- MySQL 8.0 / InnoDB / utf8mb4
-- 版本 v1.2 · 业务表设计核对报告 K1/K2 落地版 · 2026-12-16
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
  username      VARCHAR(64)  NOT NULL COMMENT '登录账号',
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
  in_store_role      VARCHAR(16)  NOT NULL DEFAULT 'CLERK' COMMENT 'MANAGER / CLERK',
  on_duty            TINYINT      NOT NULL DEFAULT 0 COMMENT '是否在岗',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_store_members (tenant_id, store_id, user_id),
  KEY idx_store_members_user (tenant_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门店成员（员工与门店绑定）';

CREATE TABLE IF NOT EXISTS terminals (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  store_id           VARCHAR(32)  NOT NULL,
  type               VARCHAR(16)  NOT NULL COMMENT 'POS / QRCODE / TABLET',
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
  username           VARCHAR(64)  NOT NULL,
  login_method       VARCHAR(16)  NOT NULL DEFAULT 'PASSWORD' COMMENT 'PASSWORD / CODE / FACE',
  login_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  ip                 VARCHAR(64)  DEFAULT NULL,
  result             VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS / FAIL / ABNORMAL',
  user_agent         VARCHAR(255) DEFAULT NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_login_logs (tenant_id, login_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='登录日志';

-- ---- 5.2 商品与会员 ----

CREATE TABLE IF NOT EXISTS products (
  id            VARCHAR(32)  NOT NULL,
  tenant_id     VARCHAR(32)  NOT NULL,
  name               VARCHAR(64)  NOT NULL,
  category           VARCHAR(32)  DEFAULT NULL,
  price              BIGINT       NOT NULL COMMENT '售价，单位分',
  spec               VARCHAR(128) DEFAULT NULL COMMENT '规格',
  image_url          VARCHAR(255) DEFAULT NULL,
  status             VARCHAR(16)  NOT NULL DEFAULT 'ON' COMMENT 'ON / OFF 上下架',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_products_category (tenant_id, category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品（适用门店见 product_stores）';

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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='今日售罄';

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
  KEY idx_orders_shift (tenant_id, shift_id)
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
  biz_type           VARCHAR(32)  NOT NULL DEFAULT 'ALL' COMMENT '适用业务类型：ALL 或 orders.pay_method（F15）',
  subject_scope      VARCHAR(64)  NOT NULL DEFAULT 'ALL' COMMENT '适用主体范围：ALL / TENANT:<tenantId> / STORE:<storeId>（F15）',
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
  cycle              VARCHAR(8)   NOT NULL DEFAULT 'T1' COMMENT 'T0 / T1',
  cutoff_time        TIME         DEFAULT NULL COMMENT '截止时间',
  min_amount         BIGINT       NOT NULL DEFAULT 0 COMMENT '最低结算金额，单位分',
  status             TINYINT      NOT NULL DEFAULT 1,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_settlement_rules (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结算规则';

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
  paid_at            DATETIME(3)  DEFAULT NULL COMMENT '实际出账时间（PAID 时写入；历史空值按 createdAt 兼容）',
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
  decided_at         DATETIME(3)  DEFAULT NULL COMMENT '审批通过/驳回真实处理时间（历史空值按 createdAt 兼容）',
  updated_at         DATETIME(3)  DEFAULT NULL COMMENT '审批记录最近更新时间',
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
  order_count        INT          NOT NULL DEFAULT 0,
  total_amount       BIGINT       NOT NULL DEFAULT 0 COMMENT '当班汇总，单位分',
  status             VARCHAR(16)  NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN / CLOSED',
  closed_by          VARCHAR(32)  DEFAULT NULL COMMENT '确认交班的店长',
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_shifts_store_time (tenant_id, store_id, start_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='班次与日结（交接班模块落库点）';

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

-- ============================================================
-- 7. 初始化数据（INSERT IGNORE 保证脚本可重复执行，MySQL 8.0 无弃用警告）
-- ============================================================

INSERT IGNORE INTO sys_tenant (id, name) VALUES ('T001', '青禾茶饮集团');

INSERT IGNORE INTO sys_role (id, tenant_id, name, portal, is_builtin, description) VALUES
  ('SUPER_ADMIN',             'SYSTEM', '超级管理员',     'ADMIN', 1, '员工账号、角色权限、系统设置及全部业务模块'),
  ('FINANCE_DIRECTOR',        'SYSTEM', '财务总监',       'ADMIN', 1, '清结算、对账、退款、转账审批、报表；默认审批组L2'),
  ('CFO',                     'SYSTEM', '首席财务官',     'ADMIN', 1, '转账终审；默认审批组L3'),
  ('FINANCE_SPECIALIST',      'SYSTEM', '财务专员',       'ADMIN', 1, '发起转账单和退款、对账、导出对账单'),
  ('DEPT_SUPERVISOR',         'SYSTEM', '主管',           'ADMIN', 1, '复核；默认审批组L1'),
  ('APPROVER',                'SYSTEM', '审批人',         'ADMIN', 1, '审批流转到本级的转账单，按审批组级别判定'),
  ('OPERATIONS_MANAGER',      'SYSTEM', '运营经理',       'ADMIN', 1, '交易查询、门店与终端、渠道查看、商品、会员等级折扣'),
  ('RISK_SPECIALIST',         'SYSTEM', '风控专员',       'ADMIN', 1, '风控规则、预警确认、黑白名单；交易数据只读'),
  ('PLATFORM_MERCHANT_ADMIN', 'SYSTEM', '平台商户管理员', 'ADMIN', 1, '子商户、分账规则、结算'),
  ('VIEWER',                  'SYSTEM', '查看者',         'ADMIN', 0, '可自定义，指定模块只读；导出需单独授权'),
  ('STORE_MANAGER',           'SYSTEM', '门店店长',       'STORE', 1, '收银、限额退款、本店流水、会员充值、交班日结、本店店员、设备、今日售罄'),
  ('STORE_CLERK',             'SYSTEM', '门店店员',       'STORE', 1, '收银、当日流水、会员查询与新建充值、查看当班汇总');

INSERT IGNORE INTO sys_permission (id, module, name, is_fund, is_sensitive, description) VALUES
  ('org:user:create',              '组织与系统', '创建员工账号',       0, 1, '仅超级管理员'),
  ('org:user:disable',             '组织与系统', '停用员工账号',       0, 1, ''),
  ('org:role:grant',               '组织与系统', '授予角色',           0, 1, '兼任两端授权入口'),
  ('org:system:config',            '组织与系统', '系统设置',           0, 1, ''),
  ('staff:account:create',         '本店店员',   '开门店店员账号',     0, 1, '仅店长，限本店'),
  ('staff:account:disable',        '本店店员',   '停用离职店员',       0, 1, ''),
  ('staff:duty:assign',            '本店店员',   '设为当班收银员',     0, 0, ''),
  ('transfer:initiate',            '转账',       '发起转账单',         1, 0, ''),
  ('transfer:approve',             '转账',       '审批转账单',         1, 0, ''),
  ('refund:initiate',              '退款',       '发起退款',           1, 0, '财务总监/财务专员/店长'),
  ('refund:approve',               '退款',       '复核超额退款',       1, 0, '单笔超过500元时必走'),
  ('approval:step:operate',        '审批',       '操作当前审批级',     0, 0, '状态机二次判定'),
  ('settle:run',                   '清结算',     '结算与代发',         1, 0, '补齐初版遗漏的资金动作'),
  ('settle:reconcile',             '清结算',     '对账',               0, 0, ''),
  ('settle:report',                '清结算',     '结算报表',           0, 0, ''),
  ('split:rule:edit',              '分账',       '修改分账规则',       1, 0, ''),
  ('split:rule:view',              '分账',       '查看分账规则',       0, 0, ''),
  ('member:info:create',           '会员',       '新建会员',           0, 0, ''),
  ('member:info:delete',           '会员',       '删除会员',           0, 0, '店长无此权限'),
  ('member:level:discount:edit',   '会员',       '改等级与折扣',       0, 0, '运营经理有，店长无'),
  ('member:balance:recharge',      '会员',       '储值充值',           1, 0, '单笔上限1000元'),
  ('product:info:edit',            '商品',       '编辑商品',           0, 0, ''),
  ('product:info:publish',         '商品',       '商品上下架',         0, 0, '店长无此权限'),
  ('product:soldout:toggle',       '商品',       '本店今日售罄',       0, 0, '仅店长，限本店'),
  ('channel:view',                 '渠道',       '查看渠道配置',       0, 0, ''),
  ('channel:fee:edit',             '渠道',       '修改费率与通道参数', 1, 0, '涉及资金参数，独立授权'),
  ('risk:rule:edit',               '风控',       '风控规则',           0, 0, ''),
  ('risk:alert:ack',               '风控',       '预警确认',           0, 0, '只标记告警，不动资金'),
  ('risk:account:freeze',          '风控',       '冻结与拦截',         1, 0, '需单独授权并强制审计'),
  ('cashier:order:create',         '收银',       '点单开单',           0, 0, ''),
  ('flow:view',                    '本店流水',   '查看流水',           0, 0, ''),
  ('flow:detail:view',             '本店流水',   '查看订单详情',       0, 0, ''),
  ('shift:summary:view',           '交接班',     '查看当班汇总',       0, 0, ''),
  ('shift:close:confirm',          '交接班',     '确认交班',           0, 0, '仅店长'),
  ('device:view',                  '终端设备',   '查看设备',           0, 0, '只读'),
  ('report:view',                  '报表',       '查看报表',           0, 0, ''),
  ('report:export',                '报表',       '导出',               0, 0, '独立授权，受数据范围约束'),
  ('audit:log:view',               '审计',       '查看审计日志',       0, 0, ''),
  ('store:info:list',               '后台门店',   '查看门店档案',       0, 0, '数据范围收敛'),
  ('store:info:edit',               '后台门店',   '新建/编辑门店',     0, 1, ''),
  ('store:current:view',            '门店',       '查看当前门店',       0, 0, '门店终端'),
  ('product:info:view',             '商品',       '查看商品',           0, 0, ''),
  ('member:info:view',              '会员',       '查看会员',           0, 0, ''),
  ('member:record:view',            '会员',       '查看储值消费记录',   0, 0, ''),
  ('staff:account:list',            '本店店员',   '查看本店店员',       0, 0, ''),
  ('staff:account:update',          '本店店员',   '编辑本店店员',       0, 1, ''),
  ('device:info:update',            '终端设备',   '变更设备状态',       0, 1, '店长无此权限'),
  ('risk:event:view',               '风控',       '查看风控事件',       0, 0, ''),
  ('system:dict:view',              '组织与系统', '查看数据字典',       0, 0, ''),
  ('flow:definition:view',          '业务流程',   '查看流程定义',       0, 0, ''),
  ('flow:definition:edit',          '业务流程',   '编辑流程定义',       0, 1, ''),
  ('open:app:view',                 '开放平台',   '查看应用',           0, 0, ''),
  ('open:app:create',               '开放平台',   '创建应用',           0, 1, ''),
  ('open:key:rotate',               '开放平台',   '轮换密钥',           0, 1, '强制审计'),
  ('org:user:list',                 '组织与系统', '查看员工账号',       0, 0, '仅超级管理员'),
  ('org:user:update',               '组织与系统', '编辑员工账号',       0, 1, 'perm_version 自增'),
  ('org:approval:manage',           '组织与系统', '配置审批组',         0, 1, 'R2 依据'),
  ('transaction:order:view',        '交易',       '查看交易流水',       0, 0, ''),
  ('transaction:order:detail',      '交易',       '查看交易详情',       0, 0, ''),
  ('transfer:view',                 '转账',       '查看转账单',         0, 0, ''),
  ('org:store:member:view', '组织与系统', '查看门店成员', 0, 0, ''),
  ('org:store:member:edit', '组织与系统', '编辑门店成员', 0, 1, ''),
  ('system:invoice:view', '组织与系统', '查看开票设置', 0, 0, ''),
  ('system:invoice:edit', '组织与系统', '编辑开票设置', 0, 1, ''),
  ('system:notification:view', '组织与系统', '查看通知模板', 0, 0, ''),
  ('system:notification:edit', '组织与系统', '编辑通知模板', 0, 1, ''),
  ('system:compliance:view', '组织与系统', '查看合规资料', 0, 0, ''),
  ('system:compliance:edit', '组织与系统', '上传合规资料', 0, 1, ''),
  ('system:login:log:view', '组织与系统', '查看登录日志', 0, 0, ''),
  ('product:store:view', '商品', '查看商品适用门店', 0, 0, ''),
  ('product:store:edit', '商品', '编辑商品适用门店', 0, 1, ''),
  ('product:soldout:view', '商品', '查看今日售罄', 0, 0, ''),
  ('member:level:view', '会员', '查看会员等级', 0, 0, ''),
  ('channel:route:view', '渠道', '查看路由策略', 0, 0, ''),
  ('channel:route:edit', '渠道', '编辑路由策略', 0, 1, ''),
  ('channel:log:view', '渠道', '查看渠道日志', 0, 0, ''),
  ('refund:view', '退款', '查看退款单', 0, 0, ''),
  ('order:event:view', '交易', '查看订单事件', 0, 0, ''),
  ('account:view', '分账', '查看账户', 0, 0, ''),
  ('account:edit', '分账', '编辑账户', 1, 1, '资金类，强制审计'),
  ('account:ledger:view', '分账', '查看账户流水', 0, 0, ''),
  ('split:record:view', '分账', '查看分账记录', 0, 0, ''),
  ('sub:merchant:view', '分账', '查看子商户', 0, 0, ''),
  ('sub:merchant:edit', '分账', '编辑子商户', 0, 1, ''),
  ('settle:rule:view', '清结算', '查看结算规则', 0, 0, ''),
  ('settle:rule:edit', '清结算', '编辑结算规则', 0, 1, ''),
  ('settle:batch:view', '清结算', '查看结算批次', 0, 0, ''),
  ('settle:batch:run', '清结算', '生成结算批次', 1, 0, '资金类'),
  ('settle:item:view', '清结算', '查看结算明细', 0, 0, ''),
  ('reconcile:batch:view', '清结算', '查看对账批次', 0, 0, ''),
  ('reconcile:batch:create', '清结算', '发起对账', 0, 0, ''),
  ('reconcile:diff:view', '清结算', '查看对账差异', 0, 0, ''),
  ('reconcile:diff:handle', '清结算', '处理对账差异', 0, 1, ''),
  ('transfer:approval:view', '转账', '查看审批记录', 0, 0, ''),
  ('risk:list:view', '风控', '查看黑白名单', 0, 0, ''),
  ('risk:list:edit', '风控', '编辑黑白名单', 0, 1, ''),
  ('open:key:create', '开放平台', '创建密钥', 0, 1, ''),
  ('open:webhook:view', '开放平台', '查看回调地址', 0, 0, ''),
  ('open:webhook:edit', '开放平台', '编辑回调地址', 0, 1, ''),
  ('open:call:log:view', '开放平台', '查看调用日志', 0, 0, '');

-- 资金类与授权类权限点批量授予超级管理员（示例，实际由初始化脚本全量授予）
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT 'SUPER_ADMIN', id FROM sys_permission;

-- 门店店员：最小权限集
INSERT IGNORE INTO sys_role_permission (role_id, permission_id) VALUES
  ('STORE_CLERK', 'cashier:order:create'),
  ('STORE_CLERK', 'flow:view'),
  ('STORE_CLERK', 'flow:detail:view'),
  ('STORE_CLERK', 'member:info:create'),
  ('STORE_CLERK', 'member:balance:recharge'),
  ('STORE_CLERK', 'shift:summary:view'),
  ('STORE_CLERK', 'device:view'),
  ('STORE_CLERK', 'member:info:view'),
  ('STORE_CLERK', 'member:record:view'),
  ('STORE_CLERK', 'product:info:view'),
  ('STORE_CLERK', 'store:current:view');

-- 门店店长：店员权限 + 店长专属
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT 'STORE_MANAGER', permission_id FROM sys_role_permission WHERE role_id='STORE_CLERK';
INSERT IGNORE INTO sys_role_permission (role_id, permission_id) VALUES
  ('STORE_MANAGER', 'refund:initiate'),
  ('STORE_MANAGER', 'product:soldout:toggle'),
  ('STORE_MANAGER', 'shift:close:confirm'),
  ('STORE_MANAGER', 'staff:account:create'),
  ('STORE_MANAGER', 'staff:account:disable'),
  ('STORE_MANAGER', 'staff:duty:assign'),
  ('STORE_MANAGER', 'staff:account:list'),
  ('STORE_MANAGER', 'staff:account:update');
-- 注意：R7 店长退款限 ¥500，由业务规则层按金额判定，不靠权限点表达
-- 注意：按规则文字「不能删除会员」「不能改会员折扣」「不能上下架商品」，
--       店长不授予 member:info:delete / member:level:discount:edit / product:info:publish。

-- 职责分离互斥约束
INSERT IGNORE INTO sys_sod_constraint (id, permission_a, permission_b, scope_note) VALUES
  ('SOD01', 'transfer:initiate', 'transfer:approve', '同一单据发起与审批互斥，按实例判定'),
  ('SOD02', 'refund:initiate',   'refund:approve',   '同一单据发起与复核互斥'),
  ('SOD03', 'risk:rule:edit',    'settle:run',       '风控不能动钱'),
  ('SOD04', 'risk:alert:ack',    'settle:run',       '预警确认与资金动作隔离'),
  ('SOD05', 'org:user:create',   'settle:run',       '管钱的角色改不了员工权限'),
  ('SOD06', 'org:role:grant',    'settle:run',       '管钱的角色改不了角色授权');

-- 审批组：L1 主管复核 / L2 财务总监 / L3 CFO 终审，amount_min 单位分
INSERT IGNORE INTO sys_approval_group (id, tenant_id, level, name, amount_min) VALUES
  ('AG_L1', 'T001', 1, '主管复核',   0),
  ('AG_L2', 'T001', 2, '财务总监',   10000000),
  ('AG_L3', 'T001', 3, 'CFO 终审',  50000000);

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================
-- 落地备注
-- ============================================================
-- 1. 所有业务表必须带 tenant_id；MyBatis-Plus TenantLineInnerInterceptor 统一注入。
--    已在本机 MySQL 8.0.37 实跑验证：业务表全部带 tenant_id；仅 sys_permission / sys_sod_constraint /
--    sys_role_permission / sys_approval_group_member 为系统级或关联表，无需 tenant_id，
--    需加入租户拦截器忽略列表；audit_log 与 sys_* 内置表按需加入忽略列表。
-- 2. 数据范围条件由 DataPermissionInterceptor 依据 sys_user_role.scope_type/scope_ids 追加，
--    STORE 范围时直接取 sys_user.store_id。
-- 3. 审批级 max_level 由金额查 sys_approval_group.amount_min 得出；
--    current_level 只允许对应组成员操作（R2），SoD 由 approval_step CHECK 保证（R1）。
-- 4. 额度规则：店长单笔退款 ≤ 50000 分直退，超过走 refund:approve；
--    会员充值单笔 ≤ 100000 分；误充走原单冲正，不直接改余额。
-- 5. 授权接口须先查 sys_sod_constraint，命中互斥则拒绝并记审计（deny_code=20005）。
-- 7. 契约 openapi.yaml v1.2.0 使用的权限点均已在 sys_permission seed 中；
--    另有规则层权限点保留（如 refund:approve、risk:alert:ack）。
-- 8. v1.2 口径：业务表统一复数；rule_snapshot 为只读历史快照，不随规则变更；
--    report_daily_summaries 为预聚合缓存，实时汇总为准，允许重算覆盖；
--    demo_bookings 暂不建（与「预约演示已作废」决策冲突，见核对报告 4.4）。
-- 9. JWT 只带 user_id / tenant_id / portal / perm_version，权限点由服务端按版本加载。

-- ============================================================
-- 10. 运行兼容层（v1.2.1 · 2026-12-17）
-- 说明：Java 后端由单店版迁移到 v1.2 时，为兼容既有业务 Service 的查询字段，
--       在下列表追加兼容列。它们是 v1.2 主设计的运行适配，不替代 product_stores /
--       store_product_soldout / shifts.status 等规范列。后续应改造 Service 直接
--       使用 v1.2 列后移除本节。
-- ============================================================
DROP PROCEDURE IF EXISTS qh_add_compat_col;
DELIMITER $$
CREATE PROCEDURE qh_add_compat_col(IN tbl VARCHAR(64), IN col VARCHAR(64), IN ddl TEXT)
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = tbl AND column_name = col) THEN
    SET @sql = CONCAT('ALTER TABLE `', tbl, '` ADD COLUMN ', ddl);
    PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;
CALL qh_add_compat_col('products','store_id',"store_id VARCHAR(32) NULL COMMENT '兼容列：主归属门店' AFTER tenant_id");
CALL qh_add_compat_col('products','color',"color VARCHAR(16) DEFAULT '#cfe0c3' COMMENT '兼容列：前端色块'");
CALL qh_add_compat_col('products','status_code',"status_code INT DEFAULT 1 COMMENT '兼容列：1上架0下架'");
CALL qh_add_compat_col('products','sold_out',"sold_out INT DEFAULT 0 COMMENT '兼容列：售罄'");
CALL qh_add_compat_col('products','sort_no',"sort_no INT DEFAULT 0 COMMENT '兼容列：排序'");
CALL qh_add_compat_col('stores','sold_out_date',"sold_out_date DATE NULL COMMENT '兼容列：今日售罄日期'");
CALL qh_add_compat_col('shifts','legacy_status',"legacy_status VARCHAR(16) DEFAULT 'active' COMMENT '兼容列：active/closed'");
CALL qh_add_compat_col('shifts','refund_amount',"refund_amount BIGINT DEFAULT 0 COMMENT '兼容列：退款额'");
CALL qh_add_compat_col('shifts','counted_amount',"counted_amount BIGINT DEFAULT NULL COMMENT '兼容列：实点金额'");
CALL qh_add_compat_col('shifts','difference_amount',"difference_amount BIGINT DEFAULT NULL COMMENT '兼容列：差异'");
CALL qh_add_compat_col('shifts','confirmed_at',"confirmed_at DATETIME(3) NULL COMMENT '兼容列：确认时间'");
DROP PROCEDURE IF EXISTS qh_add_compat_col;
