# 青禾支付云 · RBAC 权限模型与落地说明

> 版本 v2.3 · 2026-12-21 · 口径已统一（整合历次边界调整，数据取自运行库实测；含 04 账户与分账、05 清结算及规则可配置化增量授权）
> 依据：运行库 `qinghe_pay_cloud`（MySQL 8.0.37）、`docs/权限表结构.sql` **v1.3 定稿**、`docs/openapi.yaml` v1.3.3、`权限模型设计.md`、后端 Java 源码、越权用例实测
> 用途：一文档讲清「有哪些角色 / 谁能看到什么 / 边界在哪 / 代码怎么实现 / 怎么验证」

---

## 一、模型定位：RBAC + 数据域 + 业务规则

这套模型**不是纯 RBAC**。四层边界由三种机制共同承载，避免"角色爆炸"（不为"华北区运营经理""只看交易的查看者"造几十个角色）。

| 维度 | 承载内容 | 存储 |
|---|---|---|
| RBAC 功能权限 | 角色 → 权限点；决定菜单、按钮、接口 | `sys_role` / `sys_permission` / `sys_role_permission` |
| 数据域（ABAC 思路） | 全集团 / 区域 / 平台主体 / 本门店 / 本收银员 | `sys_user_role.scope_type` / `scope_ids` + 业务层 `cashier_id` 过滤 |
| 业务规则层 | 职责分离、审批链状态机、额度阈值 | `approval_instance` / `approval_step` / `sys_sod_constraint` + 策略判断 |

**多角色**：User ↔ Role 多对多，角色带 `portal` 属性。兼任两端 = 超管额外授予另一 portal 的角色，不新增"双端角色"。权限点是所有角色的**并集**，但四层校验是 **AND**——即使超管拥有全部 101 个权限点，仍受端隔离和业务规则约束。

**实时数据规模（运行库实测，2026-12-22 更新）**：12 角色 / 101 权限点 / **257** 角色授权 / 12 用户 / 12 用户角色授权 / 6 SoD 互斥 / 3 审批组。
> 12-21 增量（04 账户与分账）：权限点 100→101（新增 `split:compensation:operate`）；授权 247→250（+3：`PLATFORM_MERCHANT_ADMIN:account:edit` D-1、`FINANCE_DIRECTOR`/`SUPER_ADMIN` 补偿权限 D-2）。增量脚本 `backend/sql/seed-incremental-account-20261221.sql`，已在运行库执行。历史行（12-17 实测 246）为当时快照，不再改写。
> 12-21 增量（05 清结算）：权限点数不变（101）；授权 250→252（+2：`FINANCE_SPECIALIST` 补 `reconcile:diff:handle` 核销 + `settle:rule:view` 规则对照表，D-1）。增量脚本 `backend/sql/seed-incremental-settlement-20261221.sql`，已在运行库执行。
> 12-21 增量（05 规则可配置化，任务卡 §14）：权限点数不变（101）；授权 252→255（+3：`FINANCE_DIRECTOR` 补 `settle:rule:edit` 编辑权、`PLATFORM_MERCHANT_ADMIN` 补 `settle:rule:view` + `settle:rule:edit` 本主体配置权，范围由后端 `OUT_OF_SCOPE`(20004) 校验）。已同步 seed 两副本并在运行库执行。
>
> 12-22 增量（06 转账付款 D-1，任务卡 §五）：权限点数不变（101）；授权 255→**256**（+1：`DEPT_SUPERVISOR` 补 `transfer:approve` 一级主管复核审批权，保留三级审批链；R1/SOD01 仍禁止自审）。已同步 seed 两副本 + 增量脚本 `seed-incremental-transfer-20261222.sql` 并在运行库执行。
>
> 12-22 增量（复验新 P1 闭环）：权限点数不变（101）；授权 256→**257**（+1：`DEPT_SUPERVISOR` 补 `transfer:view`——主管原仅有 `approve` 无 `view`，菜单 `permission: transfer:view` 隐藏入口且页面 `load()` 调 overview/list 失败，无法完成前端审批闭环；补齐后与 CFO/财务总监对称）。已同步 seed 两副本 + 增量脚本并在运行库执行。

---

## 二、角色清单（12 个，均真实存在于 `sys_role`）

### 2.1 后台端 ADMIN（10 个）

| 角色编码 | 名称 | 权限点数 | 定位 |
|---|---|---:|---|
| `SUPER_ADMIN` | 超级管理员 | 100 | 全部权限点；员工账号、角色权限、系统设置 |
| `FINANCE_DIRECTOR` | 财务总监 | 23 | 清结算/对账/退款审批/转账审批/报表；默认审批组 L2 |
| `CFO` | 首席财务官 | 10 | 转账终审、退款复核；默认审批组 L3 |
| `FINANCE_SPECIALIST` | 财务专员 | 12 | 发起转账与退款、对账、导出 |
| `DEPT_SUPERVISOR` | 主管 | 8 | 复核；默认审批组 L1；区域数据范围 |
| `APPROVER` | 审批人 | 5 | 审批流转到本级的转账单 |
| `OPERATIONS_MANAGER` | 运营经理 | 21 | 交易查询、门店终端、渠道查看、商品与会员等级折扣 |
| `RISK_SPECIALIST` | 风控专员 | 11 | 风控规则/预警/黑白名单；交易只读 |
| `PLATFORM_MERCHANT_ADMIN` | 平台商户管理员 | 12 | 子商户、分账规则、结算 |
| `VIEWER` | 查看者 | 9 | 指定模块只读（唯一非内置角色，可自定义） |

