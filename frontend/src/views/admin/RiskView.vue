<template>
  <div class="risk-view">
    <div class="page-head">
      <div>
        <span class="eyebrow">Risk · 10</span>
        <h2>风控预警</h2>
        <p>风控规则、预警事件与黑白名单统一管理 · 冻结仅写入名单并标记预警，不修改会员 / 员工账号</p>
      </div>
    </div>

    <div v-if="availableTabs.length === 0" class="paper-card empty-state">
      <div class="empty-mark">◇</div>
      <p>暂无访问权限</p>
      <small>当前账号没有风控预警模块的查看权限。</small>
    </div>

    <template v-else>
      <div class="risk-tabs">
        <button
          v-for="tab in availableTabs"
          :key="tab.key"
          type="button"
          class="risk-tab"
          :class="{ active: activeTab === tab.key }"
          @click="switchTab(tab.key)"
        >
          {{ tab.label }}
        </button>
      </div>

      <!-- ============ 预警事件 ============ -->
      <template v-if="activeTab === 'alert'">
        <div class="filter-bar paper-card">
          <el-select v-model="alertQuery.level" placeholder="预警级别" clearable style="width: 130px">
            <el-option label="警告 WARN" value="WARN" />
            <el-option label="错误 ERROR" value="ERROR" />
            <el-option label="严重 CRITICAL" value="CRITICAL" />
          </el-select>
          <el-select v-model="alertQuery.handleStatus" placeholder="处理状态" clearable style="width: 130px">
            <el-option label="待处理" value="PENDING" />
            <el-option label="已处理" value="HANDLED" />
            <el-option label="已忽略" value="IGNORED" />
          </el-select>
          <el-date-picker
            v-model="alertQuery.startDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="开始日期"
            clearable
            style="width: 150px"
          />
          <el-date-picker
            v-model="alertQuery.endDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="结束日期"
            clearable
            style="width: 150px"
          />
          <el-input
            v-model="alertQuery.keyword"
            placeholder="规则 / 目标 / 订单号 / 详情"
            clearable
            style="width: 220px"
            @keyup.enter="reloadAlerts"
          />
          <el-button type="primary" class="filter-btn" @click="reloadAlerts">查询</el-button>
          <el-button class="filter-btn" @click="resetAlertQuery">重置</el-button>
        </div>

        <div v-if="alertError" class="paper-card err-state">
          加载失败：{{ alertError }}
          <el-button link type="primary" @click="loadAlerts">重试</el-button>
        </div>
        <div v-else-if="alertLoading && !alertLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="alertLoaded && alerts.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无预警事件</p>
          <small>可调整筛选条件后重试，或执行 backend/sql/seed-demo-risk.sql 载入演示数据。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="alerts.list" stripe border size="small">
            <el-table-column prop="createdAt" label="预警时间" width="160" />
            <el-table-column label="级别" width="90">
              <template #default="{ row }">
                <span class="tag" :class="levelClass(row.level)">{{ levelLabel(row.level) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="规则名称" min-width="130">
              <template #default="{ row }">{{ row.ruleName || row.ruleId || '—' }}</template>
            </el-table-column>
            <el-table-column label="目标" min-width="150">
              <template #default="{ row }">
                <span class="mono">{{ targetText(row) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="订单号" min-width="140">
              <template #default="{ row }"><span class="mono">{{ row.orderId || '—' }}</span></template>
            </el-table-column>
            <el-table-column prop="detail" label="详情" min-width="220" show-overflow-tooltip />
            <el-table-column label="处理状态" width="96">
              <template #default="{ row }">
                <span class="tag" :class="handleClass(row.handleStatus)">{{ handleLabel(row.handleStatus) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="处理人 / 时间" min-width="150">
              <template #default="{ row }">
                <template v-if="row.handleStatus === 'PENDING'">
                  <span class="muted">—</span>
                </template>
                <template v-else>
                  <div>{{ row.handledByName || row.handledBy || '—' }}</div>
                  <div class="muted">{{ row.handledAt || '—' }}</div>
                </template>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="210" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button link type="primary" size="small" @click="openAlertDetail(row)">详情</el-button>
                  <el-button
                    v-if="canAck && row.handleStatus === 'PENDING'"
                    link
                    type="primary"
                    size="small"
                    @click="openAck(row)"
                  >确认处理</el-button>
                  <el-button
                    v-if="canFreeze && row.handleStatus === 'PENDING'"
                    link
                    type="danger"
                    size="small"
                    @click="handleFreeze(row)"
                  >冻结</el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="alertQuery.page"
              :page-size="alertQuery.pageSize"
              :total="alerts.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onAlertPageChange"
              @size-change="onAlertSizeChange"
            />
          </div>
        </div>
      </template>

      <!-- ============ 风控规则 ============ -->
      <template v-else-if="activeTab === 'rule'">
        <div class="filter-bar paper-card">
          <el-input
            v-model="ruleQuery.keyword"
            placeholder="规则名称 / 场景 / 触发条件"
            clearable
            style="width: 230px"
            @keyup.enter="reloadRules"
          />
          <el-select v-model="ruleQuery.status" placeholder="状态" clearable style="width: 120px">
            <el-option label="启用" :value="1" />
            <el-option label="停用" :value="0" />
          </el-select>
          <el-select v-model="ruleQuery.alertLevel" placeholder="预警级别" clearable style="width: 130px">
            <el-option label="警告 WARN" value="WARN" />
            <el-option label="错误 ERROR" value="ERROR" />
            <el-option label="严重 CRITICAL" value="CRITICAL" />
          </el-select>
          <el-button type="primary" class="filter-btn" @click="reloadRules">查询</el-button>
          <el-button class="filter-btn" @click="resetRuleQuery">重置</el-button>
          <el-button v-if="canRuleEdit" type="primary" class="add-btn" @click="openRuleCreate">
            + 新增规则
          </el-button>
        </div>

        <div v-if="ruleError" class="paper-card err-state">
          加载失败：{{ ruleError }}
          <el-button link type="primary" @click="loadRules">重试</el-button>
        </div>
        <div v-else-if="ruleLoading && !ruleLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="ruleLoaded && rules.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无风控规则</p>
          <small>可点击「新增规则」创建，或执行 backend/sql/seed-demo-risk.sql 载入演示数据。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="rules.list" stripe border size="small">
            <el-table-column label="规则名称" min-width="150">
              <template #default="{ row }"><span class="strong">{{ row.name }}</span></template>
            </el-table-column>
            <el-table-column prop="scenario" label="风控场景" width="120" />
            <el-table-column prop="conditionThreshold" label="触发条件 / 阈值" min-width="240" show-overflow-tooltip />
            <el-table-column label="预警级别" width="96">
              <template #default="{ row }">
                <span class="tag" :class="levelClass(row.alertLevel)">{{ levelLabel(row.alertLevel) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <span class="tag" :class="row.status === 1 ? 'st-on' : 'st-off'">
                  {{ row.status === 1 ? '启用' : '停用' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="创建时间" width="160" />
            <el-table-column label="操作" width="180" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button v-if="canRuleEdit" link type="primary" size="small" @click="openRuleEdit(row)">
                    编辑
                  </el-button>
                  <el-button v-if="canRuleEdit" link type="primary" size="small" @click="toggleRuleStatus(row)">
                    {{ row.status === 1 ? '停用' : '启用' }}
                  </el-button>
                  <el-button v-if="canRuleEdit" link type="danger" size="small" @click="handleDeleteRule(row)">
                    删除
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="ruleQuery.page"
              :page-size="ruleQuery.pageSize"
              :total="rules.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onRulePageChange"
              @size-change="onRuleSizeChange"
            />
          </div>
        </div>
      </template>

      <!-- ============ 黑白名单 ============ -->
      <template v-else-if="activeTab === 'list'">
        <div class="filter-bar paper-card">
          <el-select v-model="listQuery.listType" placeholder="名单类型" clearable style="width: 130px">
            <el-option label="黑名单" value="BLACK" />
            <el-option label="白名单" value="WHITE" />
          </el-select>
          <el-select v-model="listQuery.objectType" placeholder="对象类型" clearable style="width: 140px">
            <el-option label="会员" value="MEMBER" />
            <el-option label="员工 / 用户" value="USER" />
            <el-option label="手机号" value="PHONE" />
            <el-option label="设备" value="DEVICE" />
          </el-select>
          <el-input
            v-model="listQuery.keyword"
            placeholder="对象值 / 原因"
            clearable
            style="width: 220px"
            @keyup.enter="reloadLists"
          />
          <el-button type="primary" class="filter-btn" @click="reloadLists">查询</el-button>
          <el-button class="filter-btn" @click="resetListQuery">重置</el-button>
          <el-button v-if="canListEdit" type="primary" class="add-btn" @click="openListCreate">
            + 新增名单
          </el-button>
        </div>

        <div v-if="listError" class="paper-card err-state">
          加载失败：{{ listError }}
          <el-button link type="primary" @click="loadLists">重试</el-button>
        </div>
        <div v-else-if="listLoading && !listLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="listLoaded && lists.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无黑白名单记录</p>
          <small>可点击「新增名单」添加，或执行 backend/sql/seed-demo-risk.sql 载入演示数据。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="lists.list" stripe border size="small">
            <el-table-column label="名单类型" width="96">
              <template #default="{ row }">
                <span class="tag" :class="row.listType === 'BLACK' ? 'st-err' : 'st-on'">
                  {{ row.listType === 'BLACK' ? '黑名单' : '白名单' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="对象类型" width="110">
              <template #default="{ row }">{{ objectTypeLabel(row.objectType) }}</template>
            </el-table-column>
            <el-table-column label="对象值" min-width="150">
              <template #default="{ row }"><span class="mono">{{ row.objectValue }}</span></template>
            </el-table-column>
            <el-table-column prop="reason" label="原因" min-width="220" show-overflow-tooltip />
            <el-table-column label="到期时间" width="160">
              <template #default="{ row }">{{ row.expireAt || '永久' }}</template>
            </el-table-column>
            <el-table-column label="创建人" width="110">
              <template #default="{ row }">{{ row.createdByName || row.createdBy || '—' }}</template>
            </el-table-column>
            <el-table-column prop="createdAt" label="创建时间" width="160" />
            <el-table-column label="操作" width="140" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button v-if="canListEdit" link type="primary" size="small" @click="openListEdit(row)">
                    编辑
                  </el-button>
                  <el-button v-if="canListEdit" link type="danger" size="small" @click="handleDeleteList(row)">
                    删除
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="listQuery.page"
              :page-size="listQuery.pageSize"
              :total="lists.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onListPageChange"
              @size-change="onListSizeChange"
            />
          </div>
        </div>
      </template>
    </template>

    <!-- 预警详情 -->
    <el-dialog v-model="detailVisible" title="预警详情" width="620px">
      <div v-if="detailLoading" class="dialog-state">加载中…</div>
      <div v-else-if="detailError" class="dialog-state err">
        加载失败：{{ detailError }}
        <el-button link type="primary" @click="retryDetail">重试</el-button>
      </div>
      <template v-else-if="detailAlert">
        <div class="detail-grid">
          <div><span class="detail-label">预警 ID</span><span class="mono">{{ detailAlert.id }}</span></div>
          <div><span class="detail-label">规则名称</span><span>{{ detailAlert.ruleName || detailAlert.ruleId || '—' }}</span></div>
          <div>
            <span class="detail-label">预警级别</span>
            <span><span class="tag" :class="levelClass(detailAlert.level)">{{ levelLabel(detailAlert.level) }}</span></span>
          </div>
          <div>
            <span class="detail-label">处理状态</span>
            <span><span class="tag" :class="handleClass(detailAlert.handleStatus)">{{ handleLabel(detailAlert.handleStatus) }}</span></span>
          </div>
          <div><span class="detail-label">目标类型</span><span>{{ objectTypeLabel(detailAlert.targetType) }}</span></div>
          <div><span class="detail-label">目标值</span><span class="mono">{{ detailAlert.targetId || '—' }}</span></div>
          <div><span class="detail-label">关联订单</span><span class="mono">{{ detailAlert.orderId || '—' }}</span></div>
          <div><span class="detail-label">处理人</span><span>{{ detailAlert.handledByName || detailAlert.handledBy || '—' }}</span></div>
          <div><span class="detail-label">处理时间</span><span>{{ detailAlert.handledAt || '—' }}</span></div>
          <div><span class="detail-label">预警时间</span><span>{{ detailAlert.createdAt || '—' }}</span></div>
          <div class="span-2"><span class="detail-label">详情</span><span class="detail-text">{{ detailAlert.detail || '—' }}</span></div>
        </div>
        <div v-if="canAck || canFreeze" class="dialog-actions">
          <el-button
            v-if="canAck && detailAlert.handleStatus === 'PENDING'"
            type="primary"
            size="small"
            @click="openAckFromDetail"
          >确认处理</el-button>
          <el-button
            v-if="canFreeze && detailAlert.handleStatus === 'PENDING'"
            type="danger"
            size="small"
            @click="freezeFromDetail"
          >冻结目标</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 确认处理 -->
    <el-dialog v-model="ackVisible" title="确认处理预警" width="480px">
      <div v-if="ackError" class="form-error">{{ ackError }}</div>
      <div v-if="ackTarget" class="ack-summary">
        <div><span class="detail-label">预警规则</span><span>{{ ackTarget.ruleName || ackTarget.ruleId || '—' }}</span></div>
        <div><span class="detail-label">目标</span><span class="mono">{{ targetText(ackTarget) }}</span></div>
      </div>
      <el-form label-width="86px" @submit.prevent>
        <el-form-item label="处理结果" required>
          <el-radio-group v-model="ackForm.handleStatus">
            <el-radio value="HANDLED">已处理 HANDLED</el-radio>
            <el-radio value="IGNORED">已忽略 IGNORED</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="处理备注">
          <el-input
            v-model="ackForm.remark"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="选填，将拼接到预警详情中"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ackVisible = false">取消</el-button>
        <el-button type="primary" :loading="modalSaving" @click="submitAck">确认提交</el-button>
      </template>
    </el-dialog>

    <!-- 规则新增 / 编辑 -->
    <el-dialog v-model="ruleDialogVisible" :title="ruleDialogMode === 'create' ? '新增风控规则' : '编辑风控规则'" width="520px">
      <div v-if="ruleDialogError" class="form-error">{{ ruleDialogError }}</div>
      <el-form label-width="92px" @submit.prevent>
        <el-form-item label="规则名称" required>
          <el-input v-model="ruleForm.name" maxlength="64" placeholder="如：大额交易预警" />
        </el-form-item>
        <el-form-item label="风控场景" required>
          <el-input v-model="ruleForm.scenario" maxlength="64" placeholder="如：大额支付" />
        </el-form-item>
        <el-form-item label="触发条件" required>
          <el-input
            v-model="ruleForm.conditionThreshold"
            maxlength="255"
            placeholder="如：单笔交易金额 >= 5000 元"
          />
        </el-form-item>
        <el-form-item label="预警级别" required>
          <el-select v-model="ruleForm.alertLevel" style="width: 100%">
            <el-option label="警告 WARN" value="WARN" />
            <el-option label="错误 ERROR" value="ERROR" />
            <el-option label="严重 CRITICAL" value="CRITICAL" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="ruleForm.status">
            <el-radio :value="1">启用</el-radio>
            <el-radio :value="0">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ruleDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="modalSaving" @click="submitRule">保存</el-button>
      </template>
    </el-dialog>

    <!-- 名单新增 / 编辑 -->
    <el-dialog
      v-model="listDialogVisible"
      :title="listDialogMode === 'create' ? '新增黑白名单' : '编辑黑白名单'"
      width="520px"
    >
      <div v-if="listDialogError" class="form-error">{{ listDialogError }}</div>
      <el-form label-width="92px" @submit.prevent>
        <el-form-item label="名单类型" required>
          <el-radio-group v-model="listForm.listType">
            <el-radio value="BLACK">黑名单 BLACK</el-radio>
            <el-radio value="WHITE">白名单 WHITE</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="对象类型" required>
          <el-select v-model="listForm.objectType" style="width: 100%">
            <el-option label="会员 MEMBER" value="MEMBER" />
            <el-option label="员工 / 用户 USER" value="USER" />
            <el-option label="手机号 PHONE" value="PHONE" />
            <el-option label="设备 DEVICE" value="DEVICE" />
          </el-select>
        </el-form-item>
        <el-form-item label="对象值" required>
          <el-input v-model="listForm.objectValue" maxlength="128" placeholder="如：会员 ID / 手机号 / 设备编号" />
        </el-form-item>
        <el-form-item label="原因">
          <el-input
            v-model="listForm.reason"
            type="textarea"
            :rows="2"
            maxlength="255"
            show-word-limit
            placeholder="选填，加入名单原因"
          />
        </el-form-item>
        <el-form-item label="到期时间">
          <el-date-picker
            v-model="listForm.expireAt"
            type="datetime"
            value-format="YYYY-MM-DD HH:mm:ss"
            placeholder="留空为永久有效"
            clearable
            style="width: 100%"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="listDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="modalSaving" @click="submitList">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { can } from '@/api/auth'
import {
  fetchAdminRiskRules,
  createAdminRiskRule,
  updateAdminRiskRule,
  updateAdminRiskRuleStatus,
  deleteAdminRiskRule,
  fetchAdminRiskAlerts,
  fetchAdminRiskAlert,
  ackAdminRiskAlert,
  freezeAdminRiskAlert,
  fetchAdminRiskLists,
  createAdminRiskList,
  updateAdminRiskList,
  deleteAdminRiskList,
  type RiskRuleItem,
  type RiskAlertItem,
  type RiskListItem,
  type RiskHandleStatus,
} from '@/api/adminRisk'

type TabKey = 'alert' | 'rule' | 'list'

const canEventView = can('risk:event:view')
const canRuleEdit = can('risk:rule:edit')
const canAck = can('risk:alert:ack')
const canFreeze = can('risk:account:freeze')
const canListView = can('risk:list:view')
const canListEdit = can('risk:list:edit')

const availableTabs = computed<{ key: TabKey; label: string }[]>(() => {
  const tabs: { key: TabKey; label: string }[] = []
  if (canEventView) tabs.push({ key: 'alert', label: '预警事件' })
  if (canRuleEdit) tabs.push({ key: 'rule', label: '风控规则' })
  if (canListView) tabs.push({ key: 'list', label: '黑白名单' })
  return tabs
})
const activeTab = ref<TabKey>(availableTabs.value[0]?.key ?? 'alert')

function switchTab(tab: TabKey) {
  if (activeTab.value === tab) return
  activeTab.value = tab
  if (tab === 'alert' && !alertLoaded.value && !alertError.value) loadAlerts()
  if (tab === 'rule' && !ruleLoaded.value && !ruleError.value) loadRules()
  if (tab === 'list' && !listLoaded.value && !listError.value) loadLists()
}

const modalSaving = ref(false)

// ---------------- 展示映射 ----------------
const LEVEL_LABELS: Record<string, string> = { WARN: '警告', ERROR: '错误', CRITICAL: '严重' }
const HANDLE_LABELS: Record<string, string> = { PENDING: '待处理', HANDLED: '已处理', IGNORED: '已忽略' }
const OBJECT_LABELS: Record<string, string> = {
  MEMBER: '会员',
  USER: '员工 / 用户',
  PHONE: '手机号',
  DEVICE: '设备',
}
function levelLabel(level: string | null | undefined): string {
  return level ? LEVEL_LABELS[level] ?? level : '—'
}
function levelClass(level: string | null | undefined): string {
  if (level === 'CRITICAL') return 'st-err'
  if (level === 'ERROR') return 'st-warn'
  return 'st-on'
}
function handleLabel(status: string | null | undefined): string {
  return status ? HANDLE_LABELS[status] ?? status : '—'
}
function handleClass(status: string | null | undefined): string {
  if (status === 'PENDING') return 'st-warn'
  if (status === 'IGNORED') return 'st-off'
  return 'st-on'
}
function objectTypeLabel(type: string | null | undefined): string {
  return type ? OBJECT_LABELS[type] ?? type : '—'
}
function targetText(row: RiskAlertItem): string {
  if (!row.targetType && !row.targetId) return '—'
  return `${objectTypeLabel(row.targetType)} / ${row.targetId || '—'}`
}
function errText(e: unknown, fallback: string): string {
  return e instanceof Error && e.message ? e.message : fallback
}

// ---------------- 预警事件 ----------------
const alertQuery = reactive({
  level: '',
  handleStatus: '',
  startDate: '',
  endDate: '',
  keyword: '',
  page: 1,
  pageSize: 10,
})
const alerts = reactive<{ list: RiskAlertItem[]; total: number }>({ list: [], total: 0 })
const alertLoading = ref(false)
const alertLoaded = ref(false)
const alertError = ref('')
let alertSeq = 0

async function loadAlerts() {
  const seq = ++alertSeq
  alertLoading.value = true
  alertError.value = ''
  try {
    const res = await fetchAdminRiskAlerts({
      level: alertQuery.level,
      handleStatus: alertQuery.handleStatus,
      startDate: alertQuery.startDate,
      endDate: alertQuery.endDate,
      keyword: alertQuery.keyword,
      page: alertQuery.page,
      pageSize: alertQuery.pageSize,
    })
    if (seq !== alertSeq) return
    alerts.list = res.list
    alerts.total = res.total
    alertLoaded.value = true
  } catch (e) {
    if (seq === alertSeq) alertError.value = errText(e, '加载失败')
  } finally {
    if (seq === alertSeq) alertLoading.value = false
  }
}
function reloadAlerts() {
  alertQuery.page = 1
  loadAlerts()
}
function resetAlertQuery() {
  alertQuery.level = ''
  alertQuery.handleStatus = ''
  alertQuery.startDate = ''
  alertQuery.endDate = ''
  alertQuery.keyword = ''
  reloadAlerts()
}
function onAlertPageChange(page: number) {
  alertQuery.page = page
  loadAlerts()
}
function onAlertSizeChange(size: number) {
  alertQuery.pageSize = size
  alertQuery.page = 1
  loadAlerts()
}

// ---- 详情 ----
const detailVisible = ref(false)
const detailLoading = ref(false)
const detailError = ref('')
const detailAlert = ref<RiskAlertItem | null>(null)
let detailRow: RiskAlertItem | null = null

async function openAlertDetail(row: RiskAlertItem) {
  detailRow = row
  detailVisible.value = true
  detailAlert.value = null
  detailError.value = ''
  detailLoading.value = true
  try {
    detailAlert.value = await fetchAdminRiskAlert(row.id)
  } catch (e) {
    detailError.value = errText(e, '加载失败')
  } finally {
    detailLoading.value = false
  }
}
function retryDetail() {
  if (detailRow) openAlertDetail(detailRow)
}
async function refreshDetailIfOpen(id: string) {
  if (detailVisible.value && detailAlert.value?.id === id) {
    try {
      detailAlert.value = await fetchAdminRiskAlert(id)
    } catch {
      // 详情刷新失败不阻断主流程，列表已刷新
    }
  }
}

// ---- 确认处理 ----
const ackVisible = ref(false)
const ackError = ref('')
const ackTarget = ref<RiskAlertItem | null>(null)
const ackForm = reactive<{ handleStatus: RiskHandleStatus; remark: string }>({
  handleStatus: 'HANDLED',
  remark: '',
})

function openAck(row: RiskAlertItem) {
  if (row.handleStatus !== 'PENDING') {
    ElMessage.warning('该预警已处理，请勿重复处理')
    return
  }
  ackTarget.value = row
  ackForm.handleStatus = 'HANDLED'
  ackForm.remark = ''
  ackError.value = ''
  ackVisible.value = true
}
function openAckFromDetail() {
  if (detailAlert.value) openAck(detailAlert.value)
}

async function submitAck() {
  if (modalSaving.value || !ackTarget.value) return
  ackError.value = ''
  modalSaving.value = true
  try {
    const id = ackTarget.value.id
    const remark = ackForm.remark.trim()
    await ackAdminRiskAlert(id, { handleStatus: ackForm.handleStatus, remark: remark || undefined })
    ackVisible.value = false
    ElMessage.success('预警处理结果已保存')
    await loadAlerts()
    await refreshDetailIfOpen(id)
  } catch (e) {
    ackError.value = errText(e, '处理失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

// ---- 冻结 ----
async function handleFreeze(row: RiskAlertItem) {
  const target = `${objectTypeLabel(row.targetType)} / ${row.targetId || '—'}`
  try {
    await ElMessageBox.confirm(
      `确认冻结预警目标「${target}」？\n将写入黑名单并标记该预警为已处理，不修改会员 / 员工账号。`,
      '冻结确认',
      { type: 'warning', confirmButtonText: '确认冻结', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    const id = row.id
    await freezeAdminRiskAlert(id)
    ElMessage.success('目标已冻结并写入黑名单')
    await loadAlerts()
    await refreshDetailIfOpen(id)
  } catch (e) {
    ElMessage.error(errText(e, '冻结失败'))
  }
}
function freezeFromDetail() {
  if (detailAlert.value) handleFreeze(detailAlert.value)
}

// ---------------- 风控规则 ----------------
const ruleQuery = reactive<{ keyword: string; status: number | '' | undefined; alertLevel: string; page: number; pageSize: number }>({
  keyword: '',
  status: undefined,
  alertLevel: '',
  page: 1,
  pageSize: 10,
})
const rules = reactive<{ list: RiskRuleItem[]; total: number }>({ list: [], total: 0 })
const ruleLoading = ref(false)
const ruleLoaded = ref(false)
const ruleError = ref('')
let ruleReqSeq = 0

async function loadRules() {
  const seq = ++ruleReqSeq
  ruleLoading.value = true
  ruleError.value = ''
  try {
    const res = await fetchAdminRiskRules({
      keyword: ruleQuery.keyword,
      status: typeof ruleQuery.status === 'number' ? ruleQuery.status : undefined,
      alertLevel: ruleQuery.alertLevel,
      page: ruleQuery.page,
      pageSize: ruleQuery.pageSize,
    })
    if (seq !== ruleReqSeq) return
    rules.list = res.list
    rules.total = res.total
    ruleLoaded.value = true
  } catch (e) {
    if (seq === ruleReqSeq) ruleError.value = errText(e, '加载失败')
  } finally {
    if (seq === ruleReqSeq) ruleLoading.value = false
  }
}
function reloadRules() {
  ruleQuery.page = 1
  loadRules()
}
function resetRuleQuery() {
  ruleQuery.keyword = ''
  ruleQuery.status = undefined
  ruleQuery.alertLevel = ''
  reloadRules()
}
function onRulePageChange(page: number) {
  ruleQuery.page = page
  loadRules()
}
function onRuleSizeChange(size: number) {
  ruleQuery.pageSize = size
  ruleQuery.page = 1
  loadRules()
}

const ruleDialogVisible = ref(false)
const ruleDialogMode = ref<'create' | 'edit'>('create')
const ruleDialogError = ref('')
const ruleForm = reactive({
  id: '',
  name: '',
  scenario: '',
  conditionThreshold: '',
  alertLevel: 'WARN',
  status: 1,
})

function openRuleCreate() {
  ruleDialogMode.value = 'create'
  ruleDialogError.value = ''
  Object.assign(ruleForm, {
    id: '',
    name: '',
    scenario: '',
    conditionThreshold: '',
    alertLevel: 'WARN',
    status: 1,
  })
  ruleDialogVisible.value = true
}
function openRuleEdit(row: RiskRuleItem) {
  ruleDialogMode.value = 'edit'
  ruleDialogError.value = ''
  Object.assign(ruleForm, {
    id: row.id,
    name: row.name,
    scenario: row.scenario,
    conditionThreshold: row.conditionThreshold,
    alertLevel: row.alertLevel || 'WARN',
    status: row.status === 0 ? 0 : 1,
  })
  ruleDialogVisible.value = true
}

async function submitRule() {
  if (modalSaving.value) return
  const name = ruleForm.name.trim()
  const scenario = ruleForm.scenario.trim()
  const conditionThreshold = ruleForm.conditionThreshold.trim()
  if (!name) {
    ruleDialogError.value = '请输入规则名称'
    return
  }
  if (!scenario) {
    ruleDialogError.value = '请输入风控场景'
    return
  }
  if (!conditionThreshold) {
    ruleDialogError.value = '请输入触发条件'
    return
  }
  ruleDialogError.value = ''
  modalSaving.value = true
  try {
    const payload = {
      name,
      scenario,
      conditionThreshold,
      alertLevel: ruleForm.alertLevel,
      status: ruleForm.status,
    }
    if (ruleDialogMode.value === 'create') {
      await createAdminRiskRule(payload)
      ruleQuery.page = 1
      ElMessage.success('风控规则已创建')
    } else {
      await updateAdminRiskRule(ruleForm.id, payload)
      ElMessage.success('风控规则已更新')
    }
    ruleDialogVisible.value = false
    await loadRules()
  } catch (e) {
    ruleDialogError.value = errText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

async function toggleRuleStatus(row: RiskRuleItem) {
  const next = row.status === 1 ? 0 : 1
  try {
    await updateAdminRiskRuleStatus(row.id, next)
    ElMessage.success(next === 1 ? '规则已启用' : '规则已停用')
    await loadRules()
  } catch (e) {
    ElMessage.error(errText(e, '操作失败'))
  }
}

async function handleDeleteRule(row: RiskRuleItem) {
  try {
    await ElMessageBox.confirm(
      `确认删除风控规则「${row.name}」？\n存在关联预警的规则禁止删除，需改为停用。`,
      '删除确认',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteAdminRiskRule(row.id)
    ElMessage.success('风控规则已删除')
    await loadRules()
  } catch (e) {
    ElMessage.error(errText(e, '删除失败'))
  }
}

// ---------------- 黑白名单 ----------------
const listQuery = reactive({
  listType: '',
  objectType: '',
  keyword: '',
  page: 1,
  pageSize: 10,
})
const lists = reactive<{ list: RiskListItem[]; total: number }>({ list: [], total: 0 })
const listLoading = ref(false)
const listLoaded = ref(false)
const listError = ref('')
let listSeq = 0

async function loadLists() {
  const seq = ++listSeq
  listLoading.value = true
  listError.value = ''
  try {
    const res = await fetchAdminRiskLists({
      listType: listQuery.listType,
      objectType: listQuery.objectType,
      keyword: listQuery.keyword,
      page: listQuery.page,
      pageSize: listQuery.pageSize,
    })
    if (seq !== listSeq) return
    lists.list = res.list
    lists.total = res.total
    listLoaded.value = true
  } catch (e) {
    if (seq === listSeq) listError.value = errText(e, '加载失败')
  } finally {
    if (seq === listSeq) listLoading.value = false
  }
}
function reloadLists() {
  listQuery.page = 1
  loadLists()
}
function resetListQuery() {
  listQuery.listType = ''
  listQuery.objectType = ''
  listQuery.keyword = ''
  reloadLists()
}
function onListPageChange(page: number) {
  listQuery.page = page
  loadLists()
}
function onListSizeChange(size: number) {
  listQuery.pageSize = size
  listQuery.page = 1
  loadLists()
}

const listDialogVisible = ref(false)
const listDialogMode = ref<'create' | 'edit'>('create')
const listDialogError = ref('')
const listForm = reactive({
  id: '',
  listType: 'BLACK',
  objectType: 'MEMBER',
  objectValue: '',
  reason: '',
  expireAt: '',
})

function openListCreate() {
  listDialogMode.value = 'create'
  listDialogError.value = ''
  Object.assign(listForm, {
    id: '',
    listType: 'BLACK',
    objectType: 'MEMBER',
    objectValue: '',
    reason: '',
    expireAt: '',
  })
  listDialogVisible.value = true
}
function openListEdit(row: RiskListItem) {
  listDialogMode.value = 'edit'
  listDialogError.value = ''
  Object.assign(listForm, {
    id: row.id,
    listType: row.listType === 'WHITE' ? 'WHITE' : 'BLACK',
    objectType: row.objectType || 'MEMBER',
    objectValue: row.objectValue,
    reason: row.reason ?? '',
    expireAt: row.expireAt ?? '',
  })
  listDialogVisible.value = true
}

async function submitList() {
  if (modalSaving.value) return
  const objectValue = listForm.objectValue.trim()
  if (!objectValue) {
    listDialogError.value = '请输入对象值'
    return
  }
  listDialogError.value = ''
  modalSaving.value = true
  try {
    const payload = {
      listType: listForm.listType,
      objectType: listForm.objectType,
      objectValue,
      reason: listForm.reason.trim() || null,
      expireAt: listForm.expireAt || null,
    }
    if (listDialogMode.value === 'create') {
      await createAdminRiskList(payload)
      listQuery.page = 1
      ElMessage.success('名单记录已创建')
    } else {
      await updateAdminRiskList(listForm.id, payload)
      ElMessage.success('名单记录已更新')
    }
    listDialogVisible.value = false
    await loadLists()
  } catch (e) {
    listDialogError.value = errText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

async function handleDeleteList(row: RiskListItem) {
  try {
    await ElMessageBox.confirm(
      `确认删除${row.listType === 'BLACK' ? '黑名单' : '白名单'}记录「${objectValueLabel(row.objectType)} / ${row.objectValue}」？`,
      '删除确认',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteAdminRiskList(row.id)
    ElMessage.success('名单记录已删除')
    await loadLists()
  } catch (e) {
    ElMessage.error(errText(e, '删除失败'))
  }
}
function objectValueLabel(type: string | null | undefined): string {
  return objectTypeLabel(type)
}

onMounted(() => {
  if (activeTab.value === 'alert' && canEventView) loadAlerts()
  else if (activeTab.value === 'rule' && canRuleEdit) loadRules()
  else if (activeTab.value === 'list' && canListView) loadLists()
})
</script>

<style scoped>
.risk-view {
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

.risk-tabs {
  display: flex;
  gap: 6px;
  border-bottom: 1px solid var(--line);
}
.risk-tab {
  font-family: var(--font-sans);
  font-size: 13px;
  color: var(--ink-soft);
  background: transparent;
  border: none;
  border-bottom: 2px solid transparent;
  padding: 8px 16px;
  cursor: pointer;
}
.risk-tab.active {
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
.detail-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px 20px;
}
.detail-grid > div {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 13px;
  min-width: 0;
}
.detail-grid .span-2 {
  grid-column: 1 / -1;
}
.detail-label {
  font-size: 11px;
  color: var(--ink-faint);
}
.detail-text {
  line-height: 1.6;
  word-break: break-all;
}
.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 16px;
  padding-top: 12px;
  border-top: 1px dashed var(--line);
}
.ack-summary {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px 16px;
  padding: 10px 12px;
  margin-bottom: 14px;
  border: 1px solid var(--line);
  border-radius: 4px;
  background: var(--paper);
  font-size: 12px;
}
.ack-summary > div {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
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

@media (max-width: 760px) {
  .detail-grid,
  .ack-summary {
    grid-template-columns: 1fr;
  }
}
</style>
