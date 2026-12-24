<template>
  <div class="account-page">
    <!-- 页头 -->
    <div class="page-head">
      <div class="head-title">
        <span class="module-no">04</span>
        <div>
          <h2>Account &amp; Split · 账户与分账</h2>
          <p>账户层级、分账规则可视化编排与异常补偿</p>
        </div>
      </div>
      <div class="head-actions">
        <button v-if="canCompensate" type="button" class="btn ghost" @click="openExecuteDialog">按订单执行分账</button>
        <button v-if="canAccountEdit" type="button" class="btn ghost" @click="openAccountDialog">新增账户</button>
        <button v-if="canRuleEdit" type="button" class="btn primary" @click="newRule">新建分账规则</button>
      </div>
    </div>

    <div v-if="loading" class="state-card paper-card"><span class="spinner" />正在加载账户与分账数据…</div>
    <div v-else-if="error" class="state-card paper-card error">
      <strong>加载失败</strong><p>{{ error }}</p>
      <button type="button" class="btn ghost" @click="load">重试</button>
    </div>

    <template v-else>
      <!-- 四格指标 -->
      <section class="kpi-grid">
        <div class="kpi paper-card">
          <span class="kpi-label">主账户余额</span>
          <strong class="kpi-value">{{ yuan(overview?.mainBalance) }}</strong>
          <span class="kpi-sub">MAIN 账户合计</span>
        </div>
        <div class="kpi paper-card">
          <span class="kpi-label">子账户数量</span>
          <strong class="kpi-value">{{ overview?.subAccountCount ?? 0 }}</strong>
          <span class="kpi-sub">非 MAIN 账户</span>
        </div>
        <div class="kpi paper-card">
          <span class="kpi-label">今日已分账</span>
          <strong class="kpi-value">{{ yuan(overview?.todaySplitAmount) }}</strong>
          <span class="kpi-sub">SUCCESS · 今日</span>
        </div>
        <div class="kpi paper-card">
          <span class="kpi-label">异常待处理</span>
          <strong class="kpi-value" :class="{ 'tone-danger': (overview?.pendingCount ?? 0) > 0 }">
            {{ overview?.pendingCount ?? 0 }}
          </strong>
          <span class="kpi-sub">重试中 {{ overview?.retryingCount ?? 0 }} · 待人工 {{ overview?.manualReviewCount ?? 0 }}</span>
        </div>
      </section>

      <!-- 规则可视化画布 -->
      <section class="canvas paper-card">
        <div class="section-head">
          <div>
            <strong>规则可视化 · 实时编排</strong>
            <p>拖动滑块设定比例，门店自动补齐；保存前服务端校验合计 = 100%</p>
          </div>
          <select v-model="selectedRuleId" class="rule-select" @change="onSelectRule">
            <option value="">新建草稿规则</option>
            <option v-for="r in rules" :key="r.id" :value="r.id">{{ r.name }}（{{ r.status }}）</option>
          </select>
        </div>

        <div class="canvas-body">
          <!-- 订单实收 -->
          <div class="amount-col">
            <span class="col-label">订单实收</span>
            <div class="amount-presets">
              <button v-for="v in amountPresets" :key="v" type="button" class="preset"
                :class="{ active: draftAmount === v }" @click="setAmount(v)">{{ '¥' + v }}</button>
            </div>
            <label class="custom-amount">
              自定义（元）<input v-model.number="customYuan" type="number" min="0" step="0.01" @input="onCustomAmount" />
            </label>
            <div class="amount-display">{{ yuan(draftAmount) }}</div>
            <small class="hint">{{ draftAmount }} 分</small>
          </div>

          <div class="arrow-column"><span class="dash-arrow">→</span></div>

          <!-- 滑块区 -->
          <div class="slider-col">
            <span class="col-label">比例编排（朱砂规则区）</span>
            <div class="stack-bar">
              <div class="seg platform" :style="{ width: platformRatio / 100 + '%' }" />
              <div class="seg hq" :style="{ width: hqRatio / 100 + '%' }" />
              <div class="seg store" :style="{ width: storeRatio / 100 + '%' }" />
            </div>
            <div class="slider-row">
              <label>平台抽佣 <b>{{ ratioPercent(platformRatio) }}</b></label>
              <input v-model.number="platformRatio" type="range" min="0" :max="10000" step="100" @input="onSlider" />
            </div>
            <div class="slider-row">
              <label>总部分润 <b>{{ ratioPercent(hqRatio) }}</b></label>
              <input v-model.number="hqRatio" type="range" min="0" :max="10000" step="100" @input="onSlider" />
            </div>
            <div class="slider-row store-row">
              <label>门店自动补齐 <b>{{ ratioPercent(storeRatio) }}</b></label>
              <div class="store-fill">{{ ratioPercent(storeRatio) }} · {{ yuan(storeAmount) }}</div>
            </div>
            <div class="rule-name-row">
              <input v-model="draftName" class="rule-name-input" placeholder="规则名称，如：连锁茶饮 · 标准分账模板" />
            </div>
            <div class="rule-dim-row">
              <label>业务类型
                <select v-model="draftBizType" class="rule-dim-select">
                  <option value="ALL">ALL · 全部支付方式</option>
                  <option value="ALIPAY_QR">ALIPAY_QR · 支付宝扫码</option>
                  <option value="SCAN">SCAN · 扫码</option>
                  <option value="CARD">CARD · 刷卡</option>
                  <option value="BALANCE">BALANCE · 余额</option>
                </select>
              </label>
              <label>主体范围
                <input v-model="draftSubjectScope" class="rule-dim-input" list="scope-options"
                  placeholder="ALL / TENANT:T001 / STORE:S001" />
                <datalist id="scope-options">
                  <option value="ALL">全部主体</option>
                  <option value="TENANT:T001">租户 T001</option>
                  <option value="STORE:S001">门店 S001</option>
                </datalist>
              </label>
            </div>
            <div class="canvas-actions">
              <span class="total-hint" :class="{ ok: ratioTotal === 10000, bad: ratioTotal !== 10000 }">
                合计 {{ ratioPercent(ratioTotal) }}{{ ratioTotal === 10000 ? ' ✓' : '（须=100%）' }}
              </span>
              <button v-if="canRuleEdit" type="button" class="btn primary small"
                :disabled="ratioTotal !== 10000 || !draftName || !accountsReady" @click="saveRule">保存规则</button>
            </div>
          </div>

          <div class="arrow-column"><span class="dash-arrow">→</span></div>

          <!-- 三张收益方卡 -->
          <div class="receivers-col">
            <span class="col-label">收益方到账</span>
            <div v-for="rc in receivers" :key="rc.key" class="receiver-card" :class="rc.key">
              <div class="rc-head"><span class="rc-dot" />{{ rc.label }}</div>
              <strong class="rc-amount">{{ yuan(rc.amount) }}</strong>
              <span class="rc-ratio">{{ ratioPercent(rc.ratio) }}</span>
              <template v-if="rc.key !== 'store'">
                <label class="rc-account-label">到账账户</label>
                <select v-model="accountBindings[rc.key]" class="rc-account">
                  <option value="">请选择账户</option>
                  <option v-for="a in accountsFor(rc.key)" :key="a.id" :value="a.id">{{ a.name }}</option>
                </select>
              </template>
              <span v-else class="rc-note">按订单所属门店自动入账</span>
            </div>
          </div>
        </div>
      </section>

      <!-- 底部：账户树 + 分账记录 -->
      <div class="lower-grid">
        <section class="panel paper-card tree-panel">
          <div class="panel-head"><span>账户层级</span><span class="panel-tag">{{ treeNodes.length }} 个根账户</span></div>
          <div v-if="treeNodes.length === 0" class="empty">暂无账户，点击右上角「新增账户」创建</div>
          <ul v-else class="account-tree">
            <AccountTreeNode v-for="n in treeNodes" :key="n.id" :node="n" />
          </ul>
        </section>

        <section class="panel paper-card records-panel">
          <div class="panel-head">
            <span>分账记录 · 最近</span>
            <button type="button" class="link-btn" @click="showAllRecords = !showAllRecords">
              {{ showAllRecords ? '收起' : '查看全部' }}
            </button>
          </div>
          <div v-if="records.length === 0" class="empty">暂无分账记录</div>
          <table v-else class="record-table">
            <thead>
              <tr><th>分账单号</th><th>关联订单</th><th>收益方</th><th>金额</th><th>状态</th><th v-if="canCompensate">操作</th></tr>
            </thead>
            <tbody>
              <tr v-for="r in displayRecords" :key="r.id">
                <td class="mono">{{ r.id }}</td>
                <td class="mono" :title="r.orderId">{{ r.orderId.slice(0, 12) }}…</td>
                <td>{{ r.accountName ?? '—' }}</td>
                <td class="num">{{ yuan(r.amount) }}</td>
                <td><span class="badge" :class="statusClass(r.status)">{{ statusLabel(r.status) }}</span></td>
                <td v-if="canCompensate">
                  <template v-if="r.status === 'FAILED'">
                    <button type="button" class="link-btn danger" @click="doRetry(r)">重试</button>
                    <button type="button" class="link-btn danger" @click="doCompensate(r)">补偿</button>
                  </template>
                  <template v-else-if="r.status === 'EXCEPTION_QUEUE'">
                    <button type="button" class="link-btn danger" @click="doCompensate(r)">人工补偿</button>
                  </template>
                  <span v-else class="muted">—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </section>
      </div>
    </template>

    <!-- 按订单手动执行分账（自动触发故障时的兜底入口） -->
    <el-dialog v-model="executeDialog" title="按订单执行分账" width="460px">
      <el-form label-width="100px">
        <el-form-item label="订单 ID"><el-input v-model="executeForm.orderId" placeholder="如：omx..." /></el-form-item>
      </el-form>
      <p class="execute-hint">
        分账金额由服务端按订单实付金额扣除已退款金额自动计算，不接受手工填写；仅支付成功（SUCCESS）或部分退款（PARTIAL_REFUNDED）且未全额退款的订单可分账，待支付/已关闭/已全额退款订单会被拒绝。
      </p>
      <template #footer>
        <button type="button" class="btn ghost" @click="executeDialog = false">取消</button>
        <button type="button" class="btn primary" @click="submitExecute">执行分账</button>
      </template>
    </el-dialog>

    <!-- 新增账户弹窗 -->
    <el-dialog v-model="accountDialog" title="新增账户" width="440px">
      <el-form label-width="90px">
        <el-form-item label="账户名称"><el-input v-model="accountForm.name" placeholder="如：总部分润账户" /></el-form-item>
        <el-form-item label="账户类型">
          <el-select v-model="accountForm.type" placeholder="选择类型">
            <el-option v-for="t in accountTypes" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="上级账户">
          <el-select v-model="accountForm.parentId" clearable placeholder="无（顶层）">
            <el-option v-for="a in flatAccounts" :key="a.id" :label="a.name" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="归属对象"><el-input v-model="accountForm.ownerId" placeholder="可选，如门店/子商户 ID" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="accountDialog = false">取消</el-button>
        <el-button type="primary" @click="submitAccount">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, defineComponent, h, onMounted, reactive, ref, type VNode } from 'vue'
