<template>
  <div class="channel-view">
    <div class="page-head">
      <div>
        <span class="eyebrow">Channels · 03</span>
        <h2>渠道中心</h2>
        <p>统一管理支付通道与路由策略 · 只读视图，费率以万分比存储、页面换算为百分比</p>
      </div>
    </div>

    <!-- 页签：按权限显示 -->
    <div class="channel-tabs">
      <button class="channel-tab" :class="{ active: activeTab === 'list' }" @click="switchTab('list')">渠道列表</button>
      <button
        v-if="canRouteView"
        class="channel-tab"
        :class="{ active: activeTab === 'routes' }"
        @click="switchTab('routes')"
      >路由规则</button>
      <button
        v-if="canLogView"
        class="channel-tab"
        :class="{ active: activeTab === 'logs' }"
        @click="switchTab('logs')"
      >渠道日志</button>
    </div>

    <!-- ============ 渠道列表 ============ -->
    <template v-if="activeTab === 'list'">
      <!-- 四格指标条（真实数据） -->
      <div class="metric-row">
        <div class="metric paper-card"><span class="metric-label">已接入渠道</span><span class="metric-value">{{ allChannels.length }}</span></div>
        <div class="metric paper-card"><span class="metric-label">启用中</span><span class="metric-value">{{ enabledCount }}</span></div>
        <div class="metric paper-card"><span class="metric-label">默认渠道</span><span class="metric-value default-value">{{ defaultName }}</span></div>
        <div class="metric paper-card"><span class="metric-label">收款方式</span><span class="metric-value">{{ methodCount }}</span></div>
      </div>

      <div class="filter-bar paper-card">
        <el-input v-model="channelQuery.keyword" placeholder="编码 / 名称" clearable style="width: 220px" @keyup.enter="reloadChannels" />
        <el-select v-model="channelQuery.status" placeholder="状态" clearable style="width: 140px">
          <el-option label="启用" value="ENABLED" />
          <el-option label="停用" value="DISABLED" />
        </el-select>
        <el-button type="primary" class="filter-btn" @click="reloadChannels">查询</el-button>
        <el-button class="filter-btn" @click="resetChannelQuery">重置</el-button>
      </div>

      <div v-if="error" class="paper-card err-state">加载失败：{{ error }} <el-button link type="primary" @click="reloadChannels">重试</el-button></div>
      <div v-else-if="loading && !loaded" class="paper-card loading-state">加载中…</div>
      <div v-else-if="channels.list.length === 0" class="paper-card empty-state">
        <div class="empty-mark">◇</div>
        <p>暂无渠道数据</p>
        <small>渠道相关表当前为空。可选执行 backend/sql/seed-demo-channel.sql 载入演示数据。</small>
      </div>
      <div v-else class="paper-card table-card">
        <el-table :data="channels.list" stripe border size="small" @row-click="openDetail">
          <el-table-column prop="name" label="渠道" min-width="140">
            <template #default="{ row }">
              <span class="channel-name">{{ row.name }}</span>
              <span v-if="row.isDefault" class="tag-default">默认</span>
            </template>
          </el-table-column>
          <el-table-column prop="code" label="编码" width="140" />
          <el-table-column prop="merchantNo" label="商户号" min-width="150">
            <template #default="{ row }"><span class="mono">{{ row.merchantNo || '—' }}</span></template>
          </el-table-column>
          <el-table-column prop="supportedMethods" label="支持方式" min-width="140" />
          <el-table-column label="费率" width="90" align="right">
            <template #default="{ row }"><span class="mono">{{ feePercent(row.feeRate) }}</span></template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <span class="status-tag" :class="row.status === 'ENABLED' ? 'st-on' : 'st-off'">{{ row.status === 'ENABLED' ? '启用' : '停用' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="配置" width="80">
            <template #default><el-button link type="primary" size="small">详情</el-button></template>
          </el-table-column>
        </el-table>
        <div class="pager">
          <el-pagination
            :current-page="channelQuery.page"
            :page-size="channelQuery.pageSize"
            :total="channels.total"
            :page-sizes="[10, 20, 50]"
            layout="total, sizes, prev, pager, next"
            background
            @current-change="onChannelPageChange"
            @size-change="onChannelSizeChange"
          />
        </div>
      </div>
    </template>

    <!-- ============ 路由规则 ============ -->
    <template v-else-if="activeTab === 'routes'">
      <div v-if="routesLoading" class="paper-card loading-state">加载中…</div>
      <div v-else-if="routesError" class="paper-card err-state">加载失败：{{ routesError }} <el-button link type="primary" @click="loadRoutes">重试</el-button></div>
      <div v-else-if="routes.length === 0" class="paper-card empty-state">
        <div class="empty-mark">◇</div><p>暂无路由规则</p><small>可选执行演示 SQL 载入样例规则。</small>
      </div>
      <div v-else class="paper-card table-card">
        <el-table :data="routes" stripe border size="small">
          <el-table-column prop="name" label="规则名称" min-width="150" />
          <el-table-column prop="triggerCondition" label="触发条件 (When)" min-width="240">
            <template #default="{ row }"><span class="mono">{{ row.triggerCondition || '—' }}</span></template>
          </el-table-column>
          <el-table-column prop="channelName" label="目标渠道 (Then)" min-width="130">
            <template #default="{ row }">{{ row.channelName || row.channelId || '—' }}</template>
          </el-table-column>
          <el-table-column prop="priority" label="优先级" width="90" align="center" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <span class="status-tag" :class="row.status === 1 ? 'st-on' : 'st-off'">{{ row.status === 1 ? '生效' : '停用' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </template>

    <!-- ============ 渠道日志 ============ -->
    <template v-else-if="activeTab === 'logs'">
      <div class="filter-bar paper-card">
        <el-select v-model="logQuery.channelId" placeholder="渠道" clearable filterable style="width: 200px">
          <el-option v-for="c in allChannels" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
        <el-select v-model="logQuery.level" placeholder="级别" clearable style="width: 130px">
          <el-option label="INFO" value="INFO" />
          <el-option label="WARN" value="WARN" />
          <el-option label="ERROR" value="ERROR" />
        </el-select>
        <el-button type="primary" class="filter-btn" @click="reloadLogs">查询</el-button>
      </div>
      <div v-if="logsLoading && !logsLoaded" class="paper-card loading-state">加载中…</div>
      <div v-else-if="logsError" class="paper-card err-state">加载失败：{{ logsError }} <el-button link type="primary" @click="reloadLogs">重试</el-button></div>
      <div v-else-if="logs.list.length === 0" class="paper-card empty-state">
        <div class="empty-mark">◇</div><p>暂无渠道日志</p>
      </div>
      <div v-else class="paper-card table-card">
        <el-table :data="logs.list" stripe border size="small">
          <el-table-column prop="channelName" label="渠道" min-width="130">
            <template #default="{ row }">
              <span class="channel-name">{{ row.channelName || row.channelId || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="级别" width="90">
            <template #default="{ row }">
              <span class="status-tag" :class="logLevelClass(row.level)">{{ row.level }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="content" label="事件" min-width="320" />
          <el-table-column prop="createdAt" label="时间" width="170" />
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

    <!-- 渠道详情弹窗 -->
    <el-dialog v-model="detailVisible" :title="detail?.channel.name || '渠道详情'" width="560px">
      <div v-if="detailError" class="err-state">加载失败：{{ detailError }} <el-button link type="primary" @click="retryDetail">重试</el-button></div>
      <div v-else-if="detailLoading">加载中…</div>
      <template v-else-if="detail">
        <div class="detail-grid">
          <div><span class="detail-label">渠道编码</span><span class="mono">{{ detail.channel.code }}</span></div>
          <div><span class="detail-label">商户号</span><span class="mono">{{ detail.channel.merchantNo || '—' }}</span></div>
          <div><span class="detail-label">费率</span><span class="mono">{{ feePercent(detail.channel.feeRate) }}</span></div>
          <div><span class="detail-label">支持方式</span><span>{{ detail.channel.supportedMethods || '—' }}</span></div>
          <div><span class="detail-label">状态</span><span>{{ detail.channel.status === 'ENABLED' ? '启用' : '停用' }}</span></div>
          <div><span class="detail-label">默认渠道</span><span>{{ detail.channel.isDefault ? '是' : '否' }}</span></div>
        </div>
        <div v-if="canRouteView" class="detail-routes">
          <h4>关联路由规则</h4>
          <div v-if="detail.routes.length === 0" class="hint">该渠道暂无关联路由规则</div>
          <div v-for="r in detail.routes" :key="r.id" class="route-brief">
            <span class="route-name">{{ r.name }}</span>
            <span class="mono route-cond">{{ r.triggerCondition || '无条件' }}</span>
            <span class="route-priority">P{{ r.priority ?? '—' }}</span>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { can } from '@/api/auth'
import {
  listChannels, getChannelDetail, listRouteRules, listChannelLogs, feePercent,
  type ChannelVo, type ChannelDetailVo, type RouteRuleVo, type ChannelLogVo,
  type ChannelQuery, type ChannelLogQuery,
} from '@/api/adminChannel'

const canRouteView = can('channel:route:view')
const canLogView = can('channel:log:view')
const activeTab = ref<'list' | 'routes' | 'logs'>('list')

// ---- 渠道列表 ----
const channels = reactive<{ list: ChannelVo[]; total: number }>({ list: [], total: 0 })
const channelQuery = reactive<ChannelQuery>({ keyword: '', status: undefined, page: 1, pageSize: 20 })
const loading = ref(false)
const loaded = ref(false)
const error = ref('')

// 全量渠道：用于指标口径与日志筛选下拉，避免受列表分页/关键字筛选影响（后端单页上限 200，渠道为配置类小数据量）
const allChannels = ref<ChannelVo[]>([])
async function loadAllChannels() {
  try {
    const res = await listChannels({ page: 1, pageSize: 200 })
    allChannels.value = res.list
  } catch {
    allChannels.value = []
  }
}

const enabledCount = computed(() => allChannels.value.filter((c) => c.status === 'ENABLED').length)
const defaultName = computed(() => allChannels.value.find((c) => c.isDefault)?.name || '—')
const methodCount = computed(() => {
  const set = new Set<string>()
  allChannels.value.forEach((c) => (c.supportedMethods || '').split(',').forEach((m) => m.trim() && set.add(m.trim())))
  return set.size
})

// 请求序号：仅采纳最后一次请求的结果，避免并发请求旧响应覆盖新响应造成列表闪动
let channelReqSeq = 0
async function loadChannels() {
  const seq = ++channelReqSeq
  loading.value = true
  error.value = ''
  try {
    const res = await listChannels({ ...channelQuery })
    if (seq !== channelReqSeq) return // 已有更新的请求，丢弃过期响应
    channels.list = res.list
    channels.total = res.total
    loaded.value = true
  } catch (e: any) {
    if (seq === channelReqSeq) error.value = e?.message || '加载失败'
  } finally {
    if (seq === channelReqSeq) loading.value = false
  }
}
// 分页器为受控模式：仅在此显式改页码/页大小并加载一次，避免 v-model 与 current-change 双重触发请求
function onChannelPageChange(page: number) { channelQuery.page = page; loadChannels() }
function onChannelSizeChange(size: number) { channelQuery.pageSize = size; channelQuery.page = 1; loadChannels() }
function reloadChannels() { channelQuery.page = 1; loadChannels() }
function resetChannelQuery() {
  channelQuery.keyword = ''
  channelQuery.status = undefined
  reloadChannels()
}

// ---- 路由规则 ----
const routes = ref<RouteRuleVo[]>([])
const routesLoading = ref(false)
const routesError = ref('')
async function loadRoutes() {
  routesLoading.value = true
  routesError.value = ''
  try { routes.value = await listRouteRules() }
  catch (e: any) { routesError.value = e?.message || '加载失败' }
  finally { routesLoading.value = false }
}

// ---- 渠道日志 ----
const logs = reactive<{ list: ChannelLogVo[]; total: number }>({ list: [], total: 0 })
const logQuery = reactive<ChannelLogQuery>({ channelId: undefined, level: undefined, page: 1, pageSize: 20 })
const logsLoading = ref(false)
const logsLoaded = ref(false)
const logsError = ref('')
let logReqSeq = 0
async function loadLogs() {
  const seq = ++logReqSeq
  logsLoading.value = true
  logsError.value = ''
  try {
    const res = await listChannelLogs({ ...logQuery })
    if (seq !== logReqSeq) return
    logs.list = res.list
    logs.total = res.total
    logsLoaded.value = true
  } catch (e: any) { if (seq === logReqSeq) logsError.value = e?.message || '加载失败' }
  finally { if (seq === logReqSeq) logsLoading.value = false }
}
function onLogPageChange(page: number) { logQuery.page = page; loadLogs() }
function onLogSizeChange(size: number) { logQuery.pageSize = size; logQuery.page = 1; loadLogs() }
function reloadLogs() { logQuery.page = 1; loadLogs() }

function logLevelClass(level: string): string {
  return level === 'ERROR' ? 'st-err' : level === 'WARN' ? 'st-warn' : 'st-on'
}

// ---- 详情弹窗 ----
const detailVisible = ref(false)
const detail = ref<ChannelDetailVo | null>(null)
const detailLoading = ref(false)
const detailError = ref('')
let detailRow: ChannelVo | null = null
async function openDetail(row: ChannelVo) {
  detailRow = row
  detailVisible.value = true
  detail.value = null
  detailError.value = ''
  detailLoading.value = true
  // 详情接口已内嵌关联路由概要（字段与路由列表一致），无需再单独请求 /routes
  try { detail.value = await getChannelDetail(row.id) }
  catch (e: any) { detailError.value = e?.message || '加载失败' }
  finally { detailLoading.value = false }
}
function retryDetail() { if (detailRow) openDetail(detailRow) }

function switchTab(tab: 'list' | 'routes' | 'logs') {
  activeTab.value = tab
  if (tab === 'routes' && routes.value.length === 0 && !routesError.value) loadRoutes()
  if (tab === 'logs' && !logsLoaded.value) loadLogs()
}

onMounted(() => { loadChannels(); loadAllChannels() })
</script>

<style scoped>
.channel-view { display: flex; flex-direction: column; gap: 18px; }
.eyebrow { display: inline-block; font-size: 11px; letter-spacing: 1px; color: var(--ink-faint); margin-bottom: 6px; }
h2 { font-family: var(--font-serif); font-size: 22px; font-weight: 500; margin: 0 0 4px; }
.page-head p { margin: 0; font-size: 12px; color: var(--ink-soft); }

.channel-tabs { display: flex; gap: 6px; border-bottom: 1px solid var(--line); }
.channel-tab {
  font-family: var(--font-sans); font-size: 13px; color: var(--ink-soft);
  background: transparent; border: none; border-bottom: 2px solid transparent;
  padding: 8px 16px; cursor: pointer;
}
.channel-tab.active { color: var(--cinnabar); border-bottom-color: var(--cinnabar); font-weight: 600; }

.metric-row { display: grid; grid-template-columns: repeat(4, 1fr); gap: 0; border: 1px solid var(--line); border-radius: 4px; overflow: hidden; }
.metric { border: none; border-right: 1px solid var(--line); border-radius: 0; padding: 14px 18px; display: flex; flex-direction: column; gap: 6px; }
.metric:last-child { border-right: none; }
.metric-label { font-size: 11px; color: var(--ink-faint); }
.metric-value { font-family: var(--font-serif); font-size: 22px; color: var(--ink); font-variant-numeric: tabular-nums; }
.metric-value.default-value { font-size: 16px; color: var(--cinnabar); }

.filter-bar { padding: 12px 14px; display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
/* 固定宽度：避免按钮 loading 态图标出现/消失时宽度变化，推动相邻按钮造成抖动 */
.filter-btn { width: 84px; flex: 0 0 auto; margin: 0; }
.table-card { padding: 12px; }
.pager { display: flex; justify-content: flex-end; padding-top: 12px; }
.channel-name { font-weight: 600; margin-right: 6px; }
.tag-default { font-size: 10px; color: var(--cinnabar); border: 1px solid var(--cinnabar); border-radius: 2px; padding: 1px 5px; }
.mono { font-family: ui-monospace, 'SFMono-Regular', Menlo, monospace; font-size: 12px; color: var(--ink-soft); }
.status-tag { font-size: 11px; padding: 2px 8px; border-radius: 10px; border: 1px solid var(--line); }
.st-on { color: #3f8f78; background: #e2f0e9; border-color: #3f8f78; }
.st-off { color: var(--ink-faint); background: var(--paper-deep); }
.st-warn { color: #a5741f; background: #faf0d8; border-color: #c08a2e; }
.st-err { color: var(--cinnabar); background: var(--cinnabar-soft, #f7e6e2); border-color: var(--cinnabar); }

.loading-state, .empty-state, .err-state { padding: 32px; text-align: center; color: var(--ink-soft); font-size: 13px; }
.empty-mark { font-size: 30px; color: var(--line-strong); margin-bottom: 8px; }
.empty-state p { margin: 0 0 6px; font-size: 14px; }
.empty-state small { color: var(--ink-faint); font-size: 11px; }

.detail-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px 20px; }
.detail-grid > div { display: flex; flex-direction: column; gap: 4px; font-size: 13px; }
.detail-label { font-size: 11px; color: var(--ink-faint); }
.detail-routes { margin-top: 18px; border-top: 1px solid var(--line); padding-top: 12px; }
h4 { font-family: var(--font-serif); font-size: 14px; font-weight: 500; margin: 0 0 10px; }
.route-brief { display: flex; align-items: center; gap: 10px; padding: 6px 0; border-bottom: 1px dashed var(--line); font-size: 12px; }
.route-name { min-width: 100px; font-weight: 600; }
.route-cond { flex: 1; }
.route-priority { color: var(--cinnabar); }
.hint { font-size: 12px; color: var(--ink-faint); }

@media (max-width: 760px) {
  .metric-row { grid-template-columns: repeat(2, 1fr); }
  .metric:nth-child(2) { border-right: none; }
}
</style>
