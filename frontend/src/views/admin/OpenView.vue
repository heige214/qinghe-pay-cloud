<template>
  <div class="open-view">
    <div class="page-head">
      <div>
        <span class="eyebrow">Open Platform · 11</span>
        <h2>开放平台</h2>
        <p>开放应用、API 密钥、Webhook 回调与调用日志管理 · 明文密钥仅在创建/轮换/首次配置时显示一次</p>
      </div>
    </div>

    <div v-if="availableTabs.length === 0" class="paper-card empty-state">
      <div class="empty-mark">◇</div>
      <p>暂无访问权限</p>
      <small>当前账号没有开放平台模块的查看权限。</small>
    </div>

    <template v-else>
      <div class="open-tabs">
        <button
          v-for="tab in availableTabs"
          :key="tab.key"
          type="button"
          class="open-tab"
          :class="{ active: activeTab === tab.key }"
          @click="switchTab(tab.key)"
        >
          {{ tab.label }}
        </button>
      </div>

      <!-- ============ 应用与密钥 ============ -->
      <template v-if="activeTab === 'apps'">
        <div class="filter-bar paper-card">
          <el-input
            v-model="appQuery.keyword"
            placeholder="应用名称 / AppKey"
            clearable
            style="width: 230px"
            @keyup.enter="reloadApps"
          />
          <el-select v-model="appQuery.status" placeholder="状态" clearable style="width: 120px">
            <el-option label="启用" :value="1" />
            <el-option label="停用" :value="0" />
          </el-select>
          <el-button type="primary" class="filter-btn" @click="reloadApps">查询</el-button>
          <el-button class="filter-btn" @click="resetAppQuery">重置</el-button>
          <el-button v-if="canAppCreate" type="primary" class="add-btn" @click="openAppCreate">
            + 新建应用
          </el-button>
        </div>

        <div v-if="appError" class="paper-card err-state">
          加载失败：{{ appError }}
          <el-button link type="primary" @click="loadApps">重试</el-button>
        </div>
        <div v-else-if="appLoading && !appLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="appLoaded && apps.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无开放平台应用</p>
          <small>可执行 backend/sql/seed-demo-open.sql 载入演示数据，或点击「新建应用」。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="apps.list" stripe border size="small">
            <el-table-column label="应用名称" min-width="160">
              <template #default="{ row }"><span class="strong">{{ row.name }}</span></template>
            </el-table-column>
            <el-table-column label="AppKey" min-width="200">
              <template #default="{ row }">
                <div class="copy-line">
                  <span class="mono">{{ row.appKey }}</span>
                  <el-button link type="primary" size="small" @click="copyText(row.appKey, ' AppKey')">复制</el-button>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <span class="tag" :class="row.status === 1 ? 'st-on' : 'st-off'">
                  {{ row.status === 1 ? '启用' : '停用' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="最近使用" width="160">
              <template #default="{ row }">{{ row.lastUsedAt || '—' }}</template>
            </el-table-column>
            <el-table-column label="创建时间" width="160">
              <template #default="{ row }">{{ row.createdAt || '—' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="300" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button link type="primary" size="small" @click="openKeys(row)">查看密钥</el-button>
                  <el-button
                    v-if="canWebhookView || canWebhookEdit"
                    link
                    type="primary"
                    size="small"
                    @click="openWebhook(row)"
                  >Webhook</el-button>
                  <el-button
                    v-if="canKeyRotate"
                    link
                    type="warning"
                    size="small"
                    @click="handleRotateSecret(row)"
                  >轮换密钥</el-button>
                  <el-button
                    v-if="canAppCreate"
                    link
                    :type="row.status === 1 ? 'danger' : 'primary'"
                    size="small"
                    @click="handleToggleAppStatus(row)"
                  >{{ row.status === 1 ? '停用' : '启用' }}</el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="appQuery.page"
              :page-size="appQuery.pageSize"
              :total="apps.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onAppPageChange"
              @size-change="onAppSizeChange"
            />
          </div>
        </div>
      </template>

      <!-- ============ 调用日志 ============ -->
      <template v-else-if="activeTab === 'logs'">
        <div class="filter-bar paper-card">
          <el-input
            v-model="logQuery.apiKeyId"
            placeholder="API Key ID"
            clearable
            style="width: 160px"
            @keyup.enter="reloadLogs"
          />
          <el-input
            v-model="logQuery.endpoint"
            placeholder="接口路径关键词，如 /open/orders"
            clearable
            style="width: 230px"
            @keyup.enter="reloadLogs"
          />
          <el-input
            v-model="logQuery.statusCode"
            placeholder="状态码，如 200"
            clearable
            style="width: 120px"
            @keyup.enter="reloadLogs"
          />
          <el-date-picker
            v-model="logQuery.startDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="开始日期"
            clearable
            style="width: 150px"
          />
          <el-date-picker
            v-model="logQuery.endDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="结束日期"
            clearable
            style="width: 150px"
          />
          <el-button type="primary" class="filter-btn" @click="reloadLogs">查询</el-button>
          <el-button class="filter-btn" @click="resetLogQuery">重置</el-button>
        </div>

        <div v-if="logError" class="paper-card err-state">
          加载失败：{{ logError }}
          <el-button link type="primary" @click="loadLogs">重试</el-button>
        </div>
        <div v-else-if="logLoading && !logLoaded" class="paper-card loading-state">加载中…</div>
        <div v-else-if="logLoaded && logs.list.length === 0" class="paper-card empty-state">
          <div class="empty-mark">◇</div>
          <p>暂无调用日志</p>
          <small>可调整筛选条件重试，或执行 backend/sql/seed-demo-open.sql 载入演示数据。</small>
        </div>
        <div v-else class="paper-card table-card">
          <el-table :data="logs.list" stripe border size="small">
            <el-table-column prop="createdAt" label="调用时间" width="160" />
            <el-table-column label="API Key ID" width="160">
              <template #default="{ row }"><span class="mono">{{ row.apiKeyId || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="接口路径" min-width="260">
              <template #default="{ row }"><span class="mono">{{ row.endpoint }}</span></template>
            </el-table-column>
            <el-table-column label="状态码" width="90" align="center">
              <template #default="{ row }">
                <span class="tag" :class="statusCodeClass(row.statusCode)">{{ row.statusCode }}</span>
              </template>
            </el-table-column>
            <el-table-column label="耗时" width="100" align="right">
              <template #default="{ row }"><span class="mono">{{ row.costMs }} ms</span></template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination
              :current-page="logQuery.page"
              :page-size="logQuery.pageSize"
              :total="logs.total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="onLogPageChange"
              @size-change="onLogSizeChange"
            />
          </div>
        </div>
      </template>
    </template>

    <!-- 新建应用 -->
    <el-dialog v-model="appDialogVisible" title="新建开放平台应用" width="460px">
      <div v-if="appDialogError" class="form-error">{{ appDialogError }}</div>
      <el-form label-width="86px" @submit.prevent>
        <el-form-item label="应用名称" required>
          <el-input v-model="appName" maxlength="64" placeholder="如：门店点餐小程序" @keyup.enter="submitAppCreate" />
        </el-form-item>
      </el-form>
      <p class="form-hint">系统将自动生成唯一 AppKey 与随机 AppSecret；AppSecret 明文仅在创建成功后显示一次，服务端只保存哈希。</p>
      <template #footer>
        <el-button @click="appDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="appCreating" @click="submitAppCreate">创建应用</el-button>
      </template>
    </el-dialog>

    <!-- 明文密钥一次性展示 -->
    <el-dialog
      v-model="revealVisible"
      :title="reveal?.title || '密钥信息'"
      width="560px"
      append-to-body
      :close-on-click-modal="false"
    >
      <div class="reveal-warn">
        以下明文信息仅显示一次，关闭后无法再次查看，请立即复制并妥善保存。
      </div>
      <p v-if="reveal?.subtitle" class="form-hint">{{ reveal.subtitle }}</p>
      <div v-for="field in reveal?.fields || []" :key="field.label" class="reveal-row">
        <span class="detail-label">{{ field.label }}</span>
        <div class="reveal-value">
          <span class="mono break">{{ field.value }}</span>
          <el-button type="primary" size="small" @click="copyText(field.value, ' ' + field.label)">复制</el-button>
        </div>
      </div>
      <template #footer>
        <el-button type="primary" @click="revealVisible = false">我已保存</el-button>
      </template>
    </el-dialog>

    <!-- 查看密钥 -->
    <el-dialog v-model="keysVisible" :title="`API 密钥 · ${keysApp?.name || ''}`" width="760px">
      <div v-if="canKeyCreate" class="key-create-bar">
        <el-input
          v-model="newKeyName"
          maxlength="64"
          placeholder="新密钥名称，如：小程序收银密钥"
          style="width: 260px"
          @keyup.enter="submitCreateKey"
        />
        <el-button type="primary" :loading="keyCreating" @click="submitCreateKey">创建密钥</el-button>
        <span class="form-hint inline">创建后完整 Key 仅显示一次</span>
      </div>
      <div v-if="keysActionError" class="form-error">{{ keysActionError }}</div>

      <div v-if="keysLoading && !keysLoaded" class="dialog-state">加载中…</div>
      <div v-else-if="keysError" class="dialog-state err">
        加载失败：{{ keysError }}
        <el-button link type="primary" @click="loadKeys">重试</el-button>
      </div>
      <div v-else-if="keysLoaded && keysList.length === 0" class="dialog-state">该应用暂无 API 密钥</div>
      <el-table v-else :data="keysList" stripe border size="small">
        <el-table-column prop="name" label="名称" min-width="150" />
        <el-table-column label="Key 前缀" width="150">
          <template #default="{ row }"><span class="mono">{{ row.keyPrefix }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <span class="tag" :class="row.status === 1 ? 'st-on' : 'st-off'">{{ row.status === 1 ? '启用' : '停用' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最近使用" width="160">
          <template #default="{ row }">{{ row.lastUsedAt || '—' }}</template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="160" />
      </el-table>
      <template #footer>
        <el-button @click="keysVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- Webhook 配置 -->
    <el-dialog v-model="webhookVisible" :title="`Webhook 配置 · ${webhookApp?.name || ''}`" width="560px">
      <div v-if="webhookLoading" class="dialog-state">加载中…</div>
      <div v-else-if="webhookError" class="dialog-state err">
        加载失败：{{ webhookError }}
        <el-button link type="primary" @click="loadWebhook">重试</el-button>
      </div>
      <template v-else>
        <p class="form-hint">
          <template v-if="webhookItem">已配置回调地址；签名密钥仅在首次保存时生成并显示一次，之后不可再查看。</template>
          <template v-else>该应用尚未配置 Webhook；首次保存将生成 Signing Secret 并仅显示一次。</template>
        </p>
        <div v-if="webhookFormError" class="form-error">{{ webhookFormError }}</div>
        <el-form label-width="100px" @submit.prevent>
          <el-form-item label="回调 URL" required>
            <el-input
              v-model="webhookForm.url"
              :disabled="!canWebhookEdit"
              maxlength="255"
              placeholder="https://your-domain.com/webhooks"
            />
          </el-form-item>
          <el-form-item label="订阅事件">
            <el-input
              v-model="webhookForm.eventsText"
              :disabled="!canWebhookEdit"
              maxlength="255"
              placeholder="多个用逗号分隔，如 ORDER_PAID, SETTLEMENT_DONE"
            />
          </el-form-item>
          <el-form-item label="状态">
            <el-radio-group v-model="webhookForm.status" :disabled="!canWebhookEdit">
              <el-radio :value="1">启用</el-radio>
              <el-radio :value="0">停用</el-radio>
            </el-radio-group>
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="webhookVisible = false">关闭</el-button>
        <el-button
          v-if="canWebhookEdit && !webhookLoading && !webhookError"
          type="primary"
          :loading="webhookSaving"
          @click="submitWebhook"
        >保存配置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { can } from '@/api/auth'
import {
  fetchOpenApps,
  createOpenApp,
  updateOpenAppStatus,
  rotateOpenAppSecret,
  fetchOpenApiKeys,
  createOpenApiKey,
  fetchOpenWebhook,
  saveOpenWebhook,
  fetchOpenCallLogs,
  type OpenAppItem,
  type ApiKeyItem,
  type WebhookItem,
  type OpenCallLogItem,
} from '@/api/adminOpen'

type TabKey = 'apps' | 'logs'

const canAppView = can('open:app:view')
const canAppCreate = can('open:app:create')
const canKeyCreate = can('open:key:create')
const canKeyRotate = can('open:key:rotate')
const canWebhookView = can('open:webhook:view')
const canWebhookEdit = can('open:webhook:edit')
const canCallLogView = can('open:call:log:view')

const availableTabs = computed<{ key: TabKey; label: string }[]>(() => {
  const tabs: { key: TabKey; label: string }[] = []
  if (canAppView) tabs.push({ key: 'apps', label: '应用与密钥' })
  if (canCallLogView) tabs.push({ key: 'logs', label: '调用日志' })
  return tabs
})
const activeTab = ref<TabKey>(availableTabs.value[0]?.key ?? 'apps')

function loadTab(tab: TabKey) {
  if (tab === 'apps' && !appLoaded.value && !appError.value && canAppView) loadApps()
  if (tab === 'logs' && !logLoaded.value && !logError.value && canCallLogView) loadLogs()
}
function switchTab(tab: TabKey) {
  if (activeTab.value === tab) return
  activeTab.value = tab
  loadTab(tab)
}

function errText(e: unknown, fallback: string): string {
  return e instanceof Error && e.message ? e.message : fallback
}
function parseCsv(text: string): string[] {
  return text
    .split(/[,，\s]+/)
    .map((s) => s.trim())
    .filter((s) => s !== '')
}
function statusCodeClass(code: number): string {
  if (code >= 200 && code < 300) return 'st-on'
  if (code >= 500) return 'st-err'
  if (code >= 400) return 'st-warn'
  return 'st-off'
}

async function copyText(text: string, label: string) {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.focus()
      ta.select()
      document.execCommand('copy')
      document.body.removeChild(ta)
    }
    ElMessage.success(`已复制${label}`)
  } catch {
    ElMessage.error('复制失败，请手动选择文本复制')
  }
}

