<template>
  <div class="transfer-page">
    <div class="page-head">
      <div class="head-title">
        <span class="module-no">06</span>
        <div>
          <h2>Transfers &amp; Payouts · 转账付款</h2>
          <p>大额转账申请、多级审批与出账回执</p>
        </div>
      </div>
      <div class="head-actions">
        <button v-if="canView" type="button" class="btn ghost" :disabled="exporting" @click="doExport">导出/回执</button>
        <button v-if="canInitiate" type="button" class="btn primary" @click="openCreate">发起转账</button>
      </div>
    </div>

    <div v-if="loading" class="state-card paper-card"><span class="spinner" />正在加载转账数据…</div>
    <div v-else-if="error" class="state-card paper-card error">
      <strong>加载失败</strong><p>{{ error }}</p>
      <button type="button" class="btn ghost" @click="load">重试</button>
    </div>

    <template v-else>
      <div v-if="notice" class="notice paper-card">{{ notice }}</div>

      <section class="kpi-grid">
        <div class="kpi paper-card">
          <span class="kpi-label">今日转账金额</span>
          <strong class="kpi-value">{{ fen2yuan(overview?.todayTransferAmount) }}</strong>
          <span class="kpi-sub">PAID · 今日</span>
        </div>
        <div class="kpi paper-card">
          <span class="kpi-label">待我审批</span>
          <strong class="kpi-value tone-danger">{{ overview?.pendingMyApproval ?? 0 }}</strong>
          <span class="kpi-sub">当前登录人可审</span>
        </div>
        <div class="kpi paper-card">
          <span class="kpi-label">在途付款</span>
          <strong class="kpi-value">{{ fen2yuan(overview?.inTransitAmount) }}</strong>
          <span class="kpi-sub">APPROVED · 待出账</span>
        </div>
        <div class="kpi paper-card">
          <span class="kpi-label">本月成功率</span>
          <strong class="kpi-value">{{ rate(overview?.monthSuccessRate) }}</strong>
          <span class="kpi-sub">PAID / (PAID+失败)</span>
        </div>
      </section>

      <section class="paper-card pending-card">
        <div class="section-head"><strong>大额转账 · 待审批</strong><span class="hint">{{ pending.length }} 笔待我处理</span></div>
        <div v-if="!pending.length" class="empty">暂无待审批转账</div>
        <div v-for="p in pending" :key="p.id" class="pending-item">
          <div class="pend-left">
            <div class="pend-line">
              <span class="mono">{{ p.requestNo }}</span>
              <strong>{{ p.payeeName }}</strong>
              <span class="tag">{{ p.bizType }}</span>
            </div>
            <div class="pend-meta">付款方 {{ p.fromAccountName || '—' }} · 发起人 {{ p.creatorName || p.creatorId }}</div>
            <div class="steps">
              <span v-for="n in p.maxLevel" :key="n" class="step"
                :class="stepClass(p, n)">{{ levelName(n) }}
                <em v-if="stepApprover(p, n)">{{ stepApprover(p, n) }}</em>
                <small v-if="stepApproval(p, n)?.createdAt">{{ stepApproval(p, n)?.createdAt }}</small>
                <small v-if="stepApproval(p, n)?.opinion" class="step-opinion">{{ stepApproval(p, n)?.opinion }}</small>
              </span>
            </div>
          </div>
          <div class="pend-right">
            <strong class="money">{{ fen2yuan(p.amount) }}</strong>
            <div v-if="canApprove" class="pend-actions">
              <button type="button" class="btn ghost xs" @click="doReject(p)">拒绝</button>
              <button type="button" class="btn primary xs" @click="doApprove(p)">通过</button>
            </div>
          </div>
        </div>
      </section>

      <section class="paper-card list-card">
        <div class="section-head">
          <strong>全部转账单据</strong>
          <div class="tabs">
            <button v-for="s in statuses" :key="s.key" type="button" class="tab"
              :class="{ active: statusFilter === s.key }" @click="statusFilter = s.key; listPage = 1; loadList()">{{ s.label }}</button>
          </div>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>单号</th><th>收款账户</th><th>业务类型</th><th>发起人</th><th>金额</th><th>审批</th><th>执行</th><th>完成时间</th><th /></tr></thead>
            <tbody>
              <tr v-for="t in list.list" :key="t.id">
                <td class="mono">{{ t.requestNo }}</td>
                <td>{{ t.payeeName }}<div class="sub">{{ t.payeeAccount }}</div></td>
                <td>{{ t.bizType }}</td>
                <td>{{ t.creatorName || t.creatorId }}</td>
                <td class="mono">{{ fen2yuan(t.amount) }}</td>
                <td><span class="badge" :class="badgeClass(t.status)">{{ t.statusLabel }}</span></td>
                <td><span class="badge" :class="execClass(t.execStatus)">{{ t.execStatusLabel }}</span></td>
                <td>{{ t.paidAt || '—' }}</td>
                <td class="ops">
                  <button v-if="canApprove && t.execStatus === 'EXECUTING'" type="button" class="btn ghost xs" @click="doPay(t)">出账</button>
                  <button v-if="canApprove && t.execStatus === 'FAILED'" type="button" class="btn ghost xs" @click="doRetry(t)">重试</button>
                  <button v-if="canView && t.execStatus === 'PAID'" type="button" class="btn ghost xs" @click="doReceipt(t)">回执</button>
                </td>
              </tr>
              <tr v-if="!list.list.length"><td colspan="9" class="empty">暂无转账单据</td></tr>
            </tbody>
          </table>
        </div>
        <div class="pager">
          <span>共 {{ list.total }} 条</span>
          <button type="button" class="btn ghost xs" :disabled="listPage <= 1" @click="listPage--; loadList()">上一页</button>
          <span>{{ listPage }}</span>
          <button type="button" class="btn ghost xs" :disabled="listPage * 20 >= list.total" @click="listPage++; loadList()">下一页</button>
        </div>
      </section>

      <!-- 发起转账弹窗 -->
      <div v-if="createOpen" class="modal-mask" @click.self="createOpen = false">
        <div class="modal paper-card create-modal">
          <div class="section-head"><strong>发起转账</strong><button type="button" class="btn ghost xs" @click="createOpen = false">关闭</button></div>
          <p class="modal-hint">转账为资金动作，将进入多级审批；提交前请确认收款信息。金额单位：元。</p>
          <p v-if="formError" class="modal-error">{{ formError }}</p>
          <div class="mode-tabs">
            <button type="button" class="tab" :class="{ active: createMode === 'single' }" @click="createMode = 'single'">单笔转账</button>
            <button type="button" class="tab" :class="{ active: createMode === 'batch' }" @click="createMode = 'batch'">批量代发</button>
          </div>
          <label class="full-label">付款账户
            <select v-model="form.fromAccountId"><option v-for="a in dicts.accounts" :key="a.id" :value="a.id">{{ a.name }}（¥{{ (a.balance / 100).toFixed(2) }}）</option></select>
          </label>
          <div v-if="createMode === 'single'" class="form-grid">
            <label>收款方名称<input v-model="form.payeeName" placeholder="如：XX 供应商" /></label>
            <label>收款账户<input v-model="form.payeeAccount" placeholder="银行卡号/账户" /></label>
            <label>业务类型
              <select v-model="form.bizType"><option v-for="b in dicts.bizTypes" :key="b.code" :value="b.code">{{ b.name }}</option></select>
            </label>
            <label>金额（元）<input v-model.number="form.amountYuan" type="number" min="0.01" step="0.01" /></label>
            <label class="span-2">用途<input v-model="form.purpose" placeholder="如：12月原料采购款" /></label>
          </div>
          <div v-else class="batch-rows">
            <div v-for="(row, i) in batchRows" :key="i" class="batch-row">
              <span class="batch-idx">{{ i + 1 }}</span>
              <input v-model="row.payeeName" placeholder="收款方" />
              <input v-model="row.payeeAccount" placeholder="收款账户" />
              <input v-model.number="row.amountYuan" type="number" min="0.01" step="0.01" placeholder="金额(元)" />
              <select v-model="row.bizType"><option v-for="b in dicts.bizTypes" :key="b.code" :value="b.code">{{ b.name }}</option></select>
              <button type="button" class="btn ghost xs" :disabled="batchRows.length <= 1" @click="removeBatchRow(i)">删</button>
            </div>
            <button type="button" class="btn ghost xs" @click="addBatchRow">+ 添加一条</button>
          </div>
          <div v-if="batchResult" class="batch-result">
            批次 {{ batchResult.batchNo }} · 成功 {{ batchResult.successCount }} · 失败 {{ batchResult.failedCount }}
            <div v-for="(f, i) in batchResult.failures" :key="i" class="batch-fail">✗ {{ f.payeeName }}：{{ f.reason }}</div>
          </div>
          <div class="modal-actions">
            <button type="button" class="btn ghost" @click="createOpen = false">取消</button>
            <button type="button" class="btn primary" :disabled="saving" @click="doCreate">{{ saving ? '提交中…' : (createMode === 'batch' ? '批量提交' : '提交') }}</button>
          </div>
        </div>
      </div>

      <!-- 驳回弹窗：必选原因 + 选填说明 -->
      <div v-if="rejectOpen" class="modal-mask" @click.self="rejectOpen = false">
        <div class="modal paper-card">
          <div class="section-head"><strong>驳回转账</strong><button type="button" class="btn ghost xs" @click="rejectOpen = false">关闭</button></div>
          <p class="modal-hint">{{ rejectTarget?.payeeName }} · ¥{{ rejectTarget ? (rejectTarget.amount / 100).toFixed(2) : '0.00' }}</p>
          <p v-if="rejectError" class="modal-error">{{ rejectError }}</p>
          <div class="form-grid">
            <label class="span-2">驳回原因（必选）
              <select v-model="rejectReason"><option value="" disabled>请选择原因</option><option v-for="r in REJECT_REASONS" :key="r" :value="r">{{ r }}</option></select>
            </label>
            <label class="span-2">补充说明（选填）<input v-model="rejectRemark" placeholder="可补充具体情况" /></label>
          </div>
          <div class="modal-actions">
            <button type="button" class="btn ghost" @click="rejectOpen = false">取消</button>
            <button type="button" class="btn primary" @click="submitReject">确认驳回</button>
          </div>
        </div>
      </div>

      <!-- 审批通过朱砂印章 -->
      <div v-if="approvedSeal" class="approval-seal">{{ approvedSeal }}</div>

      <!-- 回执弹窗 -->
      <div v-if="receipt" class="modal-mask" @click.self="receipt = null">
        <div class="modal paper-card receipt-modal">
          <div class="section-head"><strong>出账回执</strong><button type="button" class="btn ghost xs" @click="receipt = null">关闭</button></div>
          <div class="receipt-seal">已到账</div>
          <dl class="receipt-list">
            <div><dt>回执号</dt><dd class="mono">{{ receipt.receiptNo }}</dd></div>
            <div><dt>转账单号</dt><dd class="mono">{{ receipt.requestNo }}</dd></div>
            <div><dt>收款方</dt><dd>{{ receipt.payeeName }} / {{ receipt.payeeAccount }}</dd></div>
            <div><dt>业务类型</dt><dd>{{ receipt.bizType }}</dd></div>
            <div><dt>金额</dt><dd class="mono">{{ fen2yuan(receipt.amount) }}</dd></div>
            <div><dt>付款账户</dt><dd>{{ receipt.fromAccountName || '—' }}</dd></div>
            <div><dt>出账时间</dt><dd>{{ receipt.paidAt }}</dd></div>
            <div><dt>操作人</dt><dd>{{ receipt.operatorName || '—' }}</dd></div>
          </dl>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { can } from '@/api/auth'