### 2.2 门店端 STORE（2 个）

| 角色编码 | 名称 | 权限点数 | 定位 |
|---|---|---:|---|
| `STORE_MANAGER` | 门店店长 | 23 | 收银、限额退款、本店流水、会员充值、交班日结、本店店员（管理）、设备、售罄 |
| `STORE_CLERK` | 门店店员 | **12** | 收银、会员查询/新建/充值、当班汇总、**本店店员（只读脱敏）**；无退款/交班确认/店员管理/全店流水 |

> 注：店长 23 点 = 原 19 + v1.3 迁移补授 4 个本店管理点（`product:info:edit`/`device:info:update`/`member:level:discount:edit`/`member:info:delete`）；店员 12 点 = 原 11 + 本店店员只读点 `staff:account:list`。

### 2.3 权限点设计原则

- 格式为 `模块:资源:动作`，如 `refund:initiate`、`product:info:publish`。
- **资金动作逐个独立授权**，不合并成"财务权限"大颗粒：`transfer:initiate` 与 `transfer:approve` 分开、`refund:initiate` 与 `refund:approve` 分开、`settle:run` 独立、`channel:view` 与 `channel:fee:edit` 分开。
- **风控"不能动钱"**：`RISK_SPECIALIST` 无任何 `refund:*`、`transfer:*`、`settle:run` 权限；预警处置拆为 `risk:alert:ack`（只标记）与 `risk:account:freeze`（冻结资金流，需单独授权+强制审计）。
- **运营"不碰钱"**：`OPERATIONS_MANAGER` 无 `refund:*`、`transfer:approve`、`split:rule:edit`。
- **查看者只读**：`VIEWER` 的 9 个权限点全部为查看类，无任何 `:edit/:create/:delete/:approve/:run/:ack`。

---

## 三、四层权限边界（AND 校验，任一失败即拒绝）

```
请求 → [1 端隔离] → [2 功能权限] → [3 数据范围+租户] → [4 业务规则] → 通过
```

### 第 1 层：端隔离

- `role.portal ∈ {ADMIN, STORE}`；登录请求带 `X-Portal`，服务端按入口过滤用户角色集。
- 无匹配角色返回 **20003**（端不匹配）。
- 默认不能串端；兼任由 `SUPER_ADMIN` 通过 `org:role:grant` 单独授予。
- 实测：店长账号用 ADMIN 端登录被拒；超管令牌带 `X-Portal: STORE` 访问被拒。

### 第 2 层：功能权限

- 每个写接口在契约中标注 `x-required-permission`，服务端用 `@RequirePermission` 声明、由 `PermissionInterceptor` 校验。
- 缺失权限点返回 **20002**（无功能权限）。
- 前端菜单按 `permissions[]` 过滤，只是体验层；服务端是强制层，两道都用同一套权限点编码。
- 实测（最新口径）：店员**有** `staff:account:list`，可看本店店员（只读）；但无 `staff:account:create/disable`、`staff:duty:assign`，3 个写接口实测全返回 20002。

### 第 3 层：数据范围 + 租户隔离

| scope_type | 含义 | 过滤字段 |
|---|---|---|
| `ALL_GROUP` | 全集团 | 仅 `tenant_id` |
| `REGION` | 所属区域 | `tenant_id` + `region_id ∈ scope_ids` |
| `PLATFORM_ENTITY` | 所属平台主体 | `tenant_id` + `entity_id ∈ scope_ids` |
| `STORE` | 本门店 | `tenant_id` + `store_id ∈ scope_ids` |

- 租户隔离是**独立且最高优先**的约束：所有业务表带 `tenant_id`，由 MyBatis-Plus `TenantLineInnerInterceptor` 在 SQL 层强制注入，不依赖开发者手写 `WHERE`。
- 忽略表（系统级/关联表，由服务端显式处理）：`sys_tenant`、`sys_permission`、`sys_role`、`sys_role_permission`、`sys_sod_constraint`、`sys_approval_group`、`sys_approval_group_member`、`sys_user`、`sys_user_role`、`login_logs`。
- 门店内部还有一层**按收银员**的数据范围（业务层 `cashier_id` 过滤，见 §七），这是 v1.3 后新增的第五种细分粒度。
- 实测：店长新建会员，SQL 自动注入 `tenant_id=T001`；跨店店员只看到本店 1 人。

### 第 4 层：业务红线（R1–R11）

| 编号 | 规则 | 实现 |
|---|---|---|
| R1 | 发起人不能审批自己发起的单 | `approval_step` CHECK `ck_step_not_creator` + 状态机二次判断 |
| R2 | 审批链每级只能当前级审批人操作 | `approval_instance.current_level` + `sys_approval_group(level)` |
| R3 | 退款只能财务总监/财务专员/店长发起 | `refund:initiate` 仅授予这三个角色 |
| R4 | 风控不能动钱，管钱角色改不了员工权限 | 6 条 `sys_sod_constraint` 互斥；授权时校验命中返回 20005 |
| R5 | 转账/审批/分账规则/会员折扣/上下架/员工账号/结算各自独立授权 | 权限点拆分 |
| R6 | 运营经理可管商品和会员折扣，但不能退款/审批/动分账账户 | 权限组合 + 互斥校验 |
| R7 | 店长退款单笔 ≤ 50000 分（¥500），超额走财务复核 | 业务规则层按金额判定，不靠权限点表达 |
| R8 | 储值充值单笔 ≤ 100000 分；误充走原单冲正 | 业务规则层 + 审计 |
| R9 | 店长只能开关本店今日售罄 | `product:soldout:toggle` + STORE 数据范围；无 `product:info:publish` |
| R10 | 导出受数据范围约束且留痕 | `report:export` + 范围过滤 + 审计 |
| R11 | 后台账号由超管分配；店长只能开/停本店店员，不能任免店长 | `org:*` vs `staff:*` 分离 |

