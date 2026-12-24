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
        <section id="settlement-batches" class="paper-card batches">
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
                  <th class="batch-no-col">批次号</th><th>结算主体</th><th>周期</th><th>交易笔数</th>
                  <th>结算金额</th><th>到账时间</th><th>状态</th><th />
                </tr>
              </thead>
              <tbody>
                <tr v-for="b in batches.list" :key="b.id" :class="{ 'row-highlight': b.batchNo === highlightBatchNo }" @click="openBatch(b.id)">
                  <td class="mono batch-no-col">{{ b.batchNo }}</td>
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
          <section v-if="canReconView" class="paper-card recon-panel">
            <div class="section-head">
              <strong>对账批次（演示口径）</strong>
              <button v-if="canReconcile" type="button" class="btn primary xs" @click="doReconcile">发起对账</button>
            </div>
            <div class="recon-filters">
              <label>统计日期<input v-model="reconStatDate" type="date" /></label>
              <label>渠道 ID<input v-model.trim="reconChannelId" placeholder="留空=全渠道" /></label>
              <button type="button" class="btn ghost xs" :disabled="reconLoading" @click="loadReconBatches">查询历史</button>
              <button type="button" class="btn ghost xs" @click="clearReconFilters">全部</button>
            </div>
            <p class="recon-note">
              演示口径：平台账 = 当日订单实付 − 已退款净额；渠道账按净额模拟 LONG/SHORT/FEE 差异，非真实渠道账单。同日全渠道与按渠道批次互斥，避免重复差异。
            </p>
            <table>
              <thead><tr><th>日期</th><th>渠道</th><th>平台净额</th><th>渠道金额</th><th>差异</th><th>状态</th></tr></thead>
              <tbody>
                <tr v-for="rb in reconBatches.list" :key="rb.id">
                  <td class="num">{{ rb.statDate }}</td>
                  <td>{{ rb.channelName || rb.channelId || '全渠道' }}</td>
                  <td class="num">{{ fen2yuan(rb.platformAmount) }}</td>
                  <td class="num">{{ fen2yuan(rb.channelAmount) }}</td>
                  <td class="num">{{ rb.diffCount }} 笔</td>
                  <td><span class="badge" :class="reconStatusClass(rb.status)">{{ reconStatusLabel(rb.status) }}</span></td>
                </tr>
                <tr v-if="!reconBatches.list.length"><td colspan="6" class="empty">暂无对账批次</td></tr>
              </tbody>
            </table>
          </section>

          <section class="paper-card diffs">
            <div class="section-head">
              <strong>对账差异</strong>
              <div class="diff-tabs">
                <button type="button" class="diff-tab" :class="{ active: diffTab === 'PENDING' }" @click="diffTab = 'PENDING'; loadDiffs()">待处理 {{ pendingCount }}</button>
                <button type="button" class="diff-tab" :class="{ active: diffTab === 'HANDLED' }" @click="diffTab = 'HANDLED'; loadDiffs()">已核销</button>
              </div>
            </div>
            <div v-for="d in diffs.list" :key="d.id" class="diff-card">
              <div class="diff-top">
                <span>{{ d.orderNo || d.channelName || d.channelId || '渠道' }}</span>
                <span class="badge" :class="d.handleStatus === 'HANDLED' ? 'ok' : ''">{{ d.diffTypeLabel }}</span>
              </div>
              <div class="diff-amount">{{ fen2yuan(d.diffAmount) }} <span class="diff-count">×{{ d.count }}</span></div>
              <template v-if="d.handleStatus === 'HANDLED'">
                <div class="diff-meta">核销人 {{ d.handledBy || '—' }} · {{ d.createdAt }}</div>
                <div v-if="d.remark" class="diff-meta">备注：{{ d.remark }}</div>
              </template>
              <button v-else-if="canDiffHandle" type="button" class="btn primary xs" @click="handleDiff(d)">核销</button>
            </div>
            <p v-if="!diffs.list.length" class="empty">{{ diffTab === 'HANDLED' ? '暂无已核销差异' : '无待处理差异' }}</p>
          </section>

          <section class="paper-card rules">
            <div class="section-head">
              <strong>结算规则（可配置）</strong>
              <button v-if="canRuleEdit" type="button" class="btn ghost xs" @click="openRuleEdit()">新建规则</button>
            </div>
            <table>
              <thead><tr><th>主体 / 规则</th><th>周期 · 执行</th><th>状态</th><th /></tr></thead>
              <tbody>
                <tr v-for="it in rule?.items ?? []" :key="it.id">
                  <td :title="it.name">{{ it.subjectName }}<div class="rule-sub">{{ it.name }}</div></td>
                  <td>{{ cycleLabel(it.cycle) }}<div class="rule-sub">{{ it.triggerExpr || it.cutoffTime || '—' }} · {{ it.triggerMode === 'MANUAL' ? '手动' : '自动' }}</div></td>
                  <td><span class="badge" :class="it.status === 1 ? 'ok' : 'pending'">{{ it.status === 1 ? '启用' : '停用' }}</span></td>
                  <td class="rule-ops">
                    <button v-if="it.triggerMode === 'MANUAL' && canBatchRun" type="button" class="btn ghost xs" :title="'触发 ' + it.name" @click="doTriggerRule(it)">触发</button>
                    <button v-if="canRuleEdit" type="button" class="btn ghost xs" title="编辑" @click="openRuleEdit(it)">改</button>
                    <button v-if="canRuleEdit" type="button" class="btn ghost xs" title="启停" @click="doToggleRule(it)">{{ it.status === 1 ? '停' : '启' }}</button>
                    <button v-if="canRuleEdit" type="button" class="btn ghost xs" title="删除" @click="doDeleteRule(it)">删</button>
                  </td>
                </tr>
                <tr v-if="!rule?.items?.length"><td colspan="4" class="empty">暂无规则</td></tr>
              </tbody>
            </table>
            <p class="rule-note">规则存服务端，修改后对新批次生效；已生成批次不受影响。</p>
          </section>
        </aside>
      </div>

      <div v-if="ruleEditOpen" class="modal-mask" @click.self="ruleEditOpen = false">
        <div class="modal paper-card">
          <div class="section-head"><strong>{{ ruleForm.id ? '编辑' : '新建' }}结算规则</strong><button type="button" class="btn ghost xs" @click="ruleEditOpen = false">关闭</button></div>
          <p class="modal-hint">规则保存到服务端，修改只对之后生成的批次生效，已生成批次不回改。每次改动留操作日志。</p>
          <p v-if="ruleError" class="modal-error">{{ ruleError }}</p>
          <div class="form-grid">
            <label>规则名称<input v-model="ruleForm.name" placeholder="如：连锁门店 · 标准结算" /></label>
            <label>主体类型
              <select v-model="ruleForm.subjectType">
                <option value="CHAIN_STORE">连锁门店</option>
                <option value="SUB_MERCHANT">平台子商户</option>
                <option value="HQ">集团总部</option>
                <option value="CORPORATE">对公账户</option>
              </select>
            </label>
            <label>适用对象
              <select v-model="ruleForm.scopeType">
                <option value="ALL">全部</option><option value="STORE">指定门店</option><option value="SUB_MERCHANT">指定子商户</option>
              </select>
            </label>
            <label v-if="ruleForm.scopeType !== 'ALL'">对象ID<input v-model="ruleForm.scopeId" placeholder="门店/子商户ID" /></label>
            <label>结算周期
              <select v-model="ruleForm.cycle">
                <option value="T0">T+0</option><option value="T1">T+1</option>
                <option value="WEEKLY">周结</option><option value="MONTHLY">月结</option>
              </select>
            </label>
            <label>截止时间<input v-model="ruleForm.cutoffTime" placeholder="09:00:00" /></label>
            <label>触发方式
              <select v-model="ruleForm.triggerMode">
                <option value="AUTO">自动执行</option><option value="MANUAL">手动触发</option>
              </select>
            </label>
            <label>执行描述<input v-model="ruleForm.triggerExpr" placeholder="如：次日09:00 / 周一10:00" /></label>
            <label>最低结算额（分）<input v-model.number="ruleForm.minAmount" type="number" min="0" /></label>
            <label>状态<select v-model.number="ruleForm.status"><option :value="1">启用</option><option :value="0">停用</option></select></label>
          </div>
          <div class="modal-actions">
            <button type="button" class="btn ghost" @click="ruleEditOpen = false">取消</button>
            <button type="button" class="btn primary" :disabled="ruleSaving" @click="saveRule">{{ ruleSaving ? '保存中…' : '保存' }}</button>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { can } from '@/api/auth'