import { can } from '@/api/auth'
import { ElMessage } from 'element-plus'
import {
  accountOverview, accountTree, listRules, listRecords, listAccounts, previewSplit,
  getRule, createRule, updateRule, createAccount, retryRecord, compensateRecord, executeSplit,
  yuan, ratioPercent,
  type AccountNodeVo, type AccountVo, type RuleVo, type RecordVo, type OverviewVo, type ReceiverReq, type PreviewVo
} from '@/api/adminAccount'

// 账户树节点（递归组件）
const AccountTreeNode: ReturnType<typeof defineComponent> = defineComponent({
  name: 'AccountTreeNode',
  props: { node: { type: Object as () => AccountNodeVo, required: true } },
  setup(props): () => VNode {
    return (): VNode => h('li', { class: 'tree-node' }, [
      h('div', { class: 'tree-row' }, [
        h('span', { class: 'tree-name' }, props.node.name),
        h('span', { class: 'tree-type' }, '［' + typeLabel(props.node.type) + '］'),
        h('span', { class: 'tree-balance' }, yuan(props.node.balance)),
      ]),
      props.node.children && props.node.children.length
        ? h('ul', { class: 'tree-children' }, props.node.children.map(c => h(AccountTreeNode, { key: c.id, node: c })))
        : null
    ])
  }
})