> 审批链级别**不做成固定角色**（避免"审批人 L1/L2/L3 × 数据范围"的角色爆炸），而是审批实例上的步骤 + 审批组配置。

---

## 四、按 13 模块逐项 RBAC（01–13）

> 以下按后台导航的 13 个模块组织，逐模块列出权限点、可访问角色与关键边界。权限点与角色授权取自运行库实测（合计 101 权限点 / 257 授权，2026-12-21 更新）。「资金」= `is_fund=1` 需强审计，「敏感」= `is_sensitive=1`。多角色为权限并集，但仍受四层边界 AND 校验。

### 01 工作台

权限点 **0** 个（资金 0 · 敏感 0）（聚合视图，无独立权限点）。

**边界**：聚合首页，无独立业务写操作；入口权限用 `report:view`，所有角色进入后只能看到自己权限范围内的卡片。

### 02 交易中心

权限点 **7** 个（资金 2 · 敏感 0），分属：交易, 审批, 退款。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `order:event:view` | 查看订单事件 | — | 主管, 风控, 超管 |
| `transaction:order:detail` | 查看交易详情 | — | 财务总监, 财务专员, 运营经理, 风控, 超管, 查看者 |
| `transaction:order:view` | 查看交易流水 | — | CFO, 主管, 财务总监, 财务专员, 运营经理, 商户管理员, 风控, 超管, 查看者 |
| `approval:step:operate` | 操作当前审批级 | — | 审批人, CFO, 主管, 财务总监, 超管 |
| `refund:approve` | 复核超额退款 | 资金 | CFO, 财务总监, 超管 |
| `refund:initiate` | 发起退款 | 资金 | 财务专员, 店长, 超管 |
| `refund:view` | 查看退款单 | — | 财务总监, 财务专员, 风控, 超管 |

**边界**：交易只读面广（含查看者），**退款资金动作拆分**：`refund:initiate`（发起）与 `refund:approve`（复核超额）分离，店长只能发起 ≤¥500 的退款。

### 03 渠道中心

权限点 **5** 个（资金 1 · 敏感 1），分属：渠道。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `channel:fee:edit` | 修改费率与通道参数 | 资金 | 超管 |
| `channel:log:view` | 查看渠道日志 | — | 超管 |
| `channel:route:edit` | 编辑路由策略 | 敏感 | 超管 |
| `channel:route:view` | 查看路由策略 | — | 运营经理, 超管 |
| `channel:view` | 查看渠道配置 | — | 运营经理, 超管 |

**边界**：`channel:view`/`channel:route:view` 运营可看；`channel:fee:edit`（费率，资金标记）、`channel:route:edit`（路由，敏感）仅超管。

### 04 账户与分账

权限点 **9** 个（资金 3 · 敏感 2），分属：分账。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `account:edit` | 编辑账户 | 资金/敏感 | 商户管理员, 超管（D-1：12-21 补授商户管理员） |
| `account:ledger:view` | 查看账户流水 | — | 财务总监, 商户管理员, 超管 |
| `account:view` | 查看账户 | — | 财务总监, 商户管理员, 超管 |
| `split:compensation:operate` | 异常补偿操作 | 资金/强审计 | 财务总监, 超管（D-2：12-21 新增） |
| `split:record:view` | 查看分账记录 | — | 财务总监, 商户管理员, 超管, 查看者 |
| `split:rule:edit` | 修改分账规则 | 资金 | 商户管理员, 超管 |
| `split:rule:view` | 查看分账规则 | — | 商户管理员, 超管 |
| `sub:merchant:edit` | 编辑子商户 | 敏感 | 商户管理员, 超管 |
| `sub:merchant:view` | 查看子商户 | — | 商户管理员, 超管 |

**边界**：`account:view`/`split:rule:view` 财务与商户管理员可读；`split:rule:edit`（资金）、`account:edit`（资金+敏感）、`sub:merchant:edit`（敏感）、`split:compensation:operate`（资金+强审计）严格限权，查看者只读分账记录。

### 05 清结算中心

权限点 **12** 个（资金 2 · 敏感 2），分属：清结算。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `reconcile:batch:create` | 发起对账 | — | 超管 |
| `reconcile:batch:view` | 查看对账批次 | — | 财务总监, 财务专员, 超管 |
| `reconcile:diff:handle` | 处理对账差异 | 敏感 | 财务总监, 财务专员, 超管（D-1：12-21 补授财务专员） |
| `reconcile:diff:view` | 查看对账差异 | — | 财务总监, 财务专员, 超管 |
| `settle:batch:run` | 生成结算批次 | 资金 | 超管 |
| `settle:batch:view` | 查看结算批次 | — | 财务总监, 财务专员, 商户管理员, 超管 |
| `settle:item:view` | 查看结算明细 | — | 财务总监, 商户管理员, 超管 |
| `settle:reconcile` | 对账 | — | 财务总监, 超管 |
| `settle:report` | 结算报表 | — | CFO, 财务总监, 财务专员, 商户管理员, 超管, 查看者 |
| `settle:rule:edit` | 编辑结算规则 | 敏感 | 超管 |
| `settle:rule:view` | 查看结算规则 | — | 财务总监, 财务专员, 超管（D-1：12-21 补授财务专员） |
| `settle:run` | 结算与代发 | 资金 | 财务总监, 超管 |

