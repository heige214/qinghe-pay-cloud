<template>
  <div class="settlement-page">
    <div class="page-head">
      <div class="head-title">
        <span class="module-no">05</span>
        <div>
          <h2>Settlement · 清结算中心</h2>
          <p>结算批次、对账差异核销与结算规则对照</p>
        </div>
      </div>
      <div class="head-actions">
        <button v-if="canExport" type="button" class="btn ghost" :disabled="exporting" @click="doExport('RECONCILIATION')">
          {{ exporting ? '生成中…' : '导出对账单' }}
        </button>
        <button v-if="canExport" type="button" class="btn ghost" :disabled="exporting" @click="doExport('SETTLEMENT_ITEMS')">
          导出明细
        </button>
        <button v-if="canReconcile" type="button" class="btn primary" @click="doReconcile">发起对账</button>
      </div>
    </div>

    <div v-if="loading" class="state-card paper-card"><span class="spinner" />正在加载清结算数据…</div>
    <div v-else-if="error" class="state-card paper-card error">
      <strong>加载失败</strong><p>{{ error }}</p>
      <button type="button" class="btn ghost" @click="load">重试</button>
    </div>

    <template v-else>
      <p v-if="notice" class="notice paper-card">{{ notice }}</p>

      <section class="kpi-grid">
        <div class="kpi paper-card">
          <span class="kpi-label">今日已结算</span>
          <strong class="kpi-value">{{ fen2yuan(overview?.todaySettledAmount) }}</strong>
          <span class="kpi-sub">PAID · 今日</span>
        </div>
        <div class="kpi paper-card">
          <span class="kpi-label">在途结算</span>
          <strong class="kpi-value">{{ fen2yuan(overview?.inTransitAmount) }}</strong>
          <span class="kpi-sub">PENDING / CONFIRMED</span>
        </div>
        <div class="kpi paper-card">
          <span class="kpi-label">对账完成率</span>
          <strong class="kpi-value">{{ rate(overview?.reconcileCompletionRate) }}</strong>
          <span class="kpi-sub">HANDLED / 全部差异</span>
        </div>
        <div class="kpi paper-card">
          <span class="kpi-label">对账差异</span>
          <strong class="kpi-value tone-danger">{{ overview?.diffCount ?? 0 }}</strong>
          <span class="kpi-sub">待处理笔数</span>
        </div>
      </section>

      <div class="columns">
        <section class="paper-card batches">
          <div class="section-head">
            <strong>结算批次</strong>
            <div class="filters">
              <select v-model="cycleFilter" @change="loadBatches">
                <option value="">全部周期</option>
                <option value="T0">T+0</option>
                <option value="T1">T+1</option>
                <option value="WEEKLY">周结</option>
                <option value="MONTHLY">月结</option>
              </select>
              <button v-if="canBatchRun" type="button" class="btn ghost sm" @click="doGenerate">生成批次</button>
            </div>
          </div>
          <div class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>批次号</th><th>结算主体</th><th>周期</th><th>交易笔数</th>
                  <th>结算金额</th><th>到账时间</th><th>状态</th><th />
                </tr>
              </thead>
              <tbody>
                <tr v-for="b in batches.list" :key="b.id" @click="openBatch(b.id)">
                  <td class="mono">{{ b.batchNo }}</td>
                  <td>{{ b.subject }}</td>
                  <td>{{ cycleLabel(b.cycle) }}</td>
                  <td>{{ b.itemCount }}</td>
                  <td class="mono">{{ fen2yuan(b.totalAmount) }}</td>
                  <td>{{ b.arrivedAt || '—' }}</td>
                  <td><span class="badge" :class="statusClass(b.status)">{{ b.statusLabel }}</span></td>
                  <td>
                    <button v-if="canSettleRun && (b.status === 'PENDING' || b.status === 'CONFIRMED')"
                      type="button" class="btn ghost xs" @click.stop="doConfirm(b)">结算代发</button>
                  </td>
                </tr>
                <tr v-if="!batches.list.length"><td colspan="8" class="empty">暂无结算批次</td></tr>
              </tbody>
            </table>
          </div>
          <div class="pager">
            <span>共 {{ batches.total }} 条</span>
            <button type="button" class="btn ghost xs" :disabled="batchPage <= 1" @click="batchPage--; loadBatches()">上一页</button>
            <span>{{ batchPage }}</span>
            <button type="button" class="btn ghost xs" :disabled="batchPage * 20 >= batches.total" @click="batchPage++; loadBatches()">下一页</button>
          </div>

          <div v-if="selectedBatch" class="detail">
            <div class="section-head">
              <strong>{{ selectedBatch.batchNo }} · 结算明细</strong>
              <button type="button" class="btn ghost xs" @click="selectedBatch = null; batchItems = { list: [], total: 0 }">关闭</button>
            </div>
            <table>
              <thead><tr><th>账户/门店</th><th>应结</th><th>手续费</th><th>分账金额</th><th>状态</th></tr></thead>
              <tbody>
                <tr v-for="it in batchItems.list" :key="it.id">
                  <td>{{ it.accountName || it.storeName || '—' }}</td>
                  <td class="mono">{{ fen2yuan(it.dueAmount) }}</td>
                  <td class="mono">{{ fen2yuan(it.feeAmount) }}</td>
                  <td class="mono">{{ fen2yuan(it.splitAmount) }}</td>
                  <td>{{ it.status }}</td>
                </tr>
                <tr v-if="!batchItems.list.length"><td colspan="5" class="empty">该批次暂无明细</td></tr>
              </tbody>
            </table>
          </div>
        </section>

        <aside class="side">
          <section class="paper-card diffs">
            <div class="section-head"><strong>待处理对账差异</strong></div>
            <div v-for="d in diffs.list" :key="d.id" class="diff-card">
              <div class="diff-top">
                <span>{{ d.channelName || d.channelId || '渠道' }}</span>
                <span class="badge">{{ d.diffTypeLabel }}</span>
              </div>
              <div class="diff-amount">{{ fen2yuan(d.diffAmount) }} <span class="diff-count">×{{ d.count }}</span></div>
              <button v-if="canDiffHandle" type="button" class="btn primary xs" @click="handleDiff(d)">核销</button>
            </div>
            <p v-if="!diffs.list.length" class="empty">无待处理差异</p>
          </section>

          <section class="paper-card rules">
            <div class="section-head"><strong>结算规则对照表</strong></div>
            <table>
              <thead><tr><th>主体</th><th>周期</th><th>执行时间</th><th>触发</th></tr></thead>
              <tbody>
                <tr v-for="s in rule?.subjects ?? []" :key="s.subjectType">
                  <td>{{ s.subjectName }}</td>
                  <td>{{ cycleLabel(s.cycle) }}</td>
                  <td>{{ s.execTime }}</td>
                  <td>{{ s.manualTrigger ? '手动' : '自动' }}</td>
                </tr>
              </tbody>
            </table>
          </section>
        </aside>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { can } from '@/api/auth'