const loading = ref(true)
const error = ref('')
const overview = ref<OverviewVo | null>(null)
const rules = ref<RuleVo[]>([])
const records = ref<RecordVo[]>([])
const treeNodes = ref<AccountNodeVo[]>([])
const flatAccounts = ref<AccountVo[]>([])
const showAllRecords = ref(false)

const canAccountEdit = computed(() => can('account:edit'))
const canRuleEdit = computed(() => can('split:rule:edit'))
const canCompensate = computed(() => can('split:compensation:operate'))

// 编排草稿
const selectedRuleId = ref('')
const draftName = ref('')
const draftBizType = ref('ALL')
const draftSubjectScope = ref('ALL')
const draftAmount = ref(10000) // 分，默认 ¥100
const customYuan = ref(100)
const platformRatio = ref(2000)
const hqRatio = ref(3000)
const storeRatio = ref(5000)
const ratioTotal = computed(() => platformRatio.value + hqRatio.value + storeRatio.value)
const accountBindings = reactive<Record<string, string>>({ platform: '', hq: '' })
const accountsReady = computed(() => !!accountBindings.platform && !!accountBindings.hq)

function accountsFor(key: string): AccountVo[] {
  const type = key === 'platform' ? 'PLATFORM_FEE' : 'PROFIT'
  return flatAccounts.value.filter(a => a.type === type && a.status === 'ACTIVE')
}
function autoSelectAccounts() {
  for (const key of ['platform', 'hq']) {
    if (accountBindings[key]) continue
    const options = accountsFor(key)
    if (options.length === 1) accountBindings[key] = options[0].id
  }
}