**边界**：结算与代发 `settle:run`、生成批次 `settle:batch:run` 为资金动作；对账差异处理 `reconcile:diff:handle` 标敏感。财务总监可结算，财务专员只读批次 + 可核销差异 + 看规则表（D-1 补授），查看者仅 `settle:report`。

### 06 转账付款

权限点 **4** 个（资金 2 · 敏感 0），分属：转账。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `transfer:approval:view` | 查看审批记录 | — | 审批人, CFO, 主管, 财务总监, 超管 |
| `transfer:approve` | 审批转账单 | 资金 | CFO, 财务总监, 超管 |
| `transfer:initiate` | 发起转账单 | 资金 | 财务专员, 超管 |
| `transfer:view` | 查看转账单 | — | 审批人, CFO, 财务总监, 财务专员, 超管 |

**边界**：三段式职责分离：`transfer:initiate`（财务专员发起）→ `transfer:approve`（财务总监/CFO 审批，资金）→ 全程 `transfer:view`/`approval:view` 可追溯； initiator 与 approver 不得为同一人（R1）。

### 07 门店与终端

权限点 **22** 个（资金 0 · 敏感 6），分属：交接班, 后台门店, 商品, 收银, 本店店员, 本店流水, 终端设备, 门店。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `shift:close:confirm` | 确认交班 | — | 店长, 超管 |
| `shift:summary:view` | 查看当班汇总 | — | 店员, 店长, 超管 |
| `store:info:edit` | 新建/编辑门店 | 敏感 | 运营经理, 超管 |
| `store:info:list` | 查看门店档案 | — | 主管, 运营经理, 超管, 查看者 |
| `product:info:edit` | 编辑商品 | — | 运营经理, 店长, 超管 |
| `product:info:publish` | 商品上下架 | — | 运营经理, 超管 |
| `product:info:view` | 查看商品 | — | 运营经理, 店员, 店长, 超管, 查看者 |
| `product:soldout:toggle` | 本店今日售罄 | — | 店长, 超管 |
| `product:soldout:view` | 查看今日售罄 | — | 运营经理, 超管 |
| `product:store:edit` | 编辑商品适用门店 | 敏感 | 运营经理, 超管 |
| `product:store:view` | 查看商品适用门店 | — | 运营经理, 超管 |
| `cashier:order:create` | 点单开单 | — | 店员, 店长, 超管 |
| `staff:account:create` | 开门店店员账号 | 敏感 | 店长, 超管 |
| `staff:account:disable` | 停用离职店员 | 敏感 | 店长, 超管 |
| `staff:account:list` | 查看本店店员 | — | 店员, 店长, 超管 |
| `staff:account:update` | 编辑本店店员 | 敏感 | 店长, 超管 |
| `staff:duty:assign` | 设为当班收银员 | — | 店长, 超管 |
| `flow:detail:view` | 查看订单详情 | — | 店员, 店长, 超管 |
| `flow:view` | 查看流水 | — | 店员, 店长, 超管 |
| `device:info:update` | 变更设备状态 | 敏感 | 运营经理, 店长, 超管 |
| `device:view` | 查看设备 | — | 运营经理, 店员, 店长, 超管 |
| `store:current:view` | 查看当前门店 | — | 运营经理, 店员, 店长, 超管 |

**边界**：门店端 + 后台门店管理的综合体。后台 `store:info:edit`/`product:info:publish` 仅运营与超管；门店端店长管本店店员/设备/商品/售罄，店员只读本店店员（脱敏）、看本人收银与当班记录、不可看全店流水。商品归属走 `product_stores` 关联。

### 08 会员与商品

权限点 **7** 个（资金 1 · 敏感 0），分属：会员。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `member:balance:recharge` | 储值充值 | 资金 | 店员, 店长, 超管 |
| `member:info:create` | 新建会员 | — | 运营经理, 店员, 店长, 超管 |
| `member:info:delete` | 删除会员 | — | 店长, 超管 |
| `member:info:view` | 查看会员 | — | 主管, 运营经理, 店员, 店长, 超管, 查看者 |
| `member:level:discount:edit` | 改等级与折扣 | — | 运营经理, 店长, 超管 |
| `member:level:view` | 查看会员等级 | — | 运营经理, 超管 |
| `member:record:view` | 查看储值消费记录 | — | 店员, 店长, 超管 |

**边界**：会员储值 `member:balance:recharge` 标资金，店长与店员均可充值（受额度 R8 约束）；`member:info:delete` 仅店长与超管；等级折扣 `member:level:discount:edit` 运营与店长可改。商品详见模块 07。

### 09 报表分析

权限点 **3** 个（资金 0 · 敏感 0），分属：审计, 报表。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `audit:log:view` | 查看审计日志 | — | 审批人, CFO, 财务总监, 风控, 超管 |
| `report:export` | 导出 | — | CFO, 财务总监, 财务专员, 超管 |
| `report:view` | 查看报表 | — | 审批人, CFO, 主管, 财务总监, 财务专员, 运营经理, 商户管理员, 风控, 超管, 查看者 |

**边界**：`report:view` 覆盖面最广（10 角色含查看者）；`report:export` 仅 CFO/财务总监/财务专员/超管，导出受数据范围约束且留痕（R10）；`audit:log:view` 审计日志仅审批/财务/风控/超管。