// ---------------- 一次性明文展示 ----------------
interface RevealField {
  label: string
  value: string
}
interface RevealState {
  title: string
  subtitle?: string
  fields: RevealField[]
}
const revealVisible = ref(false)
const reveal = ref<RevealState | null>(null)

function showReveal(state: RevealState) {
  reveal.value = state
  revealVisible.value = true
}

// ---------------- 应用列表 ----------------
const appQuery = reactive<{ keyword: string; status: number | '' | undefined; page: number; pageSize: number }>({
  keyword: '',
  status: undefined,
  page: 1,
  pageSize: 10,
})
const apps = reactive<{ list: OpenAppItem[]; total: number }>({ list: [], total: 0 })
const appLoading = ref(false)
const appLoaded = ref(false)
const appError = ref('')
let appSeq = 0

async function loadApps() {
  const seq = ++appSeq
  appLoading.value = true
  appError.value = ''
  try {
    const res = await fetchOpenApps({
      keyword: appQuery.keyword,
      status: typeof appQuery.status === 'number' ? appQuery.status : undefined,
      page: appQuery.page,
      pageSize: appQuery.pageSize,
    })
    if (seq !== appSeq) return
    apps.list = res.list
    apps.total = res.total
    appLoaded.value = true
  } catch (e) {
    if (seq === appSeq) appError.value = errText(e, '加载失败')
  } finally {
    if (seq === appSeq) appLoading.value = false
  }
}
function reloadApps() {
  appQuery.page = 1
  loadApps()
}
function resetAppQuery() {
  appQuery.keyword = ''
  appQuery.status = undefined
  reloadApps()
}
function onAppPageChange(page: number) {
  appQuery.page = page
  loadApps()
}
function onAppSizeChange(size: number) {
  appQuery.pageSize = size
  appQuery.page = 1
  loadApps()
}