const amountPresets = [100, 500, 1280, 5000]

const receivers = computed(() => [
  { key: 'platform', label: '平台技术服务', ratio: platformRatio.value, amount: Math.round(draftAmount.value * platformRatio.value / 10000) },
  { key: 'hq', label: '总部分润', ratio: hqRatio.value, amount: Math.round(draftAmount.value * hqRatio.value / 10000) },
  { key: 'store', label: '门店 · 含子商户', ratio: storeRatio.value, amount: Math.round(draftAmount.value * storeRatio.value / 10000) }
])
const storeAmount = computed(() => receivers.value[2].amount)

const accountTypes = [
  { value: 'MAIN', label: '主体账户' },
  { value: 'PROFIT', label: '分润账户' },
  { value: 'PLATFORM_FEE', label: '平台服务费' },
  { value: 'STORE_SUB', label: '门店子账户' },
  { value: 'SUB_MERCHANT', label: '子商户账户' }
]

const accountDialog = ref(false)
const accountForm = reactive({ name: '', type: 'PROFIT', parentId: '', ownerId: '' })
const executeDialog = ref(false)
const executeForm = reactive({ orderId: '' })

const displayRecords = computed(() => showAllRecords.value ? records.value : records.value.slice(0, 8))

async function load() {
  loading.value = true
  error.value = ''
  try {
    const results = await Promise.allSettled([
      accountOverview(), accountTree(), listRules(), listRecords({ page: 1, pageSize: 50 }),
      listAccounts({ page: 1, pageSize: 200 })
    ])
    const [ov, tree, rl, rec, acc] = results
    if (ov.status === 'fulfilled') overview.value = ov.value
    if (tree.status === 'fulfilled') treeNodes.value = tree.value
    if (rl.status === 'fulfilled') rules.value = rl.value
    if (rec.status === 'fulfilled') records.value = rec.value.list
    if (acc.status === 'fulfilled') flatAccounts.value = acc.value.list
    autoSelectAccounts()
    const failed = results.find(r => r.status === 'rejected')
    if (failed && (failed as PromiseRejectedResult).reason?.code === 20001) {
      error.value = '登录已失效，请重新登录'
    }
  } catch (e: any) {
    error.value = e?.message ?? '未知错误'
  } finally {
    loading.value = false
  }
}