### 10 风控预警

权限点 **6** 个（资金 1 · 敏感 1），分属：风控。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `risk:account:freeze` | 冻结与拦截 | 资金 | 超管 |
| `risk:alert:ack` | 预警确认 | — | 风控, 超管 |
| `risk:event:view` | 查看风控事件 | — | 风控, 超管 |
| `risk:list:edit` | 编辑黑白名单 | 敏感 | 风控, 超管 |
| `risk:list:view` | 查看黑白名单 | — | 风控, 超管 |
| `risk:rule:edit` | 风控规则 | — | 风控, 超管 |

**边界**：风控"不能动钱"：仅有 `risk:alert:ack`（确认）、`risk:list:edit`（黑名单，敏感）、`risk:rule:edit`；`risk:account:freeze`（冻结资金流，资金标记）仅超管且强制审计。风控只读交易，无退款/转账权限。

### 11 开放平台

权限点 **7** 个（资金 0 · 敏感 4），分属：开放平台。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `open:app:create` | 创建应用 | 敏感 | 超管 |
| `open:app:view` | 查看应用 | — | 超管 |
| `open:call:log:view` | 查看调用日志 | — | 超管 |
| `open:key:create` | 创建密钥 | 敏感 | 超管 |
| `open:key:rotate` | 轮换密钥 | 敏感 | 超管 |
| `open:webhook:edit` | 编辑回调地址 | 敏感 | 超管 |
| `open:webhook:view` | 查看回调地址 | — | 超管 |

**边界**：7 个权限点全部仅 SUPER_ADMIN；创建应用/密钥、轮换密钥、编辑回调均标敏感，属于高风险控制面。

### 12 组织与系统

权限点 **17** 个（资金 0 · 敏感 10），分属：组织与系统。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `org:approval:manage` | 配置审批组 | 敏感 | 超管 |
| `org:role:grant` | 授予角色 | 敏感 | 超管 |
| `org:store:member:edit` | 编辑门店成员 | 敏感 | 超管 |
| `org:store:member:view` | 查看门店成员 | — | 超管 |
| `org:system:config` | 系统设置 | 敏感 | 超管 |
| `org:user:create` | 创建员工账号 | 敏感 | 超管 |
| `org:user:disable` | 停用员工账号 | 敏感 | 超管 |
| `org:user:list` | 查看员工账号 | — | 超管 |
| `org:user:update` | 编辑员工账号 | 敏感 | 超管 |
| `system:compliance:edit` | 上传合规资料 | 敏感 | 超管 |
| `system:compliance:view` | 查看合规资料 | — | 超管 |
| `system:dict:view` | 查看数据字典 | — | 超管 |
| `system:invoice:edit` | 编辑开票设置 | 敏感 | 超管 |
| `system:invoice:view` | 查看开票设置 | — | 超管 |
| `system:login:log:view` | 查看登录日志 | — | 超管 |
| `system:notification:edit` | 编辑通知模板 | 敏感 | 超管 |
| `system:notification:view` | 查看通知模板 | — | 超管 |

**边界**：17 个权限点全部仅 SUPER_ADMIN，是权限系统的"根"：`org:role:grant`（授予角色）、`org:user:*`（员工账号）、`org:approval:manage`（审批组）、`system:*`（字典/合规/开票/通知/登录日志）；敏感操作密集。

### 13 业务流程说明

权限点 **2** 个（资金 0 · 敏感 1），分属：业务流程。

| 权限点 | 名称 | 标记 | 可访问角色 |
|---|---|---|---|
| `flow:definition:edit` | 编辑流程定义 | 敏感 | 超管 |
| `flow:definition:view` | 查看流程定义 | — | 主管, 运营经理, 超管, 查看者 |

**边界**：流程定义只读 `flow:definition:view` 开放给主管/运营/查看者；编辑 `flow:definition:edit`（敏感）仅超管，避免流程被随意改动。

### 4.1 每个角色可见模块速查表（01–13）

> **口径**：角色拥有该模块的**至少一个权限点**即视为"可见该模块"；01 工作台无独立权限点，以 `report:view` 为入口。数据由 §四 101 个权限点 / 257 条角色授权反向推导（§五为概述，本表为精确口径）。可见 ≠ 可写，模块内的按钮/接口仍按各权限点与四层边界逐项校验。

**后台端 ADMIN（10 角色，可登录后台）**

| 角色 | 角色编码 | 可见模块编号 | 数量 |
|---|---|---|---:|
| 超级管理员 | `SUPER_ADMIN` | 01 02 03 04 05 06 07 08 09 10 11 12 13 | 13 |
| 财务总监 | `FINANCE_DIRECTOR` | 01 02 04 05 06 09 | 6 |
| CFO | `CFO` | 01 02 05 06 09 | 5 |
| 财务专员 | `FINANCE_SPECIALIST` | 01 02 05 06 09 | 5 |
| 主管 | `DEPT_SUPERVISOR` | 01 02 06 07 08 09 13 | 7 |
| 审批人 | `APPROVER` | 01 02 06 09 | 4 |
| 运营经理 | `OPERATIONS_MANAGER` | 01 02 03 07 08 09 13 | 7 |
| 风控专员 | `RISK_SPECIALIST` | 01 02 09 10 | 4 |
| 平台商户管理员 | `PLATFORM_MERCHANT_ADMIN` | 01 02 04 05 09 | 5 |
| 查看者 | `VIEWER` | 01 02 04 05 07 08 09 13 | 8 |

