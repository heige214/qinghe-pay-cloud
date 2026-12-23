<template>
  <div class="org-view">
    <div class="page-head">
      <div>
        <span class="eyebrow">Organization · 12</span>
        <h2>组织与系统</h2>
        <p>员工账号、角色权限、审批组、开票与通知配置、合规资料、日志与系统设置统一管理</p>
      </div>
    </div>

    <div v-if="availableTabs.length === 0" class="paper-card empty-state">
      <div class="empty-mark">◇</div>
      <p>暂无访问权限</p>
      <small>当前账号没有组织与系统模块的访问权限。</small>
    </div>

    <template v-else>
      <div class="org-tabs">
        <button
          v-for="tab in availableTabs"
          :key="tab.key"
          type="button"
          class="org-tab"
          :class="{ active: activeTab === tab.key }"
          @click="switchTab(tab.key)"
        >
          {{ tab.label }}
        </button>
      </div>

      <!-- ============ 员工账号 ============ -->
      <template v-if="activeTab === 'user'">
        <div class="filter-bar paper-card">
          <el-input
            v-model="userQuery.keyword"
            placeholder="账号 / 姓名 / 手机号"
            clearable
            style="width: 220px"
            @keyup.enter="reloadUsers"
          />
          <el-select v-model="userQuery.status" placeholder="状态" clearable style="width: 120px">
            <el-option label="启用" :value="1" />
            <el-option label="停用" :value="0" />
          </el-select>
          <el-button type="primary" class="filter-btn" @click="reloadUsers">查询</el-button>
          <el-button class="filter-btn" @click="resetUserQuery">重置</el-button>
          <el-button v-if="canUserCreate" type="primary" class="add-btn" @click="openUserCreate">
            + 新增员工
          </el-button>
        </div>

        <div v-if="userError" class="paper-card err-state">
          加载失败：{{ userError }}
          <el-button link type="primary" @click="loadUsers">重试</el-button>
        </div>
        <div v-else-if="userLoading && !userLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="userLoaded && users.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无员工账号</p>
          <small>可调整筛选条件或点击「新增员工」创建后台账号。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="users.list" stripe border size="small">
            <el-table-column label="账号" min-width="130">
              <template #default="{ row }"><span class="strong">{{ row.username }}</span></template>
            </el-table-column>
            <el-table-column prop="realName" label="姓名" width="110" />
            <el-table-column label="手机号" width="130">
              <template #default="{ row }"><span class="mono">{{ row.phone || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="门店" width="120">
              <template #default="{ row }">{{ row.storeName || '—' }}</template>
            </el-table-column>
            <el-table-column label="角色" min-width="200">
              <template #default="{ row }">
                <div v-if="row.roles.length" class="role-tags">
                  <span v-for="r in row.roles" :key="r.roleId + r.scopeType" class="tag" :class="r.portal === 'ADMIN' ? 'st-on' : 'st-off'">
                    {{ r.roleName }}<template v-if="r.scopeType && r.scopeType !== 'ALL_GROUP'">·{{ r.scopeType }}</template>
                  </span>
                </div>
                <span v-else class="muted">未分配</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <span class="tag" :class="row.status === 1 ? 'st-on' : 'st-off'">
                  {{ row.status === 1 ? '启用' : '停用' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="permVersion" width="100" align="center">
              <template #default="{ row }"><span class="mono">v{{ row.permVersion }}</span></template>
            </el-table-column>
            <el-table-column label="最近登录" width="160">
              <template #default="{ row }">{{ row.lastLoginAt || '—' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="220" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button v-if="canUserUpdate" link type="primary" size="small" @click="openUserEdit(row)">
                    编辑
                  </el-button>
                  <el-button v-if="canRoleGrant" link type="primary" size="small" @click="openUserRoles(row)">
                    分配角色
                  </el-button>
                  <el-button
                    v-if="canUserDisable"
                    link
                    :type="row.status === 1 ? 'danger' : 'primary'"
                    size="small"
                    @click="toggleUserStatus(row)"
                  >{{ row.status === 1 ? '停用' : '启用' }}</el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="userQuery.page"
              :page-size="userQuery.pageSize"
              :total="users.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onUserPageChange"
              @size-change="onUserSizeChange"
            />
          </div>
        </div>
      </template>

      <!-- ============ 角色权限 ============ -->
      <template v-else-if="activeTab === 'role'">
        <div class="filter-bar paper-card">
          <span class="bar-hint">内置角色权限只读展示；角色权限变更请通过「员工账号 → 分配角色」完成（受 SoD 互斥约束）。</span>
          <el-button class="add-btn" @click="openPermissionOverview">权限点总览</el-button>
        </div>
        <div v-if="roleError" class="paper-card err-state">
          加载失败：{{ roleError }}
          <el-button link type="primary" @click="loadRoles">重试</el-button>
        </div>
        <div v-else-if="roleLoading && !roleLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="roleLoaded && roleRows.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无角色数据</p>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="roleRows" stripe border size="small">
            <el-table-column label="角色名称" min-width="140">
              <template #default="{ row }"><span class="strong">{{ row.name }}</span></template>
            </el-table-column>
            <el-table-column label="角色编码" width="200">
              <template #default="{ row }"><span class="mono">{{ row.id }}</span></template>
            </el-table-column>
            <el-table-column label="所属端" width="90">
              <template #default="{ row }">
                <span class="tag" :class="row.portal === 'ADMIN' ? 'st-on' : 'st-off'">
                  {{ row.portal === 'ADMIN' ? '管理后台' : '门店终端' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="类型" width="80">
              <template #default="{ row }">
                <span class="tag" :class="row.isBuiltin ? 'st-warn' : 'st-off'">{{ row.isBuiltin ? '内置' : '自定义' }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="description" label="描述" min-width="260" show-overflow-tooltip />
            <el-table-column label="操作" width="120" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openRolePermissions(row)">查看权限点</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </template>

      <!-- ============ 审批组 ============ -->
      <template v-else-if="activeTab === 'approval'">
        <div class="filter-bar paper-card">
          <span class="bar-hint">按转账金额定级：金额 ≥ 对应级别下限时触发该级审批组。</span>
          <el-button v-if="canApproval" type="primary" class="add-btn" @click="openApprovalCreate">
            + 新增审批组
          </el-button>
        </div>
        <div v-if="approvalError" class="paper-card err-state">
          加载失败：{{ approvalError }}
          <el-button link type="primary" @click="loadApprovalGroups">重试</el-button>
        </div>
        <div v-else-if="approvalLoading && !approvalLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="approvalLoaded && approvalGroups.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无审批组</p>
          <small>可点击「新增审批组」配置级别与成员。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="approvalGroups" stripe border size="small">
            <el-table-column label="级别" width="80" align="center">
              <template #default="{ row }"><span class="strong">L{{ row.level }}</span></template>
            </el-table-column>
            <el-table-column prop="name" label="名称" min-width="140" />
            <el-table-column label="金额下限" width="140" align="right">
              <template #default="{ row }"><span class="mono">{{ fenToYuan(row.amountMin) }}</span></template>
            </el-table-column>
            <el-table-column label="成员" min-width="260">
              <template #default="{ row }">
                <div v-if="row.members.length" class="role-tags">
                  <span v-for="m in row.members" :key="m.userId" class="tag st-on">
                    {{ m.userName || m.userId }}
                  </span>
                </div>
                <span v-else class="muted">未配置成员</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="140" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button v-if="canApproval" link type="primary" size="small" @click="openApprovalEdit(row)">
                    编辑
                  </el-button>
                  <el-button v-if="canApproval" link type="danger" size="small" @click="handleDeleteApproval(row)">
                    删除
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </template>

      <!-- ============ 开票设置 ============ -->
      <template v-else-if="activeTab === 'invoice'">
        <div v-if="invoiceError" class="paper-card err-state">
          加载失败：{{ invoiceError }}
          <el-button link type="primary" @click="loadInvoice">重试</el-button>
        </div>
        <div v-else-if="invoiceLoading && !invoiceLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else class="paper-card form-card">
          <div class="card-head">
            <div>
              <strong>开票与税务设置</strong>
              <p class="bar-hint">
                按租户保存一条记录；税率按百分比输入，后端按万分比存储（6% = 600）。
                <template v-if="invoice?.updatedBy">最近更新人：{{ invoice.updatedBy }}</template>
              </p>
            </div>
            <span v-if="invoiceLoaded && !invoice" class="tag st-warn">尚未配置</span>
          </div>
          <div v-if="invoiceFormError" class="form-error">{{ invoiceFormError }}</div>
          <div class="form-grid">
            <label>
              <span>开票主体 <i class="req">*</i></span>
              <el-input v-model="invoiceForm.invoiceTitle" :disabled="!canInvoiceEdit" maxlength="128" placeholder="如：上海青禾茶饮有限公司" />
            </label>
            <label>
              <span>纳税识别号（税号） <i class="req">*</i></span>
              <el-input v-model="invoiceForm.taxNo" :disabled="!canInvoiceEdit" maxlength="64" placeholder="统一社会信用代码 / 纳税人识别号" />
            </label>
            <label>
              <span>开户行</span>
              <el-input v-model="invoiceForm.bankName" :disabled="!canInvoiceEdit" maxlength="128" />
            </label>
            <label>
              <span>银行账号</span>
              <el-input v-model="invoiceForm.bankAccount" :disabled="!canInvoiceEdit" maxlength="64" />
            </label>
            <label class="span-2">
              <span>开户地址</span>
              <el-input v-model="invoiceForm.bankAddress" :disabled="!canInvoiceEdit" maxlength="255" />
            </label>
            <label>
              <span>税率（%）</span>
              <el-input v-model="invoiceForm.taxRatePercent" :disabled="!canInvoiceEdit" placeholder="如 6 表示 6%" />
            </label>
            <label>
              <span>开票流程设置</span>
              <el-input v-model="invoiceForm.invoiceFlow" :disabled="!canInvoiceEdit" maxlength="64" placeholder="如：电子发票，支付成功后自动开具" />
            </label>
          </div>
          <div class="card-actions">
            <el-button v-if="canInvoiceEdit" type="primary" :loading="invoiceSaving" @click="submitInvoice">
              保存开票设置
            </el-button>
            <span v-else class="muted">当前账号仅有查看权限</span>
          </div>
        </div>
      </template>

      <!-- ============ 通知模板 ============ -->
      <template v-else-if="activeTab === 'notification'">
        <div class="filter-bar paper-card">
          <el-select v-model="notificationQuery.channel" placeholder="通知渠道" clearable style="width: 130px">
            <el-option v-for="c in channelOptions" :key="c.value" :label="c.label" :value="c.value" />
          </el-select>
          <el-input
            v-model="notificationQuery.triggerEvent"
            placeholder="触发事件"
            clearable
            style="width: 170px"
            @keyup.enter="reloadNotifications"
          />
          <el-input
            v-model="notificationQuery.keyword"
            placeholder="触发事件 / 内容关键词"
            clearable
            style="width: 200px"
            @keyup.enter="reloadNotifications"
          />
          <el-button type="primary" class="filter-btn" @click="reloadNotifications">查询</el-button>
          <el-button class="filter-btn" @click="resetNotificationQuery">重置</el-button>
          <el-button v-if="canNotificationEdit" type="primary" class="add-btn" @click="openNotificationCreate">
            + 新增模板
          </el-button>
        </div>

        <div v-if="notificationError" class="paper-card err-state">
          加载失败：{{ notificationError }}
          <el-button link type="primary" @click="loadNotifications">重试</el-button>
        </div>
        <div v-else-if="notificationLoading && !notificationLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="notificationLoaded && notifications.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无通知模板</p>
          <small>可执行 backend/sql/seed-demo-org.sql 载入演示数据或点击「新增模板」。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="notifications.list" stripe border size="small">
            <el-table-column label="渠道" width="100">
              <template #default="{ row }">
                <span class="tag" :class="row.channel === 'SMS' ? 'st-on' : row.channel === 'EMAIL' ? 'st-warn' : 'st-off'">
                  {{ channelLabel(row.channel) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="触发事件" width="180">
              <template #default="{ row }"><span class="mono">{{ row.triggerEvent }}</span></template>
            </el-table-column>
            <el-table-column prop="content" label="模板内容" min-width="300" show-overflow-tooltip />
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <span class="tag" :class="row.status === 1 ? 'st-on' : 'st-off'">{{ row.status === 1 ? '启用' : '停用' }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="创建时间" width="160" />
            <el-table-column label="操作" width="140" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button v-if="canNotificationEdit" link type="primary" size="small" @click="openNotificationEdit(row)">
                    编辑
                  </el-button>
                  <el-button v-if="canNotificationEdit" link type="danger" size="small" @click="handleDeleteNotification(row)">
                    删除
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="notificationQuery.page"
              :page-size="notificationQuery.pageSize"
              :total="notifications.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onNotificationPageChange"
              @size-change="onNotificationSizeChange"
            />
          </div>
        </div>
      </template>

      <!-- ============ 合规资料 ============ -->
      <template v-else-if="activeTab === 'compliance'">
        <div class="filter-bar paper-card">
          <el-select v-model="complianceQuery.docType" placeholder="资料类型" clearable style="width: 160px">
            <el-option v-for="t in docTypeOptions" :key="t" :label="t" :value="t" />
          </el-select>
          <el-input
            v-model="complianceQuery.keyword"
            placeholder="文件名称 / URL"
            clearable
            style="width: 220px"
            @keyup.enter="reloadCompliance"
          />
          <el-button type="primary" class="filter-btn" @click="reloadCompliance">查询</el-button>
          <el-button class="filter-btn" @click="resetComplianceQuery">重置</el-button>
          <el-button v-if="canComplianceEdit" type="primary" class="add-btn" @click="openComplianceCreate">
            + 新增资料
          </el-button>
        </div>

        <div v-if="complianceError" class="paper-card err-state">
          加载失败：{{ complianceError }}
          <el-button link type="primary" @click="loadCompliance">重试</el-button>
        </div>
        <div v-else-if="complianceLoading && !complianceLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="complianceLoaded && complianceDocs.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无合规资料</p>
          <small>可执行 backend/sql/seed-demo-org.sql 载入演示数据或点击「新增资料」。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="complianceDocs.list" stripe border size="small">
            <el-table-column prop="docType" label="资料类型" width="130" />
            <el-table-column prop="fileName" label="文件名称" min-width="180" show-overflow-tooltip />
            <el-table-column label="文件链接" min-width="220" show-overflow-tooltip>
              <template #default="{ row }">
                <el-link :href="row.fileUrl" target="_blank" rel="noopener noreferrer" type="primary">
                  {{ row.fileUrl }}
                </el-link>
              </template>
            </el-table-column>
            <el-table-column label="到期日期" width="120">
              <template #default="{ row }">{{ row.expireDate || '长期' }}</template>
            </el-table-column>
            <el-table-column label="上传人" width="110">
              <template #default="{ row }">{{ row.uploadedByName || row.uploadedBy || '—' }}</template>
            </el-table-column>
            <el-table-column prop="createdAt" label="上传时间" width="160" />
            <el-table-column label="操作" width="90" fixed="right">
              <template #default="{ row }">
                <el-button v-if="canComplianceEdit" link type="danger" size="small" @click="handleDeleteCompliance(row)">
                  删除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="complianceQuery.page"
              :page-size="complianceQuery.pageSize"
              :total="complianceDocs.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onCompliancePageChange"
              @size-change="onComplianceSizeChange"
            />
          </div>
        </div>
      </template>

      <!-- ============ 登录日志 ============ -->
      <template v-else-if="activeTab === 'loginLog'">
        <div class="filter-bar paper-card">
          <el-input
            v-model="loginQuery.username"
            placeholder="登录账号"
            clearable
            style="width: 170px"
            @keyup.enter="reloadLoginLogs"
          />
          <el-select v-model="loginQuery.result" placeholder="登录结果" clearable style="width: 130px">
            <el-option label="成功 SUCCESS" value="SUCCESS" />
            <el-option label="失败 FAIL" value="FAIL" />
            <el-option label="异常 ABNORMAL" value="ABNORMAL" />
          </el-select>
          <el-date-picker
            v-model="loginQuery.startDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="开始日期"
            clearable
            style="width: 150px"
          />
          <el-date-picker
            v-model="loginQuery.endDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="结束日期"
            clearable
            style="width: 150px"
          />
          <el-button type="primary" class="filter-btn" @click="reloadLoginLogs">查询</el-button>
          <el-button class="filter-btn" @click="resetLoginQuery">重置</el-button>
        </div>

        <div v-if="loginError" class="paper-card err-state">
          加载失败：{{ loginError }}
          <el-button link type="primary" @click="loadLoginLogs">重试</el-button>
        </div>
        <div v-else-if="loginLoading && !loginLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="loginLoaded && loginLogs.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无登录日志</p>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="loginLogs.list" stripe border size="small">
            <el-table-column prop="createdAt" label="登录时间" width="160" />
            <el-table-column label="账号" width="150">
              <template #default="{ row }"><span class="strong">{{ row.username }}</span></template>
            </el-table-column>
            <el-table-column label="结果" width="90">
              <template #default="{ row }">
                <span class="tag" :class="row.result === 'SUCCESS' ? 'st-on' : 'st-err'">{{ loginResultLabel(row.result) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="登录方式" width="100">
              <template #default="{ row }"><span class="mono">{{ row.loginMethod || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="IP" width="150">
              <template #default="{ row }"><span class="mono">{{ row.ip || '—' }}</span></template>
            </el-table-column>
            <el-table-column prop="userAgent" label="User-Agent" min-width="240" show-overflow-tooltip />
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="loginQuery.page"
              :page-size="loginQuery.pageSize"
              :total="loginLogs.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onLoginPageChange"
              @size-change="onLoginSizeChange"
            />
          </div>
        </div>
      </template>

      <!-- ============ 审计日志 ============ -->
      <template v-else-if="activeTab === 'auditLog'">
        <div class="filter-bar paper-card">
          <el-input
            v-model="auditQuery.actorId"
            placeholder="操作人 ID，如 U001"
            clearable
            style="width: 150px"
            @keyup.enter="reloadAuditLogs"
          />
          <el-input
            v-model="auditQuery.action"
            placeholder="动作关键词，如 ORG_"
            clearable
            style="width: 170px"
            @keyup.enter="reloadAuditLogs"
          />
          <el-input
            v-model="auditQuery.resourceType"
            placeholder="资源类型，如 user"
            clearable
            style="width: 150px"
            @keyup.enter="reloadAuditLogs"
          />
          <el-select v-model="auditQuery.result" placeholder="结果" clearable style="width: 120px">
            <el-option label="成功 SUCCESS" value="SUCCESS" />
            <el-option label="拒绝 DENY" value="DENY" />
          </el-select>
          <el-date-picker
            v-model="auditQuery.startDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="开始日期"
            clearable
            style="width: 150px"
          />
          <el-date-picker
            v-model="auditQuery.endDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="结束日期"
            clearable
            style="width: 150px"
          />
          <el-button type="primary" class="filter-btn" @click="reloadAuditLogs">查询</el-button>
          <el-button class="filter-btn" @click="resetAuditQuery">重置</el-button>
        </div>

        <div v-if="auditError" class="paper-card err-state">
          加载失败：{{ auditError }}
          <el-button link type="primary" @click="loadAuditLogs">重试</el-button>
        </div>
        <div v-else-if="auditLoading && !auditLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="auditLoaded && auditLogs.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无审计日志</p>
          <small>可调整筛选条件后重试。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="auditLogs.list" stripe border size="small">
            <el-table-column prop="createdAt" label="时间" width="160" />
            <el-table-column label="操作人" width="150">
              <template #default="{ row }">
                <div>{{ row.actorName || row.actorId || '—' }}</div>
                <div v-if="row.actorId" class="muted mono">{{ row.actorId }}</div>
              </template>
            </el-table-column>
            <el-table-column label="动作" min-width="190">
              <template #default="{ row }"><span class="mono">{{ row.action }}</span></template>
            </el-table-column>
            <el-table-column label="资源" min-width="170">
              <template #default="{ row }">
                <div class="mono">{{ row.resourceType || '—' }}</div>
                <div v-if="row.resourceId" class="muted mono">{{ row.resourceId }}</div>
              </template>
            </el-table-column>
            <el-table-column label="结果" width="90">
              <template #default="{ row }">
                <span class="tag" :class="row.result === 'SUCCESS' ? 'st-on' : 'st-err'">{{ row.result }}</span>
              </template>
            </el-table-column>
            <el-table-column label="权限点" width="170">
              <template #default="{ row }"><span class="mono">{{ row.permission || '—' }}</span></template>
            </el-table-column>
            <el-table-column prop="detail" label="详情（after_value）" min-width="240" show-overflow-tooltip />
            <el-table-column label="IP" width="140">
              <template #default="{ row }"><span class="mono">{{ row.ip || '—' }}</span></template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="auditQuery.page"
              :page-size="auditQuery.pageSize"
              :total="auditLogs.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onAuditPageChange"
              @size-change="onAuditSizeChange"
            />
          </div>
        </div>
      </template>

      <!-- ============ 系统设置 ============ -->
      <template v-else-if="activeTab === 'settings'">
        <div class="filter-bar paper-card">
          <span class="bar-hint">读写 company_settings（configKey / configValue）；已存在的配置键不可修改，值可编辑，也可新增配置项。</span>
          <div class="bar-actions">
            <el-button v-if="canSystemConfig" @click="addSettingRow">+ 新增配置项</el-button>
            <el-button v-if="canSystemConfig" type="primary" :loading="settingsSaving" @click="submitSettings">
              保存设置
            </el-button>
          </div>
        </div>
        <div v-if="settingsError" class="paper-card err-state">
          加载失败：{{ settingsError }}
          <el-button link type="primary" @click="loadSettings">重试</el-button>
        </div>
        <div v-else-if="settingsLoading && !settingsLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="settingsLoaded && settingRows.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无系统配置项</p>
          <small>可执行 backend/sql/seed-demo-org.sql 载入演示数据或点击「新增配置项」。</small>
          <el-button v-if="canSystemConfig" type="primary" size="small" @click="addSettingRow">+ 新增配置项</el-button>
        </div>
        <div v-else class="paper-card table-card">
          <div v-if="settingsFormError" class="form-error">{{ settingsFormError }}</div>
          <el-table :data="settingRows" stripe border size="small">
            <el-table-column label="配置键 configKey" min-width="240">
              <template #default="{ row }">
                <el-input v-model="row.configKey" :disabled="!row.isNew || !canSystemConfig" maxlength="64" placeholder="如 security.session_timeout_minutes" />
              </template>
            </el-table-column>
            <el-table-column label="配置值 configValue" min-width="260">
              <template #default="{ row }">
                <el-input v-model="row.configValue" :disabled="!canSystemConfig" placeholder="配置值" />
              </template>
            </el-table-column>
            <el-table-column label="最近更新人" width="120">
              <template #default="{ row }">{{ row.updatedBy || '—' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="90" fixed="right">
              <template #default="{ row, $index }">
                <el-button v-if="row.isNew && canSystemConfig" link type="danger" size="small" @click="removeSettingRow($index)">
                  移除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </template>

      <!-- ============ 数据字典（静态枚举说明） ============ -->
      <template v-else-if="activeTab === 'dict'">
        <div class="dict-grid">
          <section v-for="sec in dictSections" :key="sec.title" class="paper-card dict-card">
            <h4>{{ sec.title }}</h4>
            <table class="dict-table">
              <thead>
                <tr><th>编码</th><th>名称</th><th>说明</th></tr>
              </thead>
              <tbody>
                <tr v-for="item in sec.items" :key="item.key">
                  <td><span class="mono">{{ item.key }}</span></td>
                  <td>{{ item.label }}</td>
                  <td class="muted">{{ item.desc || '—' }}</td>
                </tr>
              </tbody>
            </table>
          </section>
        </div>
      </template>
    </template>

    <!-- ============ 弹窗：新增/编辑员工 ============ -->
    <el-dialog v-model="userDialogVisible" :title="userDialogMode === 'create' ? '新增后台员工' : '编辑员工信息'" width="560px">
      <div v-if="userDialogError" class="form-error">{{ userDialogError }}</div>
      <el-form label-width="96px" @submit.prevent>
        <el-form-item label="登录账号" required>
          <el-input v-model="userForm.username" :disabled="userDialogMode === 'edit'" maxlength="64" placeholder="如：ops_zhangsan" />
        </el-form-item>
        <el-form-item label="姓名" required>
          <el-input v-model="userForm.realName" maxlength="64" placeholder="真实姓名" />
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="userForm.phone" maxlength="20" placeholder="选填" />
        </el-form-item>
        <template v-if="userDialogMode === 'create'">
          <el-form-item label="初始角色">
            <el-select v-model="userForm.roleId" clearable placeholder="可选，暂不分配" style="width: 100%">
              <el-option v-for="r in adminRoleOptions" :key="r.id" :label="`${r.name}（${r.id}）`" :value="r.id" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="userForm.roleId" label="数据范围">
            <el-select v-model="userForm.scopeType" style="width: 100%">
              <el-option v-for="s in scopeTypeOptions" :key="s.value" :label="s.label" :value="s.value" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="userForm.roleId && userForm.scopeType !== 'ALL_GROUP'" label="范围值">
            <el-input v-model="userForm.scopeIdsText" placeholder="多个用逗号分隔，如 R001 或 S001" />
          </el-form-item>
          <p class="form-hint">初始密码固定为 123456（BCrypt 存储）；角色仅允许 ADMIN 端角色。</p>
        </template>
        <template v-else>
          <el-form-item label="重置密码">
            <el-checkbox v-model="userForm.resetPassword">
              重置为默认密码 123456（permVersion+1，该账号现有令牌失效）
            </el-checkbox>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="userDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="modalSaving" @click="submitUser">保存</el-button>
      </template>
    </el-dialog>

    <!-- ============ 弹窗：分配角色 ============ -->
    <el-dialog v-model="rolesDialogVisible" title="分配角色" width="540px">
      <div v-if="rolesDialogError" class="form-error">{{ rolesDialogError }}</div>
      <p class="form-hint">
        账号：{{ rolesTargetText }}；当前角色：{{ rolesTargetCurrent }}。<br />
        保存后将替换该账号的后台角色并递增 permVersion；命中 SoD 互斥约束（20005）会被拒绝并记录审计。
      </p>
      <el-form label-width="96px" @submit.prevent>
        <el-form-item label="角色" required>
          <el-select v-model="rolesForm.roleId" placeholder="选择后台角色" style="width: 100%">
            <el-option v-for="r in adminRoleOptions" :key="r.id" :label="`${r.name}（${r.id}）`" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="数据范围">
          <el-select v-model="rolesForm.scopeType" style="width: 100%">
            <el-option v-for="s in scopeTypeOptions" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="rolesForm.scopeType !== 'ALL_GROUP'" label="范围值" required>
          <el-input v-model="rolesForm.scopeIdsText" placeholder="多个用逗号分隔，如 R001 或 S001" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rolesDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="modalSaving" @click="submitUserRoles">确认分配</el-button>
      </template>
    </el-dialog>

    <!-- ============ 弹窗：角色权限点 ============ -->
    <el-dialog v-model="permDialogVisible" :title="permDialogTitle" width="640px">
      <div v-if="permDialogLoading" class="dialog-state">加载中…</div>
      <div v-else-if="permDialogError" class="dialog-state err">
        加载失败：{{ permDialogError }}
        <el-button link type="primary" @click="retryRolePermissions">重试</el-button>
      </div>
      <div v-else-if="permDialogGrouped.length === 0" class="dialog-state">该角色暂无权限点</div>
      <div v-else class="perm-groups">
        <section v-for="g in permDialogGrouped" :key="g.module" class="perm-group">
          <h4>{{ g.module }} <small>{{ g.permissions.length }} 项</small></h4>
          <div class="perm-list">
            <div v-for="p in g.permissions" :key="p.id" class="perm-item">
              <div class="perm-name">
                {{ p.name }}
                <span v-if="p.isFund" class="tag st-err">资金</span>
                <span v-if="p.isSensitive" class="tag st-warn">敏感</span>
              </div>
              <div class="mono">{{ p.id }}</div>
              <div v-if="p.description" class="muted">{{ p.description }}</div>
            </div>
          </div>
        </section>
      </div>
    </el-dialog>

    <!-- ============ 弹窗：权限点总览 ============ -->
    <el-dialog v-model="overviewVisible" title="全部权限点（按模块分组）" width="720px">
      <div v-if="overviewLoading" class="dialog-state">加载中…</div>
      <div v-else-if="overviewError" class="dialog-state err">
        加载失败：{{ overviewError }}
        <el-button link type="primary" @click="loadPermissionOverview">重试</el-button>
      </div>
      <div v-else class="perm-groups">
        <section v-for="g in overviewGroups" :key="g.module" class="perm-group">
          <h4>{{ g.module }} <small>{{ g.permissions.length }} 项</small></h4>
          <div class="perm-list">
            <div v-for="p in g.permissions" :key="p.id" class="perm-item">
              <div class="perm-name">
                {{ p.name }}
                <span v-if="p.isFund" class="tag st-err">资金</span>
                <span v-if="p.isSensitive" class="tag st-warn">敏感</span>
              </div>
              <div class="mono">{{ p.id }}</div>
              <div v-if="p.description" class="muted">{{ p.description }}</div>
            </div>
          </div>
        </section>
      </div>
    </el-dialog>

    <!-- ============ 弹窗：审批组 ============ -->
    <el-dialog v-model="approvalDialogVisible" :title="approvalDialogMode === 'create' ? '新增审批组' : '编辑审批组'" width="560px">
      <div v-if="approvalDialogError" class="form-error">{{ approvalDialogError }}</div>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="审批级别" required>
          <el-input-number v-model="approvalForm.level" :min="1" :max="99" :step="1" step-strictly />
          <span class="field-hint">1=主管复核，2=财务总监，3=CFO 终审</span>
        </el-form-item>
        <el-form-item label="审批组名称" required>
          <el-input v-model="approvalForm.name" maxlength="64" placeholder="如：财务总监" />
        </el-form-item>
        <el-form-item label="金额下限（元）">
          <el-input v-model="approvalForm.amountMinYuan" placeholder="0 表示不限制；如 100000 表示 10 万元" />
        </el-form-item>
        <el-form-item label="成员">
          <el-select
            v-model="approvalForm.memberIds"
            multiple
            filterable
            placeholder="选择审批组成员"
            style="width: 100%"
            :loading="memberOptionsLoading"
          >
            <el-option
              v-for="u in memberOptions"
              :key="u.id"
              :label="`${u.realName}（${u.username}）`"
              :value="u.id"
            />
          </el-select>
          <div v-if="memberOptionsError" class="field-hint err">{{ memberOptionsError }}</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="approvalDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="modalSaving" @click="submitApproval">保存</el-button>
      </template>
    </el-dialog>

    <!-- ============ 弹窗：通知模板 ============ -->
    <el-dialog
      v-model="notificationDialogVisible"
      :title="notificationDialogMode === 'create' ? '新增通知模板' : '编辑通知模板'"
      width="560px"
    >
      <div v-if="notificationDialogError" class="form-error">{{ notificationDialogError }}</div>
      <el-form label-width="96px" @submit.prevent>
        <el-form-item label="通知渠道" required>
          <el-select v-model="notificationForm.channel" style="width: 100%">
            <el-option v-for="c in channelOptions" :key="c.value" :label="c.label" :value="c.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="触发事件" required>
          <el-input v-model="notificationForm.triggerEvent" maxlength="64" placeholder="如 ORDER_PAID / SETTLEMENT_DONE" />
        </el-form-item>
        <el-form-item label="模板内容" required>
          <el-input
            v-model="notificationForm.content"
            type="textarea"
            :rows="4"
            maxlength="2000"
            show-word-limit
            placeholder="支持 {{orderNo}}、{{amount}} 等变量占位"
          />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="notificationForm.status">
            <el-radio :value="1">启用</el-radio>
            <el-radio :value="0">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="notificationDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="modalSaving" @click="submitNotification">保存</el-button>
      </template>
    </el-dialog>

    <!-- ============ 弹窗：合规资料 ============ -->
    <el-dialog v-model="complianceDialogVisible" title="新增合规资料" width="540px">
      <div v-if="complianceDialogError" class="form-error">{{ complianceDialogError }}</div>
      <p class="form-hint">不做真实文件上传，请直接填写可访问的文件 URL。</p>
      <el-form label-width="96px" @submit.prevent>
        <el-form-item label="资料类型" required>
          <el-select v-model="complianceForm.docType" filterable allow-create default-first-option style="width: 100%">
            <el-option v-for="t in docTypeOptions" :key="t" :label="t" :value="t" />
          </el-select>
        </el-form-item>
        <el-form-item label="文件名称" required>
          <el-input v-model="complianceForm.fileName" maxlength="128" placeholder="如：青禾茶饮营业执照.pdf" />
        </el-form-item>
        <el-form-item label="文件 URL" required>
          <el-input v-model="complianceForm.fileUrl" maxlength="255" placeholder="https://..." />
        </el-form-item>
        <el-form-item label="到期日期">
          <el-date-picker
            v-model="complianceForm.expireDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="留空表示长期有效"
            clearable
            style="width: 100%"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="complianceDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="modalSaving" @click="submitCompliance">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { can } from '@/api/auth'
import {
  fetchOrgUsers,
  createOrgUser,
  updateOrgUser,
  updateOrgUserStatus,
  updateOrgUserRoles,
  fetchOrgRoles,
  fetchOrgRolePermissions,
  fetchOrgPermissions,
  fetchApprovalGroups,
  createApprovalGroup,
  updateApprovalGroup,
  deleteApprovalGroup,
  fetchInvoiceSettings,
  saveInvoiceSettings,
  fetchNotificationTemplates,
  createNotificationTemplate,
  updateNotificationTemplate,
  deleteNotificationTemplate,
  fetchComplianceDocuments,
  createComplianceDocument,
  deleteComplianceDocument,
  fetchLoginLogs,
  fetchAuditLogs,
  fetchOrgSettings,
  saveOrgSettings,
  type OrgUserItem,
  type OrgRoleItem,
  type OrgPermissionItem,
  type OrgPermissionGroup,
  type OrgApprovalGroup,
  type OrgInvoiceSettings,
  type OrgNotificationItem,
  type OrgComplianceItem,
  type OrgLoginLogItem,
  type OrgAuditLogItem,
} from '@/api/adminOrg'

type TabKey =
  | 'user'
  | 'role'
  | 'approval'
  | 'invoice'
  | 'notification'
  | 'compliance'
  | 'loginLog'
  | 'auditLog'
  | 'settings'
  | 'dict'

const canUserList = can('org:user:list')
const canUserCreate = can('org:user:create')
const canUserUpdate = can('org:user:update')
const canUserDisable = can('org:user:disable')
const canRoleGrant = can('org:role:grant')
const canApproval = can('org:approval:manage')
const canInvoiceView = can('system:invoice:view')
const canInvoiceEdit = can('system:invoice:edit')
const canNotificationView = can('system:notification:view')
const canNotificationEdit = can('system:notification:edit')
const canComplianceView = can('system:compliance:view')
const canComplianceEdit = can('system:compliance:edit')
const canLoginLogView = can('system:login:log:view')
const canAuditLogView = can('audit:log:view')
const canSystemConfig = can('org:system:config')
const canDictView = can('system:dict:view') || canSystemConfig

const availableTabs = computed<{ key: TabKey; label: string }[]>(() => {
  const tabs: { key: TabKey; label: string }[] = []
  if (canUserList) tabs.push({ key: 'user', label: '员工账号' })
  if (canRoleGrant) tabs.push({ key: 'role', label: '角色权限' })
  if (canApproval) tabs.push({ key: 'approval', label: '审批组' })
  if (canInvoiceView) tabs.push({ key: 'invoice', label: '开票设置' })
  if (canNotificationView) tabs.push({ key: 'notification', label: '通知模板' })
  if (canComplianceView) tabs.push({ key: 'compliance', label: '合规资料' })
  if (canLoginLogView) tabs.push({ key: 'loginLog', label: '登录日志' })
  if (canAuditLogView) tabs.push({ key: 'auditLog', label: '审计日志' })
  if (canSystemConfig) tabs.push({ key: 'settings', label: '系统设置' })
  if (canDictView) tabs.push({ key: 'dict', label: '数据字典' })
  return tabs
})
const activeTab = ref<TabKey>(availableTabs.value[0]?.key ?? 'user')

function loadTab(tab: TabKey) {
  if (tab === 'user' && !userLoaded.value && !userError.value && canUserList) loadUsers()
  if (tab === 'role' && !roleLoaded.value && !roleError.value && canRoleGrant) loadRoles()
  if (tab === 'approval' && !approvalLoaded.value && !approvalError.value && canApproval) loadApprovalGroups()
  if (tab === 'invoice' && !invoiceLoaded.value && !invoiceError.value && canInvoiceView) loadInvoice()
  if (tab === 'notification' && !notificationLoaded.value && !notificationError.value && canNotificationView) loadNotifications()
  if (tab === 'compliance' && !complianceLoaded.value && !complianceError.value && canComplianceView) loadCompliance()
  if (tab === 'loginLog' && !loginLoaded.value && !loginError.value && canLoginLogView) loadLoginLogs()
  if (tab === 'auditLog' && !auditLoaded.value && !auditError.value && canAuditLogView) loadAuditLogs()
  if (tab === 'settings' && !settingsLoaded.value && !settingsError.value && canSystemConfig) loadSettings()
}
function switchTab(tab: TabKey) {
  if (activeTab.value === tab) return
  activeTab.value = tab
  loadTab(tab)
}

const modalSaving = ref(false)
function errText(e: unknown, fallback: string): string {
  return e instanceof Error && e.message ? e.message : fallback
}
function parseCsv(text: string): string[] {
  return text
    .split(/[,，\s]+/)
    .map((s) => s.trim())
    .filter((s) => s !== '')
}
function fenToYuan(fen: number): string {
  return `¥${((fen || 0) / 100).toFixed(2)}`
}

const scopeTypeOptions = [
  { value: 'ALL_GROUP', label: '全集团 ALL_GROUP' },
  { value: 'REGION', label: '区域 REGION' },
  { value: 'PLATFORM_ENTITY', label: '平台主体 PLATFORM_ENTITY' },
  { value: 'STORE', label: '本门店 STORE' },
]
const channelOptions = [
  { value: 'SMS', label: '短信 SMS' },
  { value: 'EMAIL', label: '邮件 EMAIL' },
  { value: 'WECOM', label: '企业微信 WECOM' },
]
const docTypeOptions = ['营业执照', '支付业务许可证', 'ICP 备案', '开户许可证', '其他']
function channelLabel(channel: string): string {
  return channelOptions.find((c) => c.value === channel)?.label.split(' ')[0] ?? channel
}
function loginResultLabel(result: string): string {
  if (result === 'SUCCESS') return '成功'
  if (result === 'FAIL') return '失败'
  if (result === 'ABNORMAL') return '异常'
  return result
}

// ---------------- 角色缓存（用户弹窗 / 角色页签共用） ----------------
const roleRows = ref<OrgRoleItem[]>([])
const roleLoading = ref(false)
const roleLoaded = ref(false)
const roleError = ref('')
let roleSeq = 0
const adminRoleOptions = computed(() => roleRows.value.filter((r) => r.portal === 'ADMIN'))

async function loadRoles() {
  const seq = ++roleSeq
  roleLoading.value = true
  roleError.value = ''
  try {
    const res = await fetchOrgRoles()
    if (seq !== roleSeq) return
    roleRows.value = res
    roleLoaded.value = true
  } catch (e) {
    if (seq === roleSeq) roleError.value = errText(e, '加载失败')
  } finally {
    if (seq === roleSeq) roleLoading.value = false
  }
}
function ensureRoleOptions() {
  if (!roleRows.value.length && !roleLoading.value) loadRoles()
}

// ---------------- 员工账号 ----------------
const userQuery = reactive<{ keyword: string; status: number | '' | undefined; page: number; pageSize: number }>({
  keyword: '',
  status: undefined,
  page: 1,
  pageSize: 10,
})
const users = reactive<{ list: OrgUserItem[]; total: number }>({ list: [], total: 0 })
const userLoading = ref(false)
const userLoaded = ref(false)
const userError = ref('')
let userSeq = 0

async function loadUsers() {
  const seq = ++userSeq
  userLoading.value = true
  userError.value = ''
  try {
    const res = await fetchOrgUsers({
      keyword: userQuery.keyword,
      status: typeof userQuery.status === 'number' ? userQuery.status : '',
      page: userQuery.page,
      pageSize: userQuery.pageSize,
    })
    if (seq !== userSeq) return
    users.list = res.list
    users.total = res.total
    userLoaded.value = true
  } catch (e) {
    if (seq === userSeq) userError.value = errText(e, '加载失败')
  } finally {
    if (seq === userSeq) userLoading.value = false
  }
}
function reloadUsers() {
  userQuery.page = 1
  loadUsers()
}
function resetUserQuery() {
  userQuery.keyword = ''
  userQuery.status = undefined
  reloadUsers()
}
function onUserPageChange(page: number) {
  userQuery.page = page
  loadUsers()
}
function onUserSizeChange(size: number) {
  userQuery.pageSize = size
  userQuery.page = 1
  loadUsers()
}

// 新增 / 编辑员工
const userDialogVisible = ref(false)
const userDialogMode = ref<'create' | 'edit'>('create')
const userDialogError = ref('')
const userForm = reactive({
  id: '',
  username: '',
  realName: '',
  phone: '',
  roleId: '',
  scopeType: 'ALL_GROUP',
  scopeIdsText: '',
  resetPassword: false,
})

function openUserCreate() {
  userDialogMode.value = 'create'
  userDialogError.value = ''
  Object.assign(userForm, {
    id: '',
    username: '',
    realName: '',
    phone: '',
    roleId: '',
    scopeType: 'ALL_GROUP',
    scopeIdsText: '',
    resetPassword: false,
  })
  ensureRoleOptions()
  userDialogVisible.value = true
}
function openUserEdit(row: OrgUserItem) {
  userDialogMode.value = 'edit'
  userDialogError.value = ''
  Object.assign(userForm, {
    id: row.id,
    username: row.username,
    realName: row.realName,
    phone: row.phone ?? '',
    roleId: '',
    scopeType: 'ALL_GROUP',
    scopeIdsText: '',
    resetPassword: false,
  })
  userDialogVisible.value = true
}

async function submitUser() {
  if (modalSaving.value) return
  const username = userForm.username.trim()
  const realName = userForm.realName.trim()
  const phone = userForm.phone.trim()
  if (userDialogMode.value === 'create') {
    if (!username) {
      userDialogError.value = '请输入登录账号'
      return
    }
    if (!realName) {
      userDialogError.value = '请输入姓名'
      return
    }
    if (userForm.roleId && userForm.scopeType !== 'ALL_GROUP' && parseCsv(userForm.scopeIdsText).length === 0) {
      userDialogError.value = '非 ALL_GROUP 数据范围须填写范围值'
      return
    }
    userDialogError.value = ''
    modalSaving.value = true
    try {
      await createOrgUser({
        username,
        realName,
        phone: phone || null,
        roleId: userForm.roleId || null,
        scopeType: userForm.roleId ? userForm.scopeType : undefined,
        scopeIds: userForm.roleId && userForm.scopeType !== 'ALL_GROUP' ? parseCsv(userForm.scopeIdsText) : [],
      })
      userDialogVisible.value = false
      userQuery.page = 1
      ElMessage.success('员工账号已创建，初始密码 123456')
      await loadUsers()
    } catch (e) {
      userDialogError.value = errText(e, '保存失败，请稍后重试')
    } finally {
      modalSaving.value = false
    }
    return
  }
  if (!realName) {
    userDialogError.value = '请输入姓名'
    return
  }
  if (userForm.resetPassword) {
    try {
      await ElMessageBox.confirm(
        `确认将账号「${userForm.username}」的密码重置为 123456？\n重置后 permVersion+1，该账号现有登录令牌将失效。`,
        '重置密码确认',
        { type: 'warning', confirmButtonText: '确认重置', cancelButtonText: '取消' },
      )
    } catch {
      return
    }
  }
  userDialogError.value = ''
  modalSaving.value = true
  try {
    await updateOrgUser(userForm.id, {
      realName,
      phone: phone || null,
      resetPassword: userForm.resetPassword,
    })
    userDialogVisible.value = false
    ElMessage.success(userForm.resetPassword ? '员工信息已更新，密码已重置' : '员工信息已更新')
    await loadUsers()
  } catch (e) {
    userDialogError.value = errText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

async function toggleUserStatus(row: OrgUserItem) {
  const next = row.status === 1 ? 0 : 1
  const actionText = next === 0 ? '停用' : '启用'
  try {
    await ElMessageBox.confirm(
      `确认${actionText}账号「${row.username}」（${row.realName}）？\n状态变更后 permVersion+1，现有登录令牌将失效。`,
      `${actionText}确认`,
      { type: 'warning', confirmButtonText: `确认${actionText}`, cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await updateOrgUserStatus(row.id, next)
    ElMessage.success(`账号已${actionText}`)
    await loadUsers()
  } catch (e) {
    ElMessage.error(errText(e, `${actionText}失败`))
  }
}

// 分配角色
const rolesDialogVisible = ref(false)
const rolesTarget = ref<OrgUserItem | null>(null)
const rolesDialogError = ref('')
const rolesForm = reactive({ roleId: '', scopeType: 'ALL_GROUP', scopeIdsText: '' })
const rolesTargetText = computed(() =>
  rolesTarget.value ? `${rolesTarget.value.realName}（${rolesTarget.value.username}）` : '',
)
const rolesTargetCurrent = computed(() => {
  const list = rolesTarget.value?.roles ?? []
  if (!list.length) return '未分配'
  return list
    .map((r) => `${r.roleName}（${r.roleId}${r.scopeType && r.scopeType !== 'ALL_GROUP' ? ' · ' + r.scopeType + ' ' + r.scopeIds.join(',') : ''}）`)
    .join('、')
})

function openUserRoles(row: OrgUserItem) {
  ensureRoleOptions()
  rolesTarget.value = row
  const currentAdminRole = row.roles.find((r) => r.portal === 'ADMIN')
  rolesForm.roleId = currentAdminRole?.roleId ?? ''
  rolesForm.scopeType = currentAdminRole?.scopeType ?? 'ALL_GROUP'
  rolesForm.scopeIdsText = (currentAdminRole?.scopeIds ?? []).join(',')
  rolesDialogError.value = ''
  rolesDialogVisible.value = true
}

async function submitUserRoles() {
  if (modalSaving.value || !rolesTarget.value) return
  if (!rolesForm.roleId) {
    rolesDialogError.value = '请选择角色'
    return
  }
  if (rolesForm.scopeType !== 'ALL_GROUP' && parseCsv(rolesForm.scopeIdsText).length === 0) {
    rolesDialogError.value = '非 ALL_GROUP 数据范围须填写范围值'
    return
  }
  const roleName = adminRoleOptions.value.find((r) => r.id === rolesForm.roleId)?.name ?? rolesForm.roleId
  try {
    await ElMessageBox.confirm(
      `确认将账号「${rolesTarget.value.username}」的后台角色设为「${roleName}」？\n保存后 permVersion+1 且现有令牌失效；命中 SoD 互斥约束将被拒绝并记审计。`,
      '分配角色确认',
      { type: 'warning', confirmButtonText: '确认分配', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  rolesDialogError.value = ''
  modalSaving.value = true
  try {
    const scopeIds = rolesForm.scopeType === 'ALL_GROUP' ? [] : parseCsv(rolesForm.scopeIdsText)
    await updateOrgUserRoles(rolesTarget.value.id, {
      roleId: rolesForm.roleId,
      scopeType: rolesForm.scopeType,
      scopeIds,
    })
    rolesDialogVisible.value = false
    ElMessage.success('角色已分配')
    await loadUsers()
  } catch (e) {
    rolesDialogError.value = errText(e, '分配失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

// 角色权限点弹窗
const permDialogVisible = ref(false)
const permDialogRole = ref<OrgRoleItem | null>(null)
const permDialogList = ref<OrgPermissionItem[]>([])
const permDialogLoading = ref(false)
const permDialogError = ref('')
const permDialogTitle = computed(() => `角色权限点 · ${permDialogRole.value?.name ?? ''}`)
const permDialogGrouped = computed(() => groupPermissions(permDialogList.value))
let permRoleId = ''

function groupPermissions(list: OrgPermissionItem[]): { module: string; permissions: OrgPermissionItem[] }[] {
  const map = new Map<string, OrgPermissionItem[]>()
  for (const p of list) {
    const arr = map.get(p.module)
    if (arr) arr.push(p)
    else map.set(p.module, [p])
  }
  return Array.from(map.entries()).map(([module, permissions]) => ({ module, permissions }))
}

async function openRolePermissions(role: OrgRoleItem) {
  permDialogRole.value = role
  permRoleId = role.id
  permDialogList.value = []
  permDialogError.value = ''
  permDialogVisible.value = true
  await fetchRolePermissions()
}
async function fetchRolePermissions() {
  permDialogLoading.value = true
  permDialogError.value = ''
  try {
    permDialogList.value = await fetchOrgRolePermissions(permRoleId)
  } catch (e) {
    permDialogError.value = errText(e, '加载失败')
  } finally {
    permDialogLoading.value = false
  }
}
function retryRolePermissions() {
  if (permRoleId) fetchRolePermissions()
}

// 权限点总览
const overviewVisible = ref(false)
const overviewGroups = ref<OrgPermissionGroup[]>([])
const overviewLoading = ref(false)
const overviewError = ref('')

async function loadPermissionOverview() {
  overviewLoading.value = true
  overviewError.value = ''
  try {
    overviewGroups.value = await fetchOrgPermissions()
  } catch (e) {
    overviewError.value = errText(e, '加载失败')
  } finally {
    overviewLoading.value = false
  }
}
function openPermissionOverview() {
  overviewVisible.value = true
  loadPermissionOverview()
}

// ---------------- 审批组 ----------------
const approvalGroups = ref<OrgApprovalGroup[]>([])
const approvalLoading = ref(false)
const approvalLoaded = ref(false)
const approvalError = ref('')
let approvalSeq = 0

async function loadApprovalGroups() {
  const seq = ++approvalSeq
  approvalLoading.value = true
  approvalError.value = ''
  try {
    const res = await fetchApprovalGroups()
    if (seq !== approvalSeq) return
    approvalGroups.value = res
    approvalLoaded.value = true
  } catch (e) {
    if (seq === approvalSeq) approvalError.value = errText(e, '加载失败')
  } finally {
    if (seq === approvalSeq) approvalLoading.value = false
  }
}

const memberOptions = ref<OrgUserItem[]>([])
const memberOptionsLoading = ref(false)
const memberOptionsError = ref('')
async function ensureMemberOptions() {
  if (memberOptions.value.length || memberOptionsLoading.value) return
  memberOptionsLoading.value = true
  memberOptionsError.value = ''
  try {
    const res = await fetchOrgUsers({ page: 1, pageSize: 200 })
    memberOptions.value = res.list
  } catch (e) {
    memberOptionsError.value = errText(e, '成员列表加载失败')
  } finally {
    memberOptionsLoading.value = false
  }
}

const approvalDialogVisible = ref(false)
const approvalDialogMode = ref<'create' | 'edit'>('create')
const approvalDialogError = ref('')
const approvalForm = reactive({
  id: '',
  level: 1,
  name: '',
  amountMinYuan: '0',
  memberIds: [] as string[],
})

function openApprovalCreate() {
  approvalDialogMode.value = 'create'
  approvalDialogError.value = ''
  Object.assign(approvalForm, { id: '', level: 1, name: '', amountMinYuan: '0', memberIds: [] })
  ensureMemberOptions()
  approvalDialogVisible.value = true
}
function openApprovalEdit(row: OrgApprovalGroup) {
  approvalDialogMode.value = 'edit'
  approvalDialogError.value = ''
  Object.assign(approvalForm, {
    id: row.id,
    level: row.level,
    name: row.name,
    amountMinYuan: (row.amountMin / 100).toFixed(2),
    memberIds: row.members.map((m) => m.userId),
  })
  ensureMemberOptions()
  approvalDialogVisible.value = true
}

async function submitApproval() {
  if (modalSaving.value) return
  const name = approvalForm.name.trim()
  const level = Number(approvalForm.level)
  if (!Number.isInteger(level) || level < 1 || level > 99) {
    approvalDialogError.value = '审批级别须为 1-99 的整数'
    return
  }
  if (!name) {
    approvalDialogError.value = '请输入审批组名称'
    return
  }
  const yuan = Number(approvalForm.amountMinYuan)
  if (!Number.isFinite(yuan) || yuan < 0) {
    approvalDialogError.value = '金额下限不能为负数'
    return
  }
  const amountMin = Math.round(yuan * 100)
  approvalDialogError.value = ''
  modalSaving.value = true
  try {
    const payload = { level, name, amountMin, memberIds: [...approvalForm.memberIds] }
    if (approvalDialogMode.value === 'create') {
      await createApprovalGroup(payload)
      ElMessage.success('审批组已创建')
    } else {
      await updateApprovalGroup(approvalForm.id, payload)
      ElMessage.success('审批组已更新')
    }
    approvalDialogVisible.value = false
    await loadApprovalGroups()
  } catch (e) {
    approvalDialogError.value = errText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

async function handleDeleteApproval(row: OrgApprovalGroup) {
  try {
    await ElMessageBox.confirm(
      `确认删除审批组「L${row.level} ${row.name}」？\n将同时移除该组全部成员配置。`,
      '删除确认',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteApprovalGroup(row.id)
    ElMessage.success('审批组已删除')
    await loadApprovalGroups()
  } catch (e) {
    ElMessage.error(errText(e, '删除失败'))
  }
}

// ---------------- 开票设置 ----------------
const invoice = ref<OrgInvoiceSettings | null>(null)
const invoiceLoaded = ref(false)
const invoiceLoading = ref(false)
const invoiceError = ref('')
const invoiceFormError = ref('')
const invoiceSaving = ref(false)
const invoiceForm = reactive({
  invoiceTitle: '',
  taxNo: '',
  bankName: '',
  bankAccount: '',
  bankAddress: '',
  taxRatePercent: '0',
  invoiceFlow: '',
})

function syncInvoiceForm(data: OrgInvoiceSettings | null) {
  invoice.value = data
  invoiceForm.invoiceTitle = data?.invoiceTitle ?? ''
  invoiceForm.taxNo = data?.taxNo ?? ''
  invoiceForm.bankName = data?.bankName ?? ''
  invoiceForm.bankAccount = data?.bankAccount ?? ''
  invoiceForm.bankAddress = data?.bankAddress ?? ''
  invoiceForm.taxRatePercent = data ? String((data.taxRate ?? 0) / 100) : '0'
  invoiceForm.invoiceFlow = data?.invoiceFlow ?? ''
}

async function loadInvoice() {
  invoiceLoading.value = true
  invoiceError.value = ''
  try {
    const res = await fetchInvoiceSettings()
    syncInvoiceForm(res ?? null)
    invoiceLoaded.value = true
  } catch (e) {
    invoiceError.value = errText(e, '加载失败')
  } finally {
    invoiceLoading.value = false
  }
}

async function submitInvoice() {
  if (invoiceSaving.value) return
  const invoiceTitle = invoiceForm.invoiceTitle.trim()
  const taxNo = invoiceForm.taxNo.trim()
  if (!invoiceTitle) {
    invoiceFormError.value = '请输入开票主体'
    return
  }
  if (!taxNo) {
    invoiceFormError.value = '请输入税号'
    return
  }
  const percent = Number(invoiceForm.taxRatePercent)
  if (!Number.isFinite(percent) || percent < 0 || percent > 100) {
    invoiceFormError.value = '税率百分比须为 0-100 的数字'
    return
  }
  invoiceFormError.value = ''
  invoiceSaving.value = true
  try {
    const res = await saveInvoiceSettings({
      invoiceTitle,
      taxNo,
      bankName: invoiceForm.bankName.trim() || null,
      bankAccount: invoiceForm.bankAccount.trim() || null,
      bankAddress: invoiceForm.bankAddress.trim() || null,
      taxRate: Math.round(percent * 100),
      invoiceFlow: invoiceForm.invoiceFlow.trim() || null,
    })
    syncInvoiceForm(res)
    ElMessage.success('开票设置已保存')
  } catch (e) {
    invoiceFormError.value = errText(e, '保存失败，请稍后重试')
  } finally {
    invoiceSaving.value = false
  }
}

// ---------------- 通知模板 ----------------
const notificationQuery = reactive({
  channel: '',
  triggerEvent: '',
  keyword: '',
  page: 1,
  pageSize: 10,
})
const notifications = reactive<{ list: OrgNotificationItem[]; total: number }>({ list: [], total: 0 })
const notificationLoading = ref(false)
const notificationLoaded = ref(false)
const notificationError = ref('')
let notificationSeq = 0

async function loadNotifications() {
  const seq = ++notificationSeq
  notificationLoading.value = true
  notificationError.value = ''
  try {
    const res = await fetchNotificationTemplates({ ...notificationQuery })
    if (seq !== notificationSeq) return
    notifications.list = res.list
    notifications.total = res.total
    notificationLoaded.value = true
  } catch (e) {
    if (seq === notificationSeq) notificationError.value = errText(e, '加载失败')
  } finally {
    if (seq === notificationSeq) notificationLoading.value = false
  }
}
function reloadNotifications() {
  notificationQuery.page = 1
  loadNotifications()
}
function resetNotificationQuery() {
  notificationQuery.channel = ''
  notificationQuery.triggerEvent = ''
  notificationQuery.keyword = ''
  reloadNotifications()
}
function onNotificationPageChange(page: number) {
  notificationQuery.page = page
  loadNotifications()
}
function onNotificationSizeChange(size: number) {
  notificationQuery.pageSize = size
  notificationQuery.page = 1
  loadNotifications()
}

const notificationDialogVisible = ref(false)
const notificationDialogMode = ref<'create' | 'edit'>('create')
const notificationDialogError = ref('')
const notificationForm = reactive({
  id: '',
  channel: 'SMS',
  triggerEvent: '',
  content: '',
  status: 1,
})

function openNotificationCreate() {
  notificationDialogMode.value = 'create'
  notificationDialogError.value = ''
  Object.assign(notificationForm, { id: '', channel: 'SMS', triggerEvent: '', content: '', status: 1 })
  notificationDialogVisible.value = true
}
function openNotificationEdit(row: OrgNotificationItem) {
  notificationDialogMode.value = 'edit'
  notificationDialogError.value = ''
  Object.assign(notificationForm, {
    id: row.id,
    channel: row.channel,
    triggerEvent: row.triggerEvent,
    content: row.content,
    status: row.status === 0 ? 0 : 1,
  })
  notificationDialogVisible.value = true
}

async function submitNotification() {
  if (modalSaving.value) return
  const triggerEvent = notificationForm.triggerEvent.trim()
  const content = notificationForm.content.trim()
  if (!triggerEvent) {
    notificationDialogError.value = '请输入触发事件'
    return
  }
  if (!content) {
    notificationDialogError.value = '请输入模板内容'
    return
  }
  notificationDialogError.value = ''
  modalSaving.value = true
  try {
    const payload = {
      channel: notificationForm.channel,
      triggerEvent,
      content,
      status: notificationForm.status,
    }
    if (notificationDialogMode.value === 'create') {
      await createNotificationTemplate(payload)
      notificationQuery.page = 1
      ElMessage.success('通知模板已创建')
    } else {
      await updateNotificationTemplate(notificationForm.id, payload)
      ElMessage.success('通知模板已更新')
    }
    notificationDialogVisible.value = false
    await loadNotifications()
  } catch (e) {
    notificationDialogError.value = errText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

async function handleDeleteNotification(row: OrgNotificationItem) {
  try {
    await ElMessageBox.confirm(
      `确认删除通知模板「${channelLabel(row.channel)} / ${row.triggerEvent}」？`,
      '删除确认',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteNotificationTemplate(row.id)
    ElMessage.success('通知模板已删除')
    await loadNotifications()
  } catch (e) {
    ElMessage.error(errText(e, '删除失败'))
  }
}

// ---------------- 合规资料 ----------------
const complianceQuery = reactive({
  docType: '',
  keyword: '',
  page: 1,
  pageSize: 10,
})
const complianceDocs = reactive<{ list: OrgComplianceItem[]; total: number }>({ list: [], total: 0 })
const complianceLoading = ref(false)
const complianceLoaded = ref(false)
const complianceError = ref('')
let complianceSeq = 0

async function loadCompliance() {
  const seq = ++complianceSeq
  complianceLoading.value = true
  complianceError.value = ''
  try {
    const res = await fetchComplianceDocuments({ ...complianceQuery })
    if (seq !== complianceSeq) return
    complianceDocs.list = res.list
    complianceDocs.total = res.total
    complianceLoaded.value = true
  } catch (e) {
    if (seq === complianceSeq) complianceError.value = errText(e, '加载失败')
  } finally {
    if (seq === complianceSeq) complianceLoading.value = false
  }
}
function reloadCompliance() {
  complianceQuery.page = 1
  loadCompliance()
}
function resetComplianceQuery() {
  complianceQuery.docType = ''
  complianceQuery.keyword = ''
  reloadCompliance()
}
function onCompliancePageChange(page: number) {
  complianceQuery.page = page
  loadCompliance()
}
function onComplianceSizeChange(size: number) {
  complianceQuery.pageSize = size
  complianceQuery.page = 1
  loadCompliance()
}

const complianceDialogVisible = ref(false)
const complianceDialogError = ref('')
const complianceForm = reactive({
  docType: '营业执照',
  fileName: '',
  fileUrl: '',
  expireDate: '',
})

function openComplianceCreate() {
  complianceDialogError.value = ''
  Object.assign(complianceForm, { docType: '营业执照', fileName: '', fileUrl: '', expireDate: '' })
  complianceDialogVisible.value = true
}

async function submitCompliance() {
  if (modalSaving.value) return
  const docType = complianceForm.docType.trim()
  const fileName = complianceForm.fileName.trim()
  const fileUrl = complianceForm.fileUrl.trim()
  if (!docType) {
    complianceDialogError.value = '请选择或输入资料类型'
    return
  }
  if (!fileName) {
    complianceDialogError.value = '请输入文件名称'
    return
  }
  if (!fileUrl) {
    complianceDialogError.value = '请输入文件 URL'
    return
  }
  complianceDialogError.value = ''
  modalSaving.value = true
  try {
    await createComplianceDocument({
      docType,
      fileName,
      fileUrl,
      expireDate: complianceForm.expireDate || null,
    })
    complianceDialogVisible.value = false
    complianceQuery.page = 1
    ElMessage.success('合规资料已新增')
    await loadCompliance()
  } catch (e) {
    complianceDialogError.value = errText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

async function handleDeleteCompliance(row: OrgComplianceItem) {
  try {
    await ElMessageBox.confirm(
      `确认删除合规资料「${row.docType} / ${row.fileName}」？`,
      '删除确认',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteComplianceDocument(row.id)
    ElMessage.success('合规资料已删除')
    await loadCompliance()
  } catch (e) {
    ElMessage.error(errText(e, '删除失败'))
  }
}

// ---------------- 登录日志 ----------------
const loginQuery = reactive({
  username: '',
  result: '',
  startDate: '',
  endDate: '',
  page: 1,
  pageSize: 10,
})
const loginLogs = reactive<{ list: OrgLoginLogItem[]; total: number }>({ list: [], total: 0 })
const loginLoading = ref(false)
const loginLoaded = ref(false)
const loginError = ref('')
let loginSeq = 0

async function loadLoginLogs() {
  const seq = ++loginSeq
  loginLoading.value = true
  loginError.value = ''
  try {
    const res = await fetchLoginLogs({ ...loginQuery })
    if (seq !== loginSeq) return
    loginLogs.list = res.list
    loginLogs.total = res.total
    loginLoaded.value = true
  } catch (e) {
    if (seq === loginSeq) loginError.value = errText(e, '加载失败')
  } finally {
    if (seq === loginSeq) loginLoading.value = false
  }
}
function reloadLoginLogs() {
  loginQuery.page = 1
  loadLoginLogs()
}
function resetLoginQuery() {
  loginQuery.username = ''
  loginQuery.result = ''
  loginQuery.startDate = ''
  loginQuery.endDate = ''
  reloadLoginLogs()
}
function onLoginPageChange(page: number) {
  loginQuery.page = page
  loadLoginLogs()
}
function onLoginSizeChange(size: number) {
  loginQuery.pageSize = size
  loginQuery.page = 1
  loadLoginLogs()
}

// ---------------- 审计日志 ----------------
const auditQuery = reactive({
  actorId: '',
  action: '',
  resourceType: '',
  result: '',
  startDate: '',
  endDate: '',
  page: 1,
  pageSize: 10,
})
const auditLogs = reactive<{ list: OrgAuditLogItem[]; total: number }>({ list: [], total: 0 })
const auditLoading = ref(false)
const auditLoaded = ref(false)
const auditError = ref('')
let auditSeq = 0

async function loadAuditLogs() {
  const seq = ++auditSeq
  auditLoading.value = true
  auditError.value = ''
  try {
    const res = await fetchAuditLogs({ ...auditQuery })
    if (seq !== auditSeq) return
    auditLogs.list = res.list
    auditLogs.total = res.total
    auditLoaded.value = true
  } catch (e) {
    if (seq === auditSeq) auditError.value = errText(e, '加载失败')
  } finally {
    if (seq === auditSeq) auditLoading.value = false
  }
}
function reloadAuditLogs() {
  auditQuery.page = 1
  loadAuditLogs()
}
function resetAuditQuery() {
  auditQuery.actorId = ''
  auditQuery.action = ''
  auditQuery.resourceType = ''
  auditQuery.result = ''
  auditQuery.startDate = ''
  auditQuery.endDate = ''
  reloadAuditLogs()
}
function onAuditPageChange(page: number) {
  auditQuery.page = page
  loadAuditLogs()
}
function onAuditSizeChange(size: number) {
  auditQuery.pageSize = size
  auditQuery.page = 1
  loadAuditLogs()
}

// ---------------- 系统设置 ----------------
interface SettingRow {
  configKey: string
  configValue: string
  updatedBy?: string | null
  isNew?: boolean
}
const settingRows = ref<SettingRow[]>([])
const settingsLoaded = ref(false)
const settingsLoading = ref(false)
const settingsError = ref('')
const settingsSaving = ref(false)
const settingsFormError = ref('')

async function loadSettings() {
  settingsLoading.value = true
  settingsError.value = ''
  try {
    const res = await fetchOrgSettings()
    settingRows.value = res.map((s) => ({
      configKey: s.configKey,
      configValue: s.configValue ?? '',
      updatedBy: s.updatedBy ?? null,
      isNew: false,
    }))
    settingsLoaded.value = true
  } catch (e) {
    settingsError.value = errText(e, '加载失败')
  } finally {
    settingsLoading.value = false
  }
}
function addSettingRow() {
  settingsFormError.value = ''
  settingRows.value.push({ configKey: '', configValue: '', updatedBy: null, isNew: true })
}
function removeSettingRow(index: number) {
  if (index >= 0 && index < settingRows.value.length) {
    settingRows.value.splice(index, 1)
  }
}

async function submitSettings() {
  if (settingsSaving.value) return
  const items: { configKey: string; configValue: string | null }[] = []
  const seen = new Set<string>()
  for (const row of settingRows.value) {
    const key = row.configKey.trim()
    if (!key) {
      settingsFormError.value = '配置键不能为空'
      return
    }
    if (key.length > 64) {
      settingsFormError.value = `配置键长度不能超过 64：${key}`
      return
    }
    if (seen.has(key)) {
      settingsFormError.value = `配置键重复：${key}`
      return
    }
    seen.add(key)
    items.push({ configKey: key, configValue: row.configValue })
  }
  settingsFormError.value = ''
  settingsSaving.value = true
  try {
    await saveOrgSettings(items)
    ElMessage.success('系统设置已保存')
    await loadSettings()
  } catch (e) {
    settingsFormError.value = errText(e, '保存失败，请稍后重试')
  } finally {
    settingsSaving.value = false
  }
}

// ---------------- 数据字典（静态枚举） ----------------
const dictSections = [
  {
    title: '账号状态 status',
    items: [
      { key: '1', label: '启用', desc: '可登录并持有对应权限' },
      { key: '0', label: '停用', desc: '禁止登录，旧令牌立即失效' },
    ],
  },
  {
    title: '角色所属端 portal',
    items: [
      { key: 'ADMIN', label: '管理后台', desc: '登录入口 X-Portal=ADMIN' },
      { key: 'STORE', label: '门店终端', desc: '登录入口 X-Portal=STORE' },
    ],
  },
  {
    title: '数据范围 scopeType',
    items: [
      { key: 'ALL_GROUP', label: '全集团', desc: 'scopeIds 留空' },
      { key: 'REGION', label: '区域', desc: 'scopeIds 填区域编码列表' },
      { key: 'PLATFORM_ENTITY', label: '平台主体', desc: 'scopeIds 填主体编码列表' },
      { key: 'STORE', label: '本门店', desc: 'scopeIds 填门店 ID 列表' },
    ],
  },
  {
    title: '通知渠道 channel',
    items: [
      { key: 'SMS', label: '短信', desc: '' },
      { key: 'EMAIL', label: '邮件', desc: '' },
      { key: 'WECOM', label: '企业微信', desc: '' },
    ],
  },
  {
    title: '通知模板状态 status',
    items: [
      { key: '1', label: '启用', desc: '参与通知发送' },
      { key: '0', label: '停用', desc: '不参与发送' },
    ],
  },
  {
    title: '合规资料类型 docType',
    items: docTypeOptions.map((t) => ({ key: t, label: t, desc: '可按需自定义' })),
  },
  {
    title: '审计结果 result',
    items: [
      { key: 'SUCCESS', label: '成功', desc: '写操作成功留痕' },
      { key: 'DENY', label: '拒绝', desc: '如 SoD 互斥命中（deny_code=20005）' },
    ],
  },
  {
    title: '开票税率 taxRate',
    items: [
      { key: '600', label: '6%', desc: '万分比整数，页面按 % 输入换算' },
      { key: '1300', label: '13%', desc: '万分比整数，页面按 % 输入换算' },
    ],
  },
]

onMounted(() => {
  loadTab(activeTab.value)
})
</script>

<style scoped>
.org-view {
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.eyebrow {
  display: inline-block;
  font-size: 11px;
  letter-spacing: 1px;
  color: var(--ink-faint);
  margin-bottom: 6px;
}
h2 {
  font-family: var(--font-serif);
  font-size: 22px;
  font-weight: 500;
  margin: 0 0 4px;
}
.page-head p {
  margin: 0;
  font-size: 12px;
  color: var(--ink-soft);
}

.org-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  border-bottom: 1px solid var(--line);
}
.org-tab {
  font-family: var(--font-sans);
  font-size: 13px;
  color: var(--ink-soft);
  background: transparent;
  border: none;
  border-bottom: 2px solid transparent;
  padding: 8px 12px;
  cursor: pointer;
  white-space: nowrap;
}
.org-tab.active {
  color: var(--cinnabar);
  border-bottom-color: var(--cinnabar);
  font-weight: 600;
}

.filter-bar {
  padding: 12px 14px;
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
}
.filter-btn {
  width: 84px;
  flex: 0 0 auto;
  margin: 0;
}
.add-btn {
  margin-left: auto;
  margin-right: 0;
}
.bar-hint {
  font-size: 12px;
  color: var(--ink-soft);
  line-height: 1.6;
}
.bar-actions {
  margin-left: auto;
  display: flex;
  gap: 8px;
}
.table-card {
  padding: 12px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding-top: 12px;
}
.mono {
  font-family: ui-monospace, 'SFMono-Regular', Menlo, monospace;
  font-size: 12px;
  color: var(--ink-soft);
}
.strong {
  font-weight: 600;
}
.muted {
  color: var(--ink-faint);
  font-size: 11px;
}
.role-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.row-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
}
.tag {
  display: inline-block;
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 10px;
  border: 1px solid var(--line);
  white-space: nowrap;
}
.st-on {
  color: #3f8f78;
  background: #e2f0e9;
  border-color: #3f8f78;
}
.st-off {
  color: var(--ink-faint);
  background: var(--paper-deep);
  border-color: var(--line);
}
.st-warn {
  color: #a5741f;
  background: #faf0d8;
  border-color: #c08a2e;
}
.st-err {
  color: var(--cinnabar);
  background: var(--cinnabar-soft, #f7e6e2);
  border-color: var(--cinnabar);
}

.loading-state,
.empty-state,
.err-state {
  padding: 32px;
  text-align: center;
  color: var(--ink-soft);
  font-size: 13px;
}
.empty-mark {
  font-size: 30px;
  color: var(--line-strong);
  margin-bottom: 8px;
}
.empty-state p {
  margin: 0 0 6px;
  font-size: 14px;
}
.empty-state small {
  color: var(--ink-faint);
  font-size: 11px;
  display: block;
  margin-bottom: 10px;
}

.dialog-state {
  padding: 24px 0;
  text-align: center;
  font-size: 13px;
  color: var(--ink-soft);
}
.dialog-state.err {
  color: var(--cinnabar);
}
.form-error {
  font-size: 12px;
  color: var(--danger);
  background: rgba(178, 58, 46, 0.08);
  border: 1px solid var(--danger);
  border-radius: 4px;
  padding: 8px 10px;
  margin-bottom: 12px;
}
.form-hint {
  font-size: 11px;
  color: var(--ink-faint);
  line-height: 1.6;
  margin: 0 0 12px;
}
.field-hint {
  font-size: 11px;
  color: var(--ink-faint);
  margin-left: 10px;
}
.field-hint.err {
  color: var(--cinnabar);
  margin-left: 0;
}

.form-card {
  padding: 16px 18px;
}
.card-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 12px;
}
.card-head strong {
  font-family: var(--font-serif);
  font-size: 15px;
  font-weight: 600;
}
.card-head p {
  margin: 4px 0 0;
}
.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px 20px;
  margin: 8px 0 16px;
}
.form-grid label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  color: var(--ink-soft);
}
.form-grid label.span-2 {
  grid-column: 1 / -1;
}
.req {
  color: var(--cinnabar);
  font-style: normal;
}
.card-actions {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 10px;
  padding-top: 12px;
  border-top: 1px dashed var(--line);
}

.perm-groups {
  display: flex;
  flex-direction: column;
  gap: 14px;
  max-height: 60vh;
  overflow: auto;
}
.perm-group h4 {
  margin: 0 0 8px;
  font-family: var(--font-serif);
  font-size: 13px;
  font-weight: 600;
}
.perm-group h4 small {
  font-family: var(--font-sans);
  font-size: 11px;
  font-weight: 400;
  color: var(--ink-faint);
  margin-left: 6px;
}
.perm-list {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px 12px;
}
.perm-item {
  border: 1px solid var(--line);
  border-radius: 4px;
  padding: 6px 8px;
  background: var(--paper);
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.perm-name {
  font-size: 12px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}

.dict-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}
.dict-card {
  padding: 14px 16px;
}
.dict-card h4 {
  margin: 0 0 10px;
  font-family: var(--font-serif);
  font-size: 14px;
  font-weight: 600;
}
.dict-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}
.dict-table th {
  text-align: left;
  font-weight: 500;
  font-size: 11px;
  color: var(--ink-soft);
  padding: 6px 8px;
  border-bottom: 1px solid var(--line);
}
.dict-table td {
  padding: 6px 8px;
  border-bottom: 1px dashed var(--line);
  vertical-align: top;
}
.dict-table tr:last-child td {
  border-bottom: none;
}

@media (max-width: 1100px) {
  .form-grid,
  .perm-list,
  .dict-grid {
    grid-template-columns: 1fr;
  }
}
</style>