import { fen2yuan } from '@/api/adminSettlement'
import {
  transferApi, newIdemKey,
  type TransferOverviewVo, type TransferDetailVo, type TransferReceiptVo,
  type TransferDictsVo, type TransferBatchResultVo, type ExportTaskVo, type PageResult,
} from '@/api/adminTransfer'

const loading = ref(true)
const error = ref('')
const notice = ref('')
const overview = ref<TransferOverviewVo | null>(null)
const pending = ref<TransferDetailVo[]>([])
const list = ref<PageResult<TransferDetailVo>>({ list: [], total: 0 })
const dicts = ref<TransferDictsVo>({ bizTypes: [], accounts: [] })
const statusFilter = ref('')
const listPage = ref(1)
const statuses = [
  { key: '', label: '全部' }, { key: '待审批', label: '待审批' }, { key: '审批中', label: '审批中' },
  { key: '执行中', label: '执行中' }, { key: '已完成', label: '已完成' }, { key: '失败', label: '失败' },
]

const canInitiate = computed(() => can('transfer:initiate'))
const canApprove = computed(() => can('transfer:approve'))
const canView = computed(() => can('transfer:view'))

const REJECT_REASONS = ['收款方资料待补充', '业务类型与合同不符', '金额超预算', '其他']

const createOpen = ref(false)
const saving = ref(false)
const formError = ref('')
const form = reactive({ payeeName: '', payeeAccount: '', bizType: '', fromAccountId: '', amountYuan: 0, purpose: '' })
const createMode = ref<'single' | 'batch'>('single')
const batchRows = reactive<Array<{ payeeName: string; payeeAccount: string; amountYuan: number; bizType: string; purpose: string }>>([])
const batchResult = ref<TransferBatchResultVo | null>(null)
const receipt = ref<TransferReceiptVo | null>(null)
const exporting = ref(false)
const exportTask = ref<ExportTaskVo | null>(null)