**门店端 STORE（2 角色，端隔离不可登录后台）**

| 角色 | 后台 01–13 | 门店端可见模块 |
|---|---|---|
| 门店店长 `STORE_MANAGER` | 不可见（端隔离） | 工作台 / 本店流水 / 本店会员 / 交接班·日结 / 本店店员 / 终端设备（6） |
| 门店店员 `STORE_CLERK` | 不可见（端隔离） | 工作台 / 本店会员 / 交接班·日结 / 本店店员（只读脱敏）/ 终端设备（5，无本店流水） |

> 模块编号对照：01 工作台 · 02 交易中心 · 03 渠道中心 · 04 账户与分账 · 05 清结算中心 · 06 转账付款 · 07 门店与终端 · 08 会员与商品 · 09 报表分析 · 10 风控预警 · 11 开放平台 · 12 组织与系统 · 13 业务流程说明。

> 口径差异提示：财务总监在本表可见 04（账户与分账），因其持有 `account:view`/`account:ledger:view`/`split:record:view` 等只读点，比 §五概述的"5 个模块"多一个；§五为概述口径，本表按权限点精确推导，两者不冲突。可见 ≠ 可写，模块内按钮/接口仍按权限点与四层边界逐项校验。

### 4.2 与张鹏浩版《后台菜单与角色权限清单》的差异（记录待定）

> 来源：`后台菜单与角色权限清单.md`（张鹏浩，团队共享盘）。本节仅客观记录两版差异，**暂不改本文任何口径与授权**，待后续明确以哪版为准再统一。对比基准：本文 §4.1（权限点反向推导）vs 张版（菜单设计优先：01/13 默认全可见，其余按权限点显隐）。

**逐角色可见菜单对照**（张版已计入其"01、13 默认可见"约定）

| 角色 | 张版可见模块 | 本文 §4.1 | 差异 |
|---|---|---|---|
| 超级管理员 | 01–13 全 | 01–13 全 | 一致 |
| 财务总监 | 01,02,04,05,06,09,**13**（7） | 01,02,04,05,06,09（6） | 张多 13 |
| CFO | 01,02,05,06,09,**13**（6） | 01,02,05,06,09（5） | 张多 13 |
| 财务专员 | 01,02,05,06,09,**13**（6） | 01,02,05,06,09（5） | 张多 13 |
| 主管 | 01,**06**,13（3） | 01,02,06,07,08,09,13（7） | 本文多 02/07/08/09 |
| 审批人 | 01,**06**,13（3） | 01,02,06,09（4） | 张有 13；本文多 02/09 |
| 运营经理 | 01,02,03,07,08,09,13（7） | 同（7） | 一致 |
| 风控专员 | 01,02,09,10,**13**（5） | 01,02,09,10（4） | 张多 13 |
| 平台商户管理员 | 01,04,05,**13**（4） | 01,02,04,05,09（5） | 张有 13；本文多 02/09 |
| 查看者 | 01,13 + 授权的 02–11（未列明细） | 01,02,04,05,07,08,09,13（8） | 张未列具体模块 |

**系统性差异（4 点）**

1. **13 业务流程说明**：张版为全部后台角色默认可见、静态只读、**不占权限点**；本文仅授予 `flow:definition:view` 的 4 角色可见（主管/运营/查看者/超管）。影响 6 个角色，为最大分歧。
2. **06 命名**：张版定稿改为「转账与审批」（审批待办收进同一入口）；本文沿用「转账付款」。
3. **主管/审批人/商户管理员边界**：张版按职能收窄（主管只 06、审批人只 06、商户管理员只 04/05）；本文按库内实际授权铺开（如主管持有 `order:event:view`/`store:info:list`/`member:info:view`/`report:view`）。
4. **门店端店员**（张版附录）：张版本店店员「仅自己」、**本人可确认交班**、设备只读；本文为全店名单脱敏、确认交班仅店长/超管、店员只读。属业务规则层真实冲突，非口径差异。

> 另：张版 07「门店与终端」仅含后台门店/设备（收银、本店流水归门店端附录）；本文把门店端权限点也归入 07 统计，但 §4.1 已将店长店员标为"后台不可见"，入口结论不冲突，仅归类方式不同。

**若最终采用张版，需联动改动（本次不执行）**

- 前端把 01/13 设为常驻菜单（或给 10 个后台角色补 `flow:definition:view`）。
- 收回主管 02/07/08/09、审批人 02/09、商户管理员 02/09 等权限点。
- 06 改名「转账与审批」（含前端导航与文档）。
- 明确店员是否可本人确认交班，并同步 `shift:close:confirm` 授权与业务层。

---

## 五、演示账号（12 个，全部为 `sys_user` 真实记录）

已配置在登录页，按端分组展示、一键填充，统一密码 **`123456`**（BCrypt 哈希）。