import {
  settlementApi, fen2yuan,
  type OverviewVo, type RuleVo, type BatchVo, type ItemVo, type DiffVo,
  type PageResult,
} from '@/api/adminSettlement'

const loading = ref(true)
const error = ref('')
const notice = ref('')
const overview = ref<OverviewVo | null>(null)
const rule = ref<RuleVo | null>(null)
const batches = ref<PageResult<BatchVo>>({ list: [], total: 0 })
const batchItems = ref<PageResult<ItemVo>>({ list: [], total: 0 })
const diffs = ref<PageResult<DiffVo>>({ list: [], total: 0 })
const cycleFilter = ref('')
const batchPage = ref(1)
const selectedBatch = ref<BatchVo | null>(null)
const exporting = ref(false)

const canBatchRun = computed(() => can('settle:batch:run'))
const canSettleRun = computed(() => can('settle:run'))
const canDiffHandle = computed(() => can('reconcile:diff:handle'))
const canReconcile = computed(() => can('reconcile:batch:create'))
const canExport = computed(() => can('report:export'))

function rate(v: number | undefined) { return `${Math.round((v ?? 0) * 100)}%` }
function cycleLabel(c: string) {
  return ({ T0: 'T+0', T1: 'T+1', WEEKLY: '周结', MONTHLY: '月结' } as Record<string, string>)[c] ?? c
}
function statusClass(s: string) { return s === 'PAID' ? 'ok' : s === 'CONFIRMED' ? 'confirm' : 'pending' }

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [ov, ru] = await Promise.all([settlementApi.overview(), settlementApi.rule()])
    overview.value = ov
    rule.value = ru
    await Promise.all([loadBatches(), loadDiffs()])
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
}