function setAmount(yuan100: number) {
  draftAmount.value = yuan100 * 100
  customYuan.value = yuan100
}
function onCustomAmount() {
  const y = Number(customYuan.value)
  draftAmount.value = y >= 0 ? Math.round(y * 100) : 0
}
function onSlider() {
  storeRatio.value = Math.max(0, 10000 - platformRatio.value - hqRatio.value)
}
async function onSelectRule() {
  const r = rules.value.find(x => x.id === selectedRuleId.value)
  if (!r) {
    draftName.value = ''
    draftBizType.value = 'ALL'
    draftSubjectScope.value = 'ALL'
    platformRatio.value = 2000
    hqRatio.value = 3000
    storeRatio.value = 5000
    autoSelectAccounts()
    return
  }
  draftName.value = r.name
  draftBizType.value = r.bizType || 'ALL'
  draftSubjectScope.value = r.subjectScope || 'ALL'
  try {
    const detail = await getRule(r.id)
    const byType = new Map(detail.items.map(i => [i.receiverType, i]))
    const p = byType.get('PLATFORM')
    const h = byType.get('HQ')
    const s = byType.get('STORE')
    if (p) { platformRatio.value = Number(p.ratio); accountBindings.platform = p.accountId ?? '' }
    if (h) { hqRatio.value = Number(h.ratio); accountBindings.hq = h.accountId ?? '' }
    if (s) storeRatio.value = Number(s.ratio)
    autoSelectAccounts()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载规则详情失败')
  }
}

function buildReceivers(): ReceiverReq[] {
  return [
    { receiverType: 'PLATFORM', accountId: accountBindings.platform || null, ratio: platformRatio.value, name: '平台技术服务' },
    { receiverType: 'HQ', accountId: accountBindings.hq || null, ratio: hqRatio.value, name: '总部分润' },
    { receiverType: 'STORE', ratio: storeRatio.value, name: '门店 · 含子商户' }
  ]
}

async function saveRule() {
  if (ratioTotal.value !== 10000) { ElMessage.warning('三方比例合计须为 100%'); return }
  if (!draftName.value) { ElMessage.warning('请填写规则名称'); return }
  if (!accountsReady.value) { ElMessage.warning('请先为平台技术服务与总部分润选择到账账户'); return }
  try {
    // 保存前调 preview 做服务端口径校验（不落库）
    const preview: PreviewVo = await previewSplit({ amount: draftAmount.value, receivers: buildReceivers() })
    if (preview.remainder !== 0) { ElMessage.warning('服务端试算存在未分配余额'); return }
    const body = {
      name: draftName.value, receivers: buildReceivers(), status: 'ACTIVE',
      bizType: draftBizType.value, subjectScope: draftSubjectScope.value.trim().toUpperCase() || 'ALL'
    }
    if (selectedRuleId.value) await updateRule(selectedRuleId.value, body)
    else await createRule(body)
    ElMessage.success('规则已保存，自生效时间起对新订单生效')
    rules.value = await listRules()
    selectedRuleId.value = rules.value[0]?.id ?? ''
    await onSelectRule()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  }
}