| 账号 | 姓名 | 角色 | 数据范围 | 后台可见模块 |
|---|---|---|---|---|
| `admin` | 系统管理员 | SUPER_ADMIN | ALL_GROUP | 13/13 全部 |
| `finance_director` | 财务总监 | FINANCE_DIRECTOR | ALL_GROUP | 5：交易/清结算/转账/报表/工作台 |
| `cfo` | 首席财务官 | CFO | ALL_GROUP | 5：同上 |
| `finance_specialist` | 财务专员 | FINANCE_SPECIALIST | ALL_GROUP | 5：同上 |
| `dept_supervisor` | 部门主管 | DEPT_SUPERVISOR | REGION(R001) | 5：交易/会员/报表/流程/工作台 |
| `approver` | 审批人 | APPROVER | ALL_GROUP | 3：转账/报表/工作台 |
| `operations` | 运营经理 | OPERATIONS_MANAGER | REGION(R001) | 6：交易/渠道/会员/报表/流程/工作台 |
| `risk` | 风控专员 | RISK_SPECIALIST | ALL_GROUP | 4：风控/交易/报表/工作台 |
| `merchant_admin` | 平台商户管理员 | PLATFORM_MERCHANT_ADMIN | PLATFORM_ENTITY(PE001) | 5：分账/清结算/交易等 |
| `viewer` | 查看者 | VIEWER | ALL_GROUP | 6（全部只读） |
| `13900001001` | 王店长 | STORE_MANAGER | STORE(S001) | 门店端 6 模块 |
| `13900001002` | 小李 | STORE_CLERK | STORE(S001) | 门店端 6 模块（本店店员为只读） |

> 后台可见模块的显示名按定稿导航：工作台 / 交易中心 / 渠道中心 / 账户与分账 / 清结算中心 / 转账付款 / 门店与终端 / 会员与商品 / 报表分析 / 风控预警 / 开放平台 / 组织与系统 / 业务流程说明。
> 门店账号在后台端理论上只与"会员"权限点重叠，但**端隔离阻止其登录 ADMIN 端**，不会串端。

---

## 六、技术实现（Java 17 + Spring Boot 3.4.6）

| 环节 | 实现 | 位置 |
|---|---|---|
| JWT | 只含 `sub=user_id` / `tenantId` / `portal` / `permVersion`，不含角色权限 | `auth/JwtUtil.java` |
| 认证 | 查 `sys_user` → BCrypt 校验 → 按 `X-Portal` 过滤角色 → 生成 JWT；写 `login_logs` | `auth/AuthService.java` |
| 权限加载 | 按用户 + portal 从 `sys_user_role`/`sys_role`/`sys_role_permission` 加载；版本与令牌不符则失效 | `auth/PermissionLoader.java`、`AuthService.buildContext()` |
| 第1层拦截 | 解析 JWT、重建上下文、校验 `X-Portal` 与令牌 portal 一致 | `auth/AuthInterceptor.java` |
| 第2层拦截 | 读 `@RequirePermission`，从上下文权限集校验 | `auth/PermissionInterceptor.java`、`auth/RequirePermission.java` |
| 第3层拦截 | `TenantLineInnerInterceptor` SQL 层注入 `tenant_id` | `config/TenantConfig.java` |
| 上下文 | `AuthContext` ThreadLocal 持有 `StoreStaff`（兼容业务层），叠加 RBAC 虚拟字段 | `entity/StoreStaff.java` |
| 审计 | 写 v1.3 `audit_log`（actorId/portal/权限点/资源/结果/traceId） | `common/AuditService.java` |
| 前端体验层 | `/auth/me/permissions` 返回 `AuthContextResponse`；菜单按 `can(permission)` + `managerOnly` 过滤 | `src/api/auth.ts`、`router/index.ts`、两个 Layout |

**关键设计**：JWT 不放角色权限，权限点由服务端按 `permVersion` 从库加载——授权变更后版本号自增使旧令牌失效，避免令牌膨胀与权限滞后。

---

## 七、门店端数据范围细则（2026-12-17 口径）

后台数据范围见 §三第 3 层；门店端在"本店"之内还有按**收银员**的细分，规则如下：

| 模块 | 店长 `STORE_MANAGER` | 店员 `STORE_CLERK` |
|---|---|---|
| 本店流水 `/store/flow` | 可看全店流水 | **不可见、不可访问**（`managerOnly` + 后端 20003） |
| 本店店员 `/staff` | 全店名单、完整手机号、可开/停/设当班 | 全店名单、**手机号脱敏**、只读；写接口 20002 |
| 当班订单明细 `shifts/current` | 当前班次全部订单 | 仅 `cashier_id=自己` 的订单 |
| 交班记录 `shifts` | 全店所有 CLOSED 班次 | 仅 `cashier_id=自己` 的班次 |
| 日结明细 `shifts/daily-summary` | 全店订单按天汇总 | 仅自己收银的订单汇总 |

**实现要点**：
- 身份判定统一用 `AuthContext.roleCodes` 是否含 `STORE_MANAGER`（角色表真源，不依赖虚拟 `role` 字段）。
- 店员读接口追加 `cashier_id = 当前用户`；写接口无对应权限点 → 服务端 `@RequirePermission` 返回 20002。
- `StaffService.toVo` 对店员手机号打码（`139****1001`），店长看完整号。
- 前端 `StoreSettleView` 文案按角色切换（"日结明细/我的收银汇总"、"交班记录/我的交班记录"）。
- `StoreLayout.visiblePages` 同时按权限点与 `managerOnly` 过滤——避免店员看到"本店流水"入口却被路由守卫弹回。

**历史边界调整记录**：
- v1.3 迁移时店长补授 4 个本店管理点（19→23），本店流水端点权限点改用 `flow:view`；授权 241→245。
- 本店店员列表改只读：店员补 `staff:account:list`（11→12），授权 245→246。
- 流水与交接班按收银员隔离：不新增权限点，业务层过滤。

---

## 八、验证结果（越权用例，实测通过）