// 驳回弹窗：必选原因 + 选填说明
const rejectOpen = ref(false)
const rejectTarget = ref<TransferDetailVo | null>(null)
const rejectReason = ref('')
const rejectRemark = ref('')
const rejectError = ref('')

// 审批通过朱砂印章
const approvedSeal = ref('')

function rate(v: number | undefined) { return `${Math.round((v ?? 0) * 100)}%` }
function levelName(n: number) { return ({ 1: '主管复核', 2: '财务总监', 3: 'CFO 终审' } as Record<number, string>)[n] ?? `L${n}` }
function stepApprover(p: TransferDetailVo, n: number) {
  const a = p.approvals?.find(x => x.level === n)
  return a?.approverName || a?.approverId || ''
}
function stepApproval(p: TransferDetailVo, n: number) { return p.approvals?.find(x => x.level === n) }
function stepClass(p: TransferDetailVo, n: number) {
  const a = p.approvals?.find(x => x.level === n)
  if (a?.result === 'APPROVED') return 'done'
  if (a?.result === 'REJECTED') return 'rejected'
  if (n === p.currentLevel) return 'current'
  return ''
}
function badgeClass(s: string) { return s === 'PAID' ? 'ok' : s === 'REJECTED' ? 'danger' : s === 'APPROVED' ? 'confirm' : 'pending' }
function execClass(s: string) { return s === 'PAID' ? 'ok' : s === 'FAILED' ? 'danger' : s === 'EXECUTING' ? 'info' : 'pending' }
function flash(msg: string) { notice.value = msg; window.setTimeout(() => { notice.value = '' }, 3600) }
function showSeal(text: string) { approvedSeal.value = text; window.setTimeout(() => { approvedSeal.value = '' }, 2600) }

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [ov, pc, ds] = await Promise.all([
      transferApi.overview(),
      canApprove.value ? transferApi.pending() : Promise.resolve([]),
      canInitiate.value ? transferApi.dicts() : Promise.resolve({ bizTypes: [], accounts: [] }),
    ])
    overview.value = ov
    pending.value = pc
    dicts.value = ds
    if (dicts.value.bizTypes.length && !form.bizType) form.bizType = dicts.value.bizTypes[0].code
    if (dicts.value.accounts.length && !form.fromAccountId) form.fromAccountId = dicts.value.accounts[0].id
    await loadList()
  } catch (e) { error.value = e instanceof Error ? e.message : String(e) }
  finally { loading.value = false }
}
async function loadList() {
  list.value = await transferApi.list({ status: statusFilter.value || undefined, page: listPage.value })
}
function openCreate() {
  formError.value = ''
  batchResult.value = null
  createMode.value = 'single'
  Object.assign(form, { payeeName: '', payeeAccount: '', bizType: dicts.value.bizTypes[0]?.code ?? '', fromAccountId: dicts.value.accounts[0]?.id ?? '', amountYuan: 0, purpose: '' })
  batchRows.splice(0, batchRows.length, { payeeName: '', payeeAccount: '', amountYuan: 0, bizType: form.bizType, purpose: '' })
  createOpen.value = true
}
function addBatchRow() {
  batchRows.push({ payeeName: '', payeeAccount: '', amountYuan: 0, bizType: form.bizType || (dicts.value.bizTypes[0]?.code ?? ''), purpose: '' })
}
function removeBatchRow(i: number) { if (batchRows.length > 1) batchRows.splice(i, 1) }
async function doCreate() {
  formError.value = ''
  if (createMode.value === 'batch') { return doBatchCreate() }
  if (!form.payeeName.trim() || !form.payeeAccount.trim()) { formError.value = '请填写收款方名称与账户'; return }
  if (!(form.amountYuan > 0)) { formError.value = '金额须大于 0'; return }
  saving.value = true
  try {
    const r = await transferApi.create({
      payeeName: form.payeeName.trim(), payeeAccount: form.payeeAccount.trim(),
      amount: Math.round(form.amountYuan * 100), bizType: form.bizType,
      fromAccountId: form.fromAccountId, purpose: form.purpose.trim(),
    })
    createOpen.value = false
    flash(`已发起 ${r.requestNo}，进入多级审批`)
    await load()
  } catch (e) { formError.value = e instanceof Error ? e.message : String(e) }
  finally { saving.value = false }
}
async function doBatchCreate() {
  const items = batchRows
    .filter(r => r.payeeName.trim() || r.payeeAccount.trim() || r.amountYuan > 0)
    .map(r => ({ payeeName: r.payeeName.trim(), payeeAccount: r.payeeAccount.trim(),
      amount: Math.round(r.amountYuan * 100), bizType: r.bizType, purpose: r.purpose.trim() }))
  if (!items.length) { formError.value = '请至少填写一条代发明细'; return }
  saving.value = true
  try {
    batchResult.value = await transferApi.batch({ items, fromAccountId: form.fromAccountId, scene: 'batch' })
    flash(`批量代发完成：成功 ${batchResult.value.successCount} 条，失败 ${batchResult.value.failedCount} 条`)
    await load()
  } catch (e) { formError.value = e instanceof Error ? e.message : String(e) }
  finally { saving.value = false }
}
async function doApprove(p: TransferDetailVo) {
  if (!window.confirm(`确认通过「${p.payeeName}」¥${(p.amount / 100).toFixed(2)} 的第 ${p.currentLevel} 级审批？`)) return
  const comment = window.prompt('请填写审批意见（选填，留空默认「同意」）：', '同意')
  if (comment === null) return
  try {
    await transferApi.approve(p.id, comment.trim(), newIdemKey())
    const last = p.currentLevel >= p.maxLevel
    showSeal('审批通过')
    flash(last ? '已通过末级审批，已进入执行队列' : `已通过第 ${p.currentLevel} 级审批，流转下一级`)
    await load()
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
function doReject(p: TransferDetailVo) {
  rejectTarget.value = p
  rejectReason.value = ''
  rejectRemark.value = ''
  rejectError.value = ''
  rejectOpen.value = true
}
async function submitReject() {
  const p = rejectTarget.value
  if (!p) return
  if (!REJECT_REASONS.includes(rejectReason.value)) { rejectError.value = '请选择驳回原因'; return }
  try {
    await transferApi.reject(p.id, rejectReason.value, rejectRemark.value.trim(), newIdemKey())
    rejectOpen.value = false
    flash('已驳回该转账申请')
    await load()
  } catch (e) { rejectError.value = e instanceof Error ? e.message : String(e) }
}
async function doPay(t: TransferDetailVo) {
  if (!window.confirm(`确认对「${t.payeeName}」¥${(t.amount / 100).toFixed(2)} 执行出账？将写账户流水并扣减余额。`)) return
  try {
    await transferApi.pay(t.id, newIdemKey())
    flash('出账成功，已生成回执')
    await load()
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function doRetry(t: TransferDetailVo) {
  if (!window.confirm(`确认重试「${t.payeeName}」的出账？`)) return
  try { await transferApi.retry(t.id, newIdemKey()); flash('重试成功'); await load() }
  catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function doReceipt(t: TransferDetailVo) {
  try { receipt.value = await transferApi.receipt(t.id) }
  catch (e) { flash(e instanceof Error ? e.message : String(e)) }
}
async function doExport() {
  exporting.value = true
  exportTask.value = null
  try {
    const task = await transferApi.export(statusFilter.value || undefined)
    // 轮询任务状态（落 export_tasks 表），成功后自动下载
    for (let i = 0; i < 20; i++) {
      const cur = await transferApi.exportStatus(task.taskId)
      exportTask.value = cur
      if (cur.status === 'SUCCESS') {
        const link = document.createElement('a')
        link.href = transferApi.exportDownloadUrl(task.taskId)
        link.download = cur.fileName || '转账单据.csv'
        document.body.appendChild(link); link.click(); link.remove()
        flash(`已导出 ${cur.rowCount} 条：${cur.fileName}`)
        return
      }
      if (cur.status === 'FAILED') { flash('导出失败'); return }
      await new Promise(r => window.setTimeout(r, 200))
    }
    flash('导出超时，请稍后在导出任务中查看')
  } catch (e) { flash(e instanceof Error ? e.message : String(e)) }
  finally { exporting.value = false }
}

onMounted(load)
</script>

<style scoped>
.transfer-page { padding: 1.5rem; }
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
.kpi-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 1rem; }
.kpi { display: flex; flex-direction: column; gap: 6px; min-width: 0; }
.kpi-label { font-size: 12px; color: var(--ink-soft); }
.kpi-value { font-family: var(--mono); font-size: 22px; color: var(--ink); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.kpi-value.tone-danger { color: var(--cinnabar); }
.kpi-sub { font-size: 10px; color: var(--ink-faint); }
.section-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 10px; }
.section-head strong { font-size: 13px; font-weight: 500; color: var(--ink); }
.hint { font-size: 11px; color: var(--ink-faint); }
.pending-card, .list-card { margin-bottom: 1rem; }
.pending-item { display: flex; justify-content: space-between; gap: 16px; padding: 10px 0; border-top: 1px solid var(--line); }
.pend-left { flex: 1; min-width: 0; }
.pend-line { display: flex; align-items: center; gap: 10px; font-size: 13px; flex-wrap: wrap; }
.tag { font-size: 10px; padding: 1px 6px; border: 1px solid var(--line-strong); border-radius: 4px; color: var(--ink-soft); }
.pend-meta { font-size: 11px; color: var(--ink-faint); margin-top: 4px; }
.steps { display: flex; gap: 6px; margin-top: 8px; flex-wrap: wrap; }
.step { font-size: 11px; padding: 3px 8px; border: 1px solid var(--line); border-radius: 10px; color: var(--ink-faint); }
.step em { font-style: normal; margin-left: 4px; opacity: 0.7; }
.step small { display: block; font-size: 9px; opacity: 0.75; margin-top: 2px; }
.step .step-opinion { color: var(--cinnabar); }
.step.done { background: var(--paper-deep); color: var(--success); border-color: var(--success); }
.step.current { color: var(--cinnabar); border-color: var(--cinnabar); }
.step.rejected { color: var(--danger); border-color: var(--danger); }
.pend-right { display: flex; flex-direction: column; align-items: flex-end; gap: 8px; }
.money { font-family: var(--mono); font-size: 18px; color: var(--cinnabar); }
.pend-actions { display: flex; gap: 6px; }
.tabs { display: flex; gap: 4px; flex-wrap: wrap; }
.tab { font-size: 11px; padding: 3px 9px; border: 1px solid var(--line); background: transparent; color: var(--ink-soft); border-radius: 10px; cursor: pointer; }
.tab.active { background: var(--cinnabar); color: #fff; border-color: var(--cinnabar); }
.table-wrap { overflow-x: auto; }
table { width: 100%; border-collapse: collapse; font-size: 12px; table-layout: fixed; }
.table-wrap table { min-width: 900px; }
th, td { text-align: left; padding: 8px 6px; border-bottom: 1px solid var(--line); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--ink); }
th { color: var(--ink-soft); font-weight: 500; }
.sub { font-size: 10px; color: var(--ink-faint); }
.mono { font-family: var(--mono); }
.empty { color: var(--ink-faint); text-align: center; padding: 16px; }
.badge { display: inline-block; font-size: 11px; padding: 2px 9px; border-radius: 10px; background: var(--paper-deep); color: var(--ink-soft); border: 1px solid var(--line); }
.badge.ok { background: rgba(74, 124, 89, 0.12); color: var(--success); border-color: var(--success); }
.badge.confirm { background: rgba(192, 138, 46, 0.12); color: var(--warning); border-color: var(--warning); }
.badge.info { background: rgba(74, 124, 155, 0.12); color: #4a7c9b; border-color: #4a7c9b; }
.badge.danger { background: rgba(178, 58, 46, 0.12); color: var(--danger); border-color: var(--danger); }
.ops { white-space: nowrap; }
.pager { display: flex; align-items: center; gap: 8px; margin-top: 10px; font-size: 12px; color: var(--ink-soft); }
.modal-mask { position: fixed; inset: 0; background: rgba(43, 38, 32, 0.4); display: flex; align-items: center; justify-content: center; z-index: 100; }
.modal { width: min(520px, 92vw); box-shadow: 0 8px 32px rgba(43, 38, 32, 0.18); max-height: 90vh; overflow: auto; }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; margin: 16px 0; }
.form-grid label { display: flex; flex-direction: column; gap: 6px; font-size: 12px; color: var(--ink-soft); }
.form-grid input, .form-grid select { font: inherit; font-size: 13px; padding: 6px 8px; border: 1px solid var(--line-strong); border-radius: 4px; background: var(--paper); color: var(--ink); }
.modal-hint { font-size: 11px; color: var(--ink-faint); line-height: 1.6; margin: 0 0 12px; }
.modal-error { font-size: 12px; color: var(--danger); background: rgba(178, 58, 46, 0.08); border: 1px solid var(--danger); border-radius: 4px; padding: 8px 10px; margin: 0 0 12px; }
.modal-actions { display: flex; justify-content: flex-end; gap: 8px; margin-top: 8px; }
.create-modal { width: min(640px, 92vw); }
.mode-tabs { display: flex; gap: 6px; margin-bottom: 12px; }
.full-label { display: flex; flex-direction: column; gap: 6px; font-size: 12px; color: var(--ink-soft); margin-bottom: 12px; }
.full-label select { font: inherit; font-size: 13px; padding: 6px 8px; border: 1px solid var(--line-strong); border-radius: 4px; background: var(--paper); color: var(--ink); }
.form-grid label.span-2 { grid-column: 1 / -1; }
.batch-rows { display: flex; flex-direction: column; gap: 8px; margin: 12px 0; }
.batch-row { display: grid; grid-template-columns: 20px 1fr 1fr 100px 110px 32px; gap: 6px; align-items: center; }
.batch-idx { font-size: 11px; color: var(--ink-faint); text-align: center; }
.batch-row input, .batch-row select { font: inherit; font-size: 12px; padding: 5px 6px; border: 1px solid var(--line-strong); border-radius: 4px; background: var(--paper); color: var(--ink); min-width: 0; }
.batch-result { font-size: 12px; color: var(--ink-soft); background: var(--paper-deep); border-radius: 4px; padding: 8px 10px; margin: 10px 0; }
.batch-fail { color: var(--danger); font-size: 11px; margin-top: 4px; }
.approval-seal { position: fixed; top: 42%; left: 50%; transform: translate(-50%, -50%) rotate(-14deg) scale(1); z-index: 200; width: 160px; height: 160px; border: 5px double var(--cinnabar); border-radius: 50%; color: var(--cinnabar); font-family: var(--font-serif); font-size: 32px; font-weight: 700; letter-spacing: 4px; display: flex; align-items: center; justify-content: center; background: rgba(250, 247, 240, 0.92); box-shadow: 0 8px 40px rgba(178, 58, 46, 0.25); pointer-events: none; animation: seal-in 0.35s cubic-bezier(0.2, 1.4, 0.4, 1); }
@keyframes seal-in { from { transform: translate(-50%, -50%) rotate(-28deg) scale(2.2); opacity: 0; } to { transform: translate(-50%, -50%) rotate(-14deg) scale(1); opacity: 1; } }
.receipt-modal { width: min(440px, 92vw); }
.receipt-seal { width: 72px; height: 72px; border: 3px double var(--cinnabar); color: var(--cinnabar); border-radius: 50%; display: flex; align-items: center; justify-content: center; font-family: var(--font-serif); font-size: 16px; margin: 8px auto 16px; transform: rotate(-12deg); }
.receipt-list { margin: 0; font-size: 12px; }
.receipt-list div { display: flex; justify-content: space-between; padding: 6px 0; border-bottom: 1px dashed var(--line); }
.receipt-list dt { color: var(--ink-soft); }
.receipt-list dd { margin: 0; }
@media (max-width: 1100px) { .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