function typeLabel(t: string): string {
  return accountTypes.find(x => x.value === t)?.label ?? t
}
function statusLabel(s: string): string {
  return ({
    SUCCESS: '已分账', PENDING: '处理中', PENDING_SPLIT: '待分账',
    FAILED: '失败·待补偿', EXCEPTION_QUEUE: '待人工处理',
    REVERSED: '已冲销', MANUAL_REVIEW: '待人工处理', SPLIT_FAILED: '分账失败',
  } as Record<string, string>)[s] ?? s
}
function statusClass(s: string): string {
  return ({
    SUCCESS: 'ok', PENDING: 'warn', PENDING_SPLIT: 'warn',
    FAILED: 'bad', EXCEPTION_QUEUE: 'bad', SPLIT_FAILED: 'bad',
  } as Record<string, string>)[s] ?? ''
}
function newRule() {
  selectedRuleId.value = ''
  draftName.value = ''
  platformRatio.value = 2000
  hqRatio.value = 3000
  storeRatio.value = 5000
  draftAmount.value = 10000
  customYuan.value = 100
  autoSelectAccounts()
}
function openAccountDialog() {
  accountForm.name = ''; accountForm.type = 'PROFIT'; accountForm.parentId = ''; accountForm.ownerId = ''
  accountDialog.value = true
}
async function submitAccount() {
  if (!accountForm.name) { ElMessage.warning('请填写账户名称'); return }
  try {
    await createAccount({ name: accountForm.name, type: accountForm.type,
      parentId: accountForm.parentId || undefined, ownerId: accountForm.ownerId || undefined })
    ElMessage.success('账户已创建')
    accountDialog.value = false
    treeNodes.value = await accountTree()
    flatAccounts.value = (await listAccounts({ page: 1, pageSize: 200 })).list
  } catch (e: any) {
    ElMessage.error(e?.message ?? '创建失败')
  }
}
function openExecuteDialog() {
  executeForm.orderId = ''
  executeDialog.value = true
}
async function submitExecute() {
  if (!executeForm.orderId.trim()) { ElMessage.warning('请填写订单 ID'); return }
  try {
    await executeSplit({ orderId: executeForm.orderId.trim() })
    ElMessage.success('分账执行完成')
    executeDialog.value = false
    records.value = (await listRecords({ page: 1, pageSize: 50 })).list
    overview.value = await accountOverview()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '执行分账失败')
  }
}
async function doRetry(r: RecordVo) {
  try { await retryRecord(r.id); ElMessage.success('已重试'); records.value = (await listRecords({ page: 1, pageSize: 50 })).list }
  catch (e: any) { ElMessage.error(e?.message ?? '重试失败') }
}
async function doCompensate(r: RecordVo) {
  try { await compensateRecord(r.id); ElMessage.success('已补偿'); records.value = (await listRecords({ page: 1, pageSize: 50 })).list }
  catch (e: any) { ElMessage.error(e?.message ?? '补偿失败') }
}

onMounted(load)
</script>

<style scoped>
.account-page { padding: 4px 0 24px; }
.page-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 18px; }
.head-title { display: flex; align-items: center; gap: 14px; }
.module-no { font-family: var(--font-serif); font-size: 34px; color: var(--cinnabar); font-weight: 700; }
.page-head h2 { margin: 0; font-size: 20px; color: var(--ink); }
.page-head p { margin: 4px 0 0; font-size: 12px; color: var(--ink-soft); }
.head-actions { display: flex; gap: 10px; }
.btn { border: 1px solid var(--line-strong); background: var(--paper-card); color: var(--ink);
  padding: 8px 16px; border-radius: 4px; cursor: pointer; font-size: 13px; }