| 用例 | 期望 | 实测 |
|---|---|---|
| 店员写操作（开/停店员、设当班） | 20002 | ✅ 3 个写接口全部 20002 |
| 店员读本店店员列表 | 通过+脱敏 | ✅ code=0，2 人，手机号 `139****1001` |
| 店长读本店店员列表 | 通过+完整 | ✅ code=0，2 人，完整手机号 |
| 跨店店员看名单 | 只见本店 | ✅ U099 只见本店 1 人 |
| 超管令牌 + `X-Portal: STORE` | 20003 | ✅ 20003 端不匹配 |
| 无 token 访问业务接口 | 20001 | ✅ 20001 未登录 |
| 店员访问 `/orders`、`/store/flow` | 20003 | ✅ 20003 仅店长可看全店流水 |
| 交接班数据范围 | 店长全店/店员本人 | ✅ 店长 3 单/2 交班/3 明细；店员 1 单/1 交班/1 明细 |
| 店长新建会员 | tenant 自动注入 | ✅ `tenant_id=T001`、`member_no` 生成 |
| 12 个账号登录 | 全部成功 | ✅ 全部 code=0 |
| seed 空库重建 | 12 用户/246 授权/12 角色 | ✅ 通过（12-17 历史快照） |
| 04 增量授权后重建（12-21） | 101 权限点/250 授权 | ✅ 通过（两份 seed 已同步 + 运行库已执行增量脚本） |
| 05 增量授权后重建（12-21） | 101 权限点/252 授权 | ✅ 通过（财务专员补 2 授权，运行库已执行） |
| v1.3 DDL 幂等 | 空库执行两次 | ✅ 61 表无错 |

---

## 九、当前边界与后续工作

| 层 | 状态 | 说明 |
|---|---|---|
| 第1层 端隔离 | ✅ 已实现 | 拦截器 + 登录过滤 |
| 第2层 功能权限 | ✅ 已实现 | 门店接口已标注 `@RequirePermission`；后台占位模块接口待 WP4 补齐后标注 |
| 第3层 租户隔离 | ⚠️ 部分 | `tenant_id` 注入 + 门店端 `cashier_id` 过滤已生效；`REGION`/`PLATFORM_ENTITY`/`STORE` 的 `scope_ids` 行级过滤尚未在后台实现 |
| 第4层 业务规则 | ⚠️ 待实现 | CHECK 约束与权限点已备；审批状态机、退款/充值额度校验代码待 WP2B/WP4 |

**已消除的技术债**：v1.2 时代的 14 个兼容列（DDL §10）已在 v1.3 迁移中移除，商品归属改走 `product_stores`、班次状态用 `shifts.status`、订单状态用 `SUCCESS/REFUNDED` 等规范列。

**未完成项**：后台 `scope_ids` 行级过滤、审批状态机与额度规则的代码实现（DDL 约束和权限点已备好），属 WP2B/WP4 验收内容。

---

## 十、v1.3 结构迁移说明（2026-12-17）

运行库已从「v1.2 DDL + 14 个临时兼容列」切换为 **v1.3 定稿结构**（张鹏浩 `schema.sql`，61 表），兼容列全部移除：

| 项 | 迁移前（v1.2+兼容列） | 迁移后（v1.3 规范） |
|---|---|---|
| 商品归属门店 | `products.store_id` 冗余列 | `product_stores` 关联表 |
| 商品上下架 | `products.status_code`(1/0) | `products.status`(`ON`/`OFF`) |
| 商品售罄 | `products.sold_out` | `stores.sold_out_date`（全店级，隔天失效） |
| 班次状态 | `shifts.legacy_status`(`active`/`closed`) | `shifts.status`(`OPEN`/`CLOSED`) |
| 班次实收 | `shifts.total_amount` | `shifts.received_amount` |
| 交班确认人 | `shifts.closed_by` | `shifts.confirmed_by` |
| 设备在线 | 虚拟字段 `online` | `terminals.status`(`ONLINE`/`OFFLINE`) |
| 订单状态 | `paid`/`refunded` | `SUCCESS`/`REFUNDED` |
| 支付方式 | `scan`/`card`/`balance` | `SCAN`/`CARD`/`BALANCE` |
| 店员在岗 | `store_members.on_duty` | 从 OPEN 班次推导 |

**前后端值转换**：库内存 v1.3 规范值，`OrderAssembler` 在出参时转回前端展示值（`SUCCESS→paid`、`SCAN→scan`），前端零改动。

**验证**：v1.3 DDL+seed 空库完整重建（61 表/100 权限点/12 角色/12 用户），正式库重建后全链路回归通过。迁移前库备份于 `_db_backup/qinghe_pay_cloud_v12_before_v13_20261217_1541.sql`。

---

## 十一、相关文件

- `docs/权限表结构.sql` **v1.3 定稿** — 表结构与系统表 seed 真源
- `backend/sql/seed-v1.3.sql` — 12 用户 / 257 授权 / 101 权限点 / 业务种子数据（可重复执行，含 04+05 增量）
- `backend/sql/seed-incremental-account-20261221.sql` — 04 账户与分账增量授权（对已建库执行，幂等）
- `backend/sql/seed-v1.2-auth.sql` — 历史版本（v1.2 认证种子，迁移前备份，勿用于新库）
- `docs/openapi.yaml` v1.3.3 — `x-required-permission` 接口权限声明（已随 05 规则可配置化升号）
- `权限模型设计.md` — 原始设计文档（本文件为其落地版）
- `docs/数据库表与模块归属说明.md` — 61 张表与模块映射