async function loadBatches() {
  batches.value = await settlementApi.batches({ cycle: cycleFilter.value || undefined, page: batchPage.value })
}
async function loadDiffs() {
  diffs.value = await settlementApi.diffs({ handle_status: 'PENDING' })
}
async function openBatch(id: string) {
  selectedBatch.value = batches.value.list.find(b => b.id === id) ?? null
  batchItems.value = await settlementApi.items({ batch_id: id })
}
function flash(msg: string) {
  notice.value = msg
  window.setTimeout(() => { notice.value = '' }, 3200)
}
async function doGenerate() {
  const subjectType = window.prompt('选择结算主体：CHAIN_STORE（连锁门店）/ SUB_MERCHANT（子商户）/ HQ（集团总部）/ CORPORATE（对公）', 'CHAIN_STORE')
  if (!subjectType) return
  try {
    const b = await settlementApi.generateBatch({ subjectType })
    flash(`已生成批次 ${b.batchNo}`)
    await Promise.all([loadBatches(), settlementApi.overview().then(v => overview.value = v)])
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function doConfirm(b: BatchVo) {
  if (!window.confirm(`确认对批次 ${b.batchNo} 结算代发？此操作将推进状态并写入审计。`)) return
  try {
    await settlementApi.confirm(b.id)
    flash(`批次 ${b.batchNo} 已结算`)
    selectedBatch.value = null
    await Promise.all([loadBatches(), settlementApi.overview().then(v => overview.value = v)])
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function doReconcile() {
  const today = new Date().toISOString().slice(0, 10)
  try {
    const r = await settlementApi.reconcile({ statDate: today })
    flash(`已发起对账，差异 ${r.diffCount} 笔`)
    await Promise.all([loadDiffs(), settlementApi.overview().then(v => overview.value = v)])
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function handleDiff(d: DiffVo) {
  const remark = window.prompt(`核销差异 ${d.orderNo || d.id}，请填写处理说明：`, '')
  if (remark === null) return
  try {
    await settlementApi.handleDiff(d.id, remark)
    flash('差异已核销')
    await Promise.all([loadDiffs(), settlementApi.overview().then(v => overview.value = v)])
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function doExport(type: string) {
  exporting.value = true
  try {
    const t = await settlementApi.createExport({ type })
    flash(`导出任务已创建：${t.taskId}`)
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
  finally { exporting.value = false }
}

onMounted(load)
</script>

<style scoped>
.settlement-page { padding: 1.5rem; }
.paper-card { background: var(--card); border: 0.5px solid var(--border); border-radius: var(--border-radius-lg); padding: 1rem 1.25rem; }
.page-head { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 1.25rem; }
.head-title { display: flex; align-items: center; gap: 12px; }
.module-no { font-family: var(--font-serif); font-size: 22px; color: var(--muted-foreground); }
.head-title h2 { font-size: 15px; font-weight: 500; margin: 0; }
.head-title p { font-size: 13px; color: var(--muted-foreground); margin: 2px 0 0; }
.head-actions { display: flex; gap: 8px; flex-wrap: wrap; }
.btn { font: inherit; font-size: 13px; padding: 6px 12px; border-radius: var(--border-radius-md); border: 0.5px solid var(--border); background: transparent; color: var(--foreground); cursor: pointer; }
.btn.primary { background: var(--secondary); }
.btn.sm { padding: 4px 10px; font-size: 12px; }
.btn.xs { padding: 2px 8px; font-size: 11px; }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.state-card { text-align: center; padding: 3rem; color: var(--muted-foreground); }
.state-card.error strong { color: var(--status-danger); display: block; margin-bottom: 8px; }
.notice { margin-bottom: 1rem; font-size: 13px; }
.spinner { display: inline-block; width: 12px; height: 12px; border: 2px solid var(--border); border-top-color: var(--foreground); border-radius: 50%; animation: spin 0.8s linear infinite; margin-right: 6px; }
@keyframes spin { to { transform: rotate(360deg); } }
.kpi-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 1.25rem; }
.kpi { display: flex; flex-direction: column; gap: 4px; }
.kpi-label { font-size: 13px; color: var(--muted-foreground); }
.kpi-value { font-size: 24px; font-weight: 500; }
.kpi-sub { font-size: 12px; color: var(--muted-foreground); }
.tone-danger { color: var(--status-danger); }
.columns { display: grid; grid-template-columns: minmax(0, 2fr) minmax(0, 1fr); gap: 12px; }
.side { display: flex; flex-direction: column; gap: 12px; }
.section-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 12px; }
.section-head strong { font-size: 13px; font-weight: 500; }
.filters { display: flex; gap: 8px; }
.filters select { font-size: 12px; padding: 4px 8px; border-radius: var(--border-radius-md); border: 0.5px solid var(--border); background: var(--background); color: var(--foreground); }
.table-wrap { overflow-x: auto; }
table { width: 100%; border-collapse: collapse; font-size: 12px; table-layout: fixed; }
th, td { text-align: left; padding: 8px 6px; border-bottom: 0.5px solid var(--border); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
th { color: var(--muted-foreground); font-weight: 400; }
tbody tr { cursor: pointer; }
.mono { font-family: var(--font-mono); }
.empty { color: var(--muted-foreground); text-align: center; padding: 16px; cursor: default; }
.badge { display: inline-block; font-size: 11px; padding: 1px 8px; border-radius: 10px; background: var(--muted); }
.badge.ok { background: var(--status-success-surface); color: var(--status-success); }
.badge.confirm { background: var(--status-warning-surface); color: var(--status-warning); }
.badge.pending { background: var(--muted); color: var(--muted-foreground); }
.pager { display: flex; align-items: center; gap: 8px; margin-top: 10px; font-size: 12px; color: var(--muted-foreground); }
.detail { margin-top: 16px; border-top: 0.5px solid var(--border); padding-top: 12px; }
.diff-card { border: 0.5px solid var(--border); border-radius: var(--border-radius-md); padding: 8px 10px; margin-bottom: 8px; display: flex; flex-direction: column; gap: 6px; }
.diff-top { display: flex; justify-content: space-between; font-size: 12px; }
.diff-amount { font-family: var(--font-mono); font-size: 15px; color: var(--status-danger); }
.diff-count { font-size: 11px; color: var(--muted-foreground); }
</style>