.btn.primary { background: var(--cinnabar); color: #fff; border-color: var(--cinnabar); }
.btn.primary:disabled { opacity: .5; cursor: not-allowed; }
.btn.small { padding: 5px 12px; font-size: 12px; }
.paper-card { background: var(--paper-card); border: 1px solid var(--line); border-radius: 6px; }
.state-card { padding: 40px; text-align: center; color: var(--ink-soft); }
.state-card.error strong { color: var(--cinnabar); }
.spinner { display: inline-block; width: 14px; height: 14px; border: 2px solid var(--line-strong);
  border-top-color: var(--cinnabar); border-radius: 50%; animation: spin .8s linear infinite; vertical-align: middle; margin-right: 8px; }
@keyframes spin { to { transform: rotate(360deg); } }

.kpi-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 14px; margin-bottom: 16px; }
.kpi { padding: 16px 18px; display: flex; flex-direction: column; gap: 6px; }
.kpi-label { font-size: 12px; color: var(--ink-soft); }
.kpi-value { font-size: 24px; font-family: var(--font-serif); color: var(--ink); overflow: hidden; text-overflow: ellipsis; }
.kpi-value.tone-danger { color: var(--cinnabar); }
.kpi-sub { font-size: 11px; color: var(--ink-faint); }

.canvas { padding: 18px; margin-bottom: 16px; }
.section-head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 16px;
  border-bottom: 1px dashed var(--line); padding-bottom: 12px; }
.section-head strong { font-size: 15px; color: var(--ink); }
.section-head p { margin: 4px 0 0; font-size: 12px; color: var(--ink-soft); }
.rule-select { padding: 6px 10px; border: 1px solid var(--line-strong); background: var(--paper);
  border-radius: 4px; color: var(--ink); font-size: 12px; max-width: 240px; }
.canvas-body { display: grid; grid-template-columns: 200px 32px 1fr 32px 220px; align-items: stretch; gap: 6px; }
.col-label { display: block; font-size: 12px; color: var(--ink-soft); margin-bottom: 10px; font-weight: 600; }
.amount-presets { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 10px; }
.preset { border: 1px solid var(--line-strong); background: var(--paper); color: var(--ink);
  padding: 4px 8px; border-radius: 3px; cursor: pointer; font-size: 12px; }