const appDialogVisible = ref(false)
const appDialogError = ref('')
const appName = ref('')
const appCreating = ref(false)

function openAppCreate() {
  appDialogError.value = ''
  appName.value = ''
  appDialogVisible.value = true
}

async function submitAppCreate() {
  if (appCreating.value) return
  const name = appName.value.trim()
  if (!name) {
    appDialogError.value = '请输入应用名称'
    return
  }
  appDialogError.value = ''
  appCreating.value = true
  try {
    const res = await createOpenApp(name)
    appDialogVisible.value = false
    appQuery.page = 1
    ElMessage.success('应用已创建')
    await loadApps()
    showReveal({
      title: '应用创建成功 · 密钥仅显示一次',
      subtitle: `应用：${res.name}`,
      fields: [
        { label: 'AppKey', value: res.appKey },
        { label: 'AppSecret（应用密钥）', value: res.appSecret },
      ],
    })
  } catch (e) {
    appDialogError.value = errText(e, '创建失败，请稍后重试')
  } finally {
    appCreating.value = false
  }
}

async function handleToggleAppStatus(row: OpenAppItem) {
  const next = row.status === 1 ? 0 : 1
  const actionText = next === 0 ? '停用' : '启用'
  try {
    await ElMessageBox.confirm(
      `确认${actionText}应用「${row.name}」？\n${next === 0 ? '停用后该应用将无法调用开放接口。' : '启用后该应用可正常调用开放接口。'}`,
      `${actionText}确认`,
      { type: 'warning', confirmButtonText: `确认${actionText}`, cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await updateOpenAppStatus(row.id, next)
    ElMessage.success(`应用已${actionText}`)
    await loadApps()
  } catch (e) {
    ElMessage.error(errText(e, `${actionText}失败`))
  }
}

async function handleRotateSecret(row: OpenAppItem) {
  try {
    await ElMessageBox.confirm(
      `确认轮换应用「${row.name}」的 AppSecret？\n旧密钥将立即失效，新密钥明文只显示一次。`,
      '轮换密钥确认',
      { type: 'warning', confirmButtonText: '确认轮换', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    const res = await rotateOpenAppSecret(row.id)
    ElMessage.success('应用密钥已轮换')
    showReveal({
      title: '应用密钥已轮换 · 仅显示一次',
      subtitle: `应用：${res.name}`,
      fields: [
        { label: 'AppKey', value: res.appKey },
        { label: '新 AppSecret（应用密钥）', value: res.appSecret },
      ],
    })
  } catch (e) {
    ElMessage.error(errText(e, '轮换失败'))
  }
}

// ---------------- API 密钥弹窗 ----------------
const keysVisible = ref(false)
const keysApp = ref<OpenAppItem | null>(null)
const keysList = ref<ApiKeyItem[]>([])
const keysLoading = ref(false)
const keysLoaded = ref(false)
const keysError = ref('')
const keysActionError = ref('')
const newKeyName = ref('')
const keyCreating = ref(false)

async function loadKeys() {
  if (!keysApp.value) return
  keysLoading.value = true
  keysError.value = ''
  try {
    keysList.value = await fetchOpenApiKeys(keysApp.value.id)
    keysLoaded.value = true
  } catch (e) {
    keysError.value = errText(e, '加载失败')
  } finally {
    keysLoading.value = false
  }
}

async function openKeys(row: OpenAppItem) {
  keysApp.value = row
  keysList.value = []
  keysLoaded.value = false
  keysError.value = ''
  keysActionError.value = ''
  newKeyName.value = ''
  keysVisible.value = true
  await loadKeys()
}

async function submitCreateKey() {
  if (keyCreating.value || !keysApp.value) return
  const name = newKeyName.value.trim()
  if (!name) {
    keysActionError.value = '请输入密钥名称'
    return
  }
  keysActionError.value = ''
  keyCreating.value = true
  try {
    const app = keysApp.value
    const res = await createOpenApiKey(app.id, name)
    newKeyName.value = ''
    ElMessage.success('API 密钥已创建')
    await loadKeys()
    showReveal({
      title: 'API 密钥创建成功 · 仅显示一次',
      subtitle: `应用：${app.name} / 密钥名称：${res.name}`,
      fields: [{ label: 'API Key（完整明文）', value: res.apiKey }],
    })
  } catch (e) {
    keysActionError.value = errText(e, '创建失败，请稍后重试')
  } finally {
    keyCreating.value = false
  }
}

// ---------------- Webhook 弹窗 ----------------
const webhookVisible = ref(false)
const webhookApp = ref<OpenAppItem | null>(null)
const webhookLoading = ref(false)
const webhookError = ref('')
const webhookItem = ref<WebhookItem | null>(null)
const webhookSaving = ref(false)
const webhookFormError = ref('')
const webhookForm = reactive({
  url: '',
  eventsText: '',
  status: 1,
})

async function loadWebhook() {
  if (!webhookApp.value) return
  webhookLoading.value = true
  webhookError.value = ''
  try {
    const data = (await fetchOpenWebhook(webhookApp.value.id)) ?? null
    webhookItem.value = data
    webhookForm.url = data?.url ?? ''
    webhookForm.eventsText = (data?.subscribedEvents ?? []).join(', ')
    webhookForm.status = data ? (data.status === 0 ? 0 : 1) : 1
  } catch (e) {
    webhookError.value = errText(e, '加载失败')
  } finally {
    webhookLoading.value = false
  }
}

async function openWebhook(row: OpenAppItem) {
  webhookApp.value = row
  webhookItem.value = null
  webhookFormError.value = ''
  webhookVisible.value = true
  await loadWebhook()
}

async function submitWebhook() {
  if (webhookSaving.value || !webhookApp.value) return
  const url = webhookForm.url.trim()
  if (!url) {
    webhookFormError.value = '请输入回调 URL'
    return
  }
  const lower = url.toLowerCase()
  if (!(lower.startsWith('http://') || lower.startsWith('https://'))) {
    webhookFormError.value = '回调 URL 须以 http:// 或 https:// 开头'
    return
  }
  const events = parseCsv(webhookForm.eventsText)
  webhookFormError.value = ''
  webhookSaving.value = true
  try {
    const app = webhookApp.value
    const res = await saveOpenWebhook(app.id, {
      url,
      subscribedEvents: events,
      status: webhookForm.status,
    })
    ElMessage.success('Webhook 配置已保存')
    if (res.signingSecret) {
      showReveal({
        title: 'Webhook 签名密钥 · 仅显示一次',
        subtitle: `应用：${app.name}`,
        fields: [{ label: 'Signing Secret（签名密钥）', value: res.signingSecret }],
      })
    }
    await loadWebhook()
  } catch (e) {
    webhookFormError.value = errText(e, '保存失败，请稍后重试')
  } finally {
    webhookSaving.value = false
  }
}

// ---------------- 调用日志 ----------------
const logQuery = reactive({
  apiKeyId: '',
  endpoint: '',
  statusCode: '',
  startDate: '',
  endDate: '',
  page: 1,
  pageSize: 10,
})
const logs = reactive<{ list: OpenCallLogItem[]; total: number }>({ list: [], total: 0 })
const logLoading = ref(false)
const logLoaded = ref(false)
const logError = ref('')
let logSeq = 0

async function loadLogs() {
  const seq = ++logSeq
  logLoading.value = true
  logError.value = ''
  try {
    const codeText = logQuery.statusCode.trim()
    const statusCode = /^\d+$/.test(codeText) ? Number(codeText) : undefined
    const res = await fetchOpenCallLogs({
      apiKeyId: logQuery.apiKeyId,
      endpoint: logQuery.endpoint,
      statusCode,
      startDate: logQuery.startDate,
      endDate: logQuery.endDate,
      page: logQuery.page,
      pageSize: logQuery.pageSize,
    })
    if (seq !== logSeq) return
    logs.list = res.list
    logs.total = res.total
    logLoaded.value = true
  } catch (e) {
    if (seq === logSeq) logError.value = errText(e, '加载失败')
  } finally {
    if (seq === logSeq) logLoading.value = false
  }
}
function reloadLogs() {
  logQuery.page = 1
  loadLogs()
}
function resetLogQuery() {
  logQuery.apiKeyId = ''
  logQuery.endpoint = ''
  logQuery.statusCode = ''
  logQuery.startDate = ''
  logQuery.endDate = ''
  reloadLogs()
}
function onLogPageChange(page: number) {
  logQuery.page = page
  loadLogs()
}
function onLogSizeChange(size: number) {
  logQuery.pageSize = size
  logQuery.page = 1
  loadLogs()
}

onMounted(() => {
  loadTab(activeTab.value)
})
</script>

<style scoped>
.open-view {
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
.open-tabs {
  display: flex;
  gap: 6px;
  border-bottom: 1px solid var(--line);
}
.open-tab {
  font-family: var(--font-sans);
  font-size: 13px;
  color: var(--ink-soft);
  background: transparent;
  border: none;
  border-bottom: 2px solid transparent;
  padding: 8px 16px;
  cursor: pointer;
}
.open-tab.active {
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
.copy-line {
  display: flex;
  align-items: center;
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
.form-hint.inline {
  margin: 0;
}
.reveal-warn {
  font-size: 12px;
  color: var(--cinnabar);
  background: rgba(178, 58, 46, 0.08);
  border: 1px solid var(--cinnabar);
  border-radius: 4px;
  padding: 8px 10px;
  margin-bottom: 12px;
  line-height: 1.6;
}
.reveal-row {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 12px;
}
.detail-label {
  font-size: 11px;
  color: var(--ink-faint);
}
.reveal-value {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid var(--line);
  border-radius: 4px;
  background: var(--paper);
}
.reveal-value .mono {
  flex: 1;
  color: var(--ink);
  line-height: 1.6;
}
.break {
  word-break: break-all;
}
.key-create-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
</style>