import {
  settlementApi, fen2yuan, downloadExportCsv, saveCsv,
  type OverviewVo, type RuleVo, type BatchVo, type ItemVo, type DiffVo,
  type PageResult, type RuleSaveReq, type RuleItemVo, type ReconBatchVo,
} from '@/api/adminSettlement'

const loading = ref(true)
const error = ref('')
const notice = ref('')
const overview = ref<OverviewVo | null>(null)
const rule = ref<RuleVo | null>(null)
const batches = ref<PageResult<BatchVo>>({ list: [], total: 0 })
const batchItems = ref<PageResult<ItemVo>>({ list: [], total: 0 })
const diffs = ref<PageResult<DiffVo>>({ list: [], total: 0 })
const reconBatches = ref<PageResult<ReconBatchVo>>({ list: [], total: 0 })
const reconStatDate = ref(localDateKey())
const reconChannelId = ref('')
const reconLoading = ref(false)
const diffTab = ref<'PENDING' | 'HANDLED'>('PENDING')

/** 本地时区 yyyy-MM-dd（toISOString 为 UTC，东八区 00:00-07:59 会取到昨天） */
function localDateKey(d = new Date()): string {
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${y}-${m}-${day}`
}
const pendingCount = computed(() => overview.value?.diffCount ?? 0)
const cycleFilter = ref('')
const batchPage = ref(1)
const highlightBatchNo = ref('')
const selectedBatch = ref<BatchVo | null>(null)
const exporting = ref(false)
const ruleEditOpen = ref(false)
const ruleSaving = ref(false)
const ruleError = ref('')
const emptyRuleForm = (): RuleSaveReq => ({
  name: '', subjectType: 'CHAIN_STORE', scopeType: 'ALL', scopeId: '',
  cycle: 'T1', cutoffTime: '09:00:00', triggerMode: 'AUTO', triggerExpr: '',
  minAmount: 0, status: 1,
})
const ruleForm = reactive<RuleSaveReq>(emptyRuleForm())

const canRuleEdit = computed(() => can('settle:rule:edit'))
const canBatchRun = computed(() => can('settle:batch:run'))
const canSettleRun = computed(() => can('settle:run'))
const canDiffHandle = computed(() => can('reconcile:diff:handle'))
const canReconcile = computed(() => can('reconcile:batch:create'))
const canReconView = computed(() => can('reconcile:batch:view'))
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
    await Promise.all([loadBatches(), loadDiffs(), canReconView.value ? loadReconBatches() : Promise.resolve()])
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
  diffs.value = await settlementApi.diffs({ handle_status: diffTab.value })
}
async function loadReconBatches() {
  if (!canReconView.value) return
  reconLoading.value = true
  try {
    reconBatches.value = await settlementApi.reconBatches({
      stat_date: reconStatDate.value || undefined,
      channel_id: reconChannelId.value.trim() || undefined,
      page: 1,
      pageSize: 20,
    })
  } finally {
    reconLoading.value = false
  }
}
function clearReconFilters() {
  reconStatDate.value = ''
  reconChannelId.value = ''
  loadReconBatches()
}
function reconStatusLabel(s: string) {
  return ({ COMPLETED: '已完成', PENDING: '进行中' } as Record<string, string>)[s] ?? s
}
function reconStatusClass(s: string) {
  return s === 'COMPLETED' ? 'ok' : 'pending'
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
    // 新批次可能因当前周期筛选被隐藏，先复位到第一页并清除筛选，确保刚生成的批次可见
    cycleFilter.value = ''
    batchPage.value = 1
    await Promise.all([loadBatches(), settlementApi.overview().then(v => overview.value = v)])
    highlightBatchNo.value = b.batchNo
    flash(`已生成批次 ${b.batchNo}，已定位到列表首行`)
    await nextTick()
    document.getElementById('settlement-batches')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    window.setTimeout(() => { if (highlightBatchNo.value === b.batchNo) highlightBatchNo.value = '' }, 5000)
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
  const statDate = reconStatDate.value || localDateKey()
  const channelId = reconChannelId.value.trim() || undefined
  try {
    const r = await settlementApi.reconcile({ statDate, channelId })
    flash(`已发起对账（${statDate} · ${channelId || '全渠道'}），平台净额 ${fen2yuan(r.platformAmount)}，差异 ${r.diffCount} 笔`)
    await Promise.all([
      loadDiffs(), loadReconBatches(), settlementApi.overview().then(v => overview.value = v),
    ])
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function handleDiff(d: DiffVo) {
  const remark = window.prompt(`核销差异 ${d.orderNo || d.id}，请填写处理说明：`, '')
  if (remark === null) return
  try {
    await settlementApi.handleDiff(d.id, remark)
    flash('差异已核销，已切换到「已核销」')
    diffTab.value = 'HANDLED'
    await Promise.all([
      loadDiffs(), loadReconBatches(), settlementApi.overview().then(v => overview.value = v),
    ])
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
function openRuleEdit(it?: RuleItemVo) {
  ruleError.value = ''
  if (it) {
    Object.assign(ruleForm, {
      id: it.id, name: it.name, subjectType: it.subjectType, scopeType: it.scopeType,
      scopeId: it.scopeId ?? '', cycle: it.cycle, cutoffTime: it.cutoffTime ?? '',
      triggerMode: it.triggerMode, triggerExpr: it.triggerExpr ?? '',
      minAmount: it.minAmount, status: it.status,
    })
  } else {
    Object.assign(ruleForm, emptyRuleForm())
  }
  ruleEditOpen.value = true
}
async function saveRule() {
  if (!ruleForm.name.trim()) { flash('请填写规则名称'); return }
  if (!['T0', 'T1', 'WEEKLY', 'MONTHLY'].includes(ruleForm.cycle)) { flash('周期须为 T0/T1/WEEKLY/MONTHLY'); return }
  if (ruleForm.minAmount < 0) { flash('最低结算金额不能为负'); return }
  ruleSaving.value = true
  ruleError.value = ''
  try {
    await settlementApi.saveRule({ ...ruleForm })
    ruleEditOpen.value = false
    flash(ruleForm.id ? '结算规则已更新（对新批次生效）' : '结算规则已创建')
    await load() // 从服务端回显，真生效
  } catch (e) {
    ruleError.value = e instanceof Error ? e.message : String(e)
  }
  finally { ruleSaving.value = false }
}
async function doToggleRule(it: RuleItemVo) {
  const next = it.status === 1 ? 0 : 1
  if (!window.confirm(`确认${next === 1 ? '启用' : '停用'}规则「${it.name}」？`)) return
  try {
    await settlementApi.toggleRule(it.id, next)
    flash(`规则已${next === 1 ? '启用' : '停用'}`)
    await load()
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function doDeleteRule(it: RuleItemVo) {
  if (!window.confirm(`确认删除规则「${it.name}」？此操作不可恢复。`)) return
  try {
    await settlementApi.deleteRule(it.id)
    flash('规则已删除')
    await load()
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function doTriggerRule(it: RuleItemVo) {
  if (!window.confirm(`确认手动触发「${it.name}」生成结算批次？将写审计。`)) return
  try {
    const b = await settlementApi.triggerRule(it.id)
    flash(`已触发批次 ${b.batchNo}`)
    await loadBatches()
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function doExport(type: string) {
  exporting.value = true
  try {
    // 导出跟随当前筛选：明细按选中批次，对账单按差异 tab 状态
    const filter: { type: string; batchId?: string; status?: string } = { type }
    if (type === 'SETTLEMENT_ITEMS' && selectedBatch.value) filter.batchId = selectedBatch.value.id
    if (type === 'RECONCILIATION') filter.status = diffTab.value
    const t = await settlementApi.createExport(filter)
    const csv = await downloadExportCsv(t.taskId, type)
    const label = type === 'SETTLEMENT_ITEMS' ? '结算明细' : '对账单'
    const filename = `${label}_${localDateKey()}.csv`
    saveCsv(csv, filename)
    flash(`已导出 ${filename}（${t.taskId}）`)
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
  finally { exporting.value = false }
}

onMounted(load)
</script>

<style scoped>
.settlement-page { padding: 1.5rem; }
.paper-card { background: var(--paper-card); border: 1px solid var(--line); border-radius: 6px; padding: 1rem 1.25rem; }
.page-head { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 1.25rem; }
.head-title { display: flex; align-items: center; gap: 12px; }
.module-no { font-family: var(--font-serif); font-size: 22px; color: var(--ink-soft); }
.head-title h2 { font-size: 15px; font-weight: 500; margin: 0; color: var(--ink); }
.head-title p { font-size: 13px; color: var(--ink-soft); margin: 2px 0 0; }
.head-actions { display: flex; gap: 8px; flex-wrap: wrap; }
.btn { font: inherit; font-size: 13px; padding: 6px 12px; border-radius: 5px; border: 1px solid var(--line-strong); background: var(--paper-card); color: var(--ink); cursor: pointer; }
.btn:hover { border-color: var(--cinnabar); }
.btn.primary { background: var(--cinnabar); color: #fff; border-color: var(--cinnabar); }
.btn.sm { padding: 4px 10px; font-size: 12px; }
.btn.xs { padding: 3px 10px; font-size: 11px; }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.state-card { text-align: center; padding: 3rem; color: var(--ink-soft); }
.state-card.error strong { color: var(--danger); display: block; margin-bottom: 8px; }
.notice { margin-bottom: 1rem; font-size: 13px; }
.spinner { display: inline-block; width: 12px; height: 12px; border: 2px solid var(--line); border-top-color: var(--cinnabar); border-radius: 50%; animation: spin 0.8s linear infinite; margin-right: 6px; }
@keyframes spin { to { transform: rotate(360deg); } }
.kpi-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 1.25rem; }
.kpi { display: flex; flex-direction: column; gap: 4px; }
.kpi-label { font-size: 13px; color: var(--ink-soft); }
.kpi-value { font-size: 24px; font-weight: 500; color: var(--ink); }
.kpi-sub { font-size: 12px; color: var(--ink-faint); }
.tone-danger { color: var(--danger); }
.columns { display: grid; grid-template-columns: minmax(0, 2fr) minmax(0, 1fr); gap: 12px; }
.side { display: flex; flex-direction: column; gap: 12px; }
.section-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 12px; }
.section-head strong { font-size: 13px; font-weight: 500; color: var(--ink); }
.filters { display: flex; gap: 8px; }
.filters select { font-size: 12px; padding: 4px 8px; border-radius: 5px; border: 1px solid var(--line-strong); background: var(--paper); color: var(--ink); }
.table-wrap { overflow-x: auto; }
table { width: 100%; border-collapse: collapse; font-size: 12px; table-layout: fixed; }
.table-wrap table { min-width: 760px; }
.batch-no-col { width: 190px; }
.row-highlight td { background: rgba(178, 58, 46, 0.10); }
.row-highlight td:first-child { box-shadow: inset 3px 0 0 var(--cinnabar); font-weight: 600; }
th, td { text-align: left; padding: 8px 6px; border-bottom: 1px solid var(--line); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--ink); }
th { color: var(--ink-soft); font-weight: 500; }
tbody tr { cursor: pointer; }
tbody tr:hover { background: var(--paper-deep); }
.mono { font-family: var(--mono); }
.empty { color: var(--ink-faint); text-align: center; padding: 16px; cursor: default; }
.badge { display: inline-block; font-size: 11px; padding: 2px 9px; border-radius: 10px; background: var(--paper-deep); color: var(--ink-soft); border: 1px solid var(--line); }
.badge.ok { background: rgba(74, 124, 89, 0.12); color: var(--success); border-color: var(--success); }
.badge.confirm { background: rgba(192, 138, 46, 0.12); color: var(--warning); border-color: var(--warning); }
.badge.pending { background: var(--paper-deep); color: var(--ink-soft); }
.pager { display: flex; align-items: center; gap: 8px; margin-top: 10px; font-size: 12px; color: var(--ink-soft); }
.detail { margin-top: 16px; border-top: 1px solid var(--line); padding-top: 12px; }
.diff-card { border: 1px solid var(--line); border-radius: 5px; padding: 8px 10px; margin-bottom: 8px; display: flex; flex-direction: column; gap: 6px; background: var(--paper); }
.diff-top { display: flex; justify-content: space-between; font-size: 12px; color: var(--ink-soft); }
.diff-amount { font-family: var(--mono); font-size: 15px; color: var(--danger); }
.diff-count { font-size: 11px; color: var(--ink-faint); }
.diff-tabs { display: flex; gap: 4px; }
.diff-tab { font: inherit; font-size: 11px; padding: 3px 9px; border-radius: 4px; border: 1px solid var(--line); background: var(--paper); color: var(--ink-soft); cursor: pointer; }
.diff-tab.active { background: var(--cinnabar); color: #fff; border-color: var(--cinnabar); }
.diff-meta { font-size: 11px; color: var(--ink-faint); line-height: 1.5; }
.modal-mask { position: fixed; inset: 0; background: rgba(43, 38, 32, 0.4); display: flex; align-items: center; justify-content: center; z-index: 100; }
.modal { width: min(420px, 92vw); box-shadow: 0 8px 32px rgba(43, 38, 32, 0.18); }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; margin: 16px 0; }
.form-grid label { display: flex; flex-direction: column; gap: 6px; font-size: 12px; color: var(--ink-soft); }
.form-grid input, .form-grid select { font: inherit; font-size: 13px; padding: 6px 8px; border: 1px solid var(--line-strong); border-radius: 4px; background: var(--paper); color: var(--ink); }
.rule-sub { font-size: 10px; color: var(--ink-faint); margin-top: 2px; }
.rule-ops { white-space: nowrap; }
.rule-ops .btn { padding: 2px 5px; font-size: 10px; margin-right: 2px; }
.rule-note { font-size: 10px; color: var(--ink-faint); margin: 8px 0 0; line-height: 1.5; }
.modal-hint { font-size: 11px; color: var(--ink-faint); line-height: 1.6; margin: 0 0 12px; }
.modal-error { font-size: 12px; color: var(--danger); background: rgba(178, 58, 46, 0.08); border: 1px solid var(--danger); border-radius: 4px; padding: 8px 10px; margin: 0 0 12px; }
.modal-actions { display: flex; justify-content: flex-end; gap: 8px; margin-top: 8px; }
.recon-panel { margin-bottom: 14px; }
.recon-filters { display: flex; flex-wrap: wrap; gap: 6px; align-items: flex-end; margin: 8px 0; }
.recon-filters label { display: flex; flex-direction: column; gap: 3px; font-size: 10px; color: var(--ink-soft); }
.recon-filters input { font: inherit; font-size: 12px; padding: 4px 6px; border: 1px solid var(--line-strong); border-radius: 4px; background: var(--paper); color: var(--ink); width: 130px; }
.recon-note { font-size: 10px; line-height: 1.5; color: var(--ink-faint); margin: 0 0 8px; }
@media (max-width: 1100px) {
  .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .columns { grid-template-columns: 1fr; }
}
@media (max-width: 640px) {
  .page-head { flex-direction: column; align-items: flex-start; }
  .kpi-grid { grid-template-columns: 1fr; }
}
</style>