.preset.active { background: var(--cinnabar); color: #fff; border-color: var(--cinnabar); }
.custom-amount { display: flex; align-items: center; gap: 6px; font-size: 11px; color: var(--ink-soft); }
.custom-amount input { width: 90px; padding: 4px 6px; border: 1px solid var(--line-strong);
  background: var(--paper); border-radius: 3px; }
.amount-display { margin-top: 14px; font-size: 22px; font-family: var(--font-serif); color: var(--cinnabar); }
.hint { font-size: 11px; color: var(--ink-faint); }
.arrow-column { display: flex; align-items: center; justify-content: center; }
.dash-arrow { font-size: 24px; color: var(--line-strong); }
.slider-col { border: 1px solid var(--cinnabar); border-radius: 6px; padding: 14px;
  background: repeating-linear-gradient(45deg, transparent, transparent 8px, rgba(178,58,46,.03) 8px, rgba(178,58,46,.03) 16px); }
.stack-bar { display: flex; height: 14px; border-radius: 3px; overflow: hidden; margin-bottom: 14px; border: 1px solid var(--line); }
.seg { height: 100%; transition: width .2s; }
.seg.platform { background: var(--cinnabar); }
.seg.hq { background: var(--warning); }
.seg.store { background: var(--success); }
.slider-row { margin-bottom: 10px; }
.slider-row label { display: flex; justify-content: space-between; font-size: 12px; color: var(--ink); }
.slider-row input[type=range] { width: 100%; accent-color: var(--cinnabar); }
.store-row { border-top: 1px dashed var(--line); padding-top: 8px; }
.store-fill { font-size: 12px; color: var(--success); margin-top: 4px; }
.rule-name-row { margin-top: 12px; }
.rule-name-input { width: 100%; padding: 6px 8px; border: 1px solid var(--line-strong);
  background: var(--paper); border-radius: 3px; color: var(--ink); font-size: 12px; }
.rule-dim-row { display: flex; gap: 8px; margin-top: 6px; }
.rule-dim-row label { flex: 1; display: flex; flex-direction: column; gap: 3px; font-size: 11px; color: var(--ink-soft); }
.rule-dim-select, .rule-dim-input { width: 100%; padding: 5px 6px; border: 1px solid var(--line);
  background: var(--paper); border-radius: 3px; color: var(--ink); font-size: 11px; }
.canvas-actions { display: flex; justify-content: space-between; align-items: center; margin-top: 12px; }
.total-hint { font-size: 12px; }
.total-hint.ok { color: var(--success); }
.total-hint.bad { color: var(--cinnabar); }
.receiver-card { border: 1px solid var(--line); border-radius: 5px; padding: 10px 12px; margin-bottom: 8px;
  background: var(--paper); display: flex; flex-direction: column; gap: 4px; }
.rc-head { font-size: 12px; color: var(--ink-soft); display: flex; align-items: center; gap: 6px; }
.rc-dot { width: 8px; height: 8px; border-radius: 50%; background: var(--line-strong); }
.receiver-card.platform .rc-dot { background: var(--cinnabar); }
.receiver-card.hq .rc-dot { background: var(--warning); }
.receiver-card.store .rc-dot { background: var(--success); }
.rc-amount { font-size: 18px; font-family: var(--font-serif); color: var(--ink); }
.rc-ratio { font-size: 11px; color: var(--ink-faint); }
.rc-account-label { font-size: 11px; color: var(--ink-soft); margin-top: 4px; }
.rc-account { width: 100%; padding: 4px 6px; border: 1px solid var(--line-strong);
  background: var(--paper); border-radius: 3px; color: var(--ink); font-size: 12px; }
.rc-note { font-size: 11px; color: var(--ink-faint); margin-top: 4px; }

.lower-grid { display: grid; grid-template-columns: 1fr 2fr; gap: 16px; }
.panel { padding: 16px; }
.panel-head { display: flex; justify-content: space-between; align-items: center;
  border-bottom: 1px solid var(--line); padding-bottom: 10px; margin-bottom: 12px; font-weight: 600; color: var(--ink); }
.panel-tag { font-size: 11px; color: var(--ink-faint); font-weight: 400; }
.empty { padding: 24px; text-align: center; color: var(--ink-faint); font-size: 12px; }
.account-tree, .tree-children { list-style: none; margin: 0; padding-left: 16px; }
.account-tree { padding-left: 0; }
.tree-row { display: flex; justify-content: space-between; gap: 8px; padding: 6px 0;
  border-bottom: 1px dashed var(--line); font-size: 12px; }
.tree-name { color: var(--ink); flex: 1; }
.tree-type { color: var(--ink-faint); font-size: 11px; }
.tree-balance { color: var(--cinnabar); font-variant-numeric: tabular-nums; }
.record-table { width: 100%; border-collapse: collapse; font-size: 12px; }
.record-table th, .record-table td { text-align: left; padding: 8px 6px; border-bottom: 1px solid var(--line); }
.record-table th { color: var(--ink-soft); font-weight: 600; }
.mono { font-family: monospace; color: var(--ink-soft); }
.num { text-align: right; font-variant-numeric: tabular-nums; }
.badge { padding: 2px 8px; border-radius: 10px; font-size: 11px; }
.badge.ok { background: rgba(74,124,89,.15); color: var(--success); }
.badge.warn { background: rgba(192,138,46,.15); color: var(--warning); }
.badge.bad { background: rgba(178,58,46,.15); color: var(--cinnabar); }
.link-btn { border: none; background: none; color: var(--cinnabar); cursor: pointer; font-size: 12px; padding: 0 4px; }
.link-btn.danger { color: var(--cinnabar-deep); }
.muted { color: var(--ink-faint); }
.execute-hint { margin: 0 0 10px; padding: 8px 10px; font-size: 12px; line-height: 1.6; color: var(--ink-soft);
  background: rgba(178, 58, 46, 0.05); border: 1px dashed var(--line-strong); border-radius: 4px; }
</style>
