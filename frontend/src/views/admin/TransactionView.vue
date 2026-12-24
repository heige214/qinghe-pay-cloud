<template>
  <div class="transaction-view">
    <div class="page-head">
      <div>
        <h2>交易中心</h2>
        <p>统一查看支付订单、退款、异常订单与回调日志</p>
      </div>
      <div class="head-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" :loading="exporting" @click="exportCsv">导出明细</el-button>
      </div>
    </div>

    <!-- 概览统计 -->
    <div class="overview-row">
      <div class="stat paper-card">
        <span class="stat-label">总笔数</span>
        <span class="stat-value">{{ overview.totalCount }}</span>
      </div>
      <div class="stat paper-card">
        <span class="stat-label">总金额</span>
        <span class="stat-value">¥{{ yuan(overview.totalAmount) }}</span>
      </div>
      <div class="stat paper-card">
        <span class="stat-label">退款笔数</span>
        <span class="stat-value">{{ overview.refundCount }}</span>
      </div>
      <div class="stat paper-card">
        <span class="stat-label">退款金额</span>
        <span class="stat-value">¥{{ yuan(overview.refundAmount) }}</span>
      </div>
    </div>

    <!-- 状态视图切换 -->
    <div class="status-tabs">
      <button
        v-for="tab in statusTabs"
        :key="tab.value"
        class="status-tab"
        :class="{ active: query.status === tab.value }"
        @click="switchStatus(tab.value)"
      >{{ tab.label }}</button>
    </div>

    <!-- 筛选区 -->
    <div class="filter-bar paper-card">
      <el-input
        v-model="query.keyword"
        placeholder="订单号 / 流水号 / 门店名"
        clearable
        style="width: 240px"
        @keyup.enter="load"
      />
      <el-select v-model="query.method" placeholder="支付方式" clearable style="width: 130px">
        <el-option label="扫码支付" value="SCAN" />
        <el-option label="银行卡" value="CARD" />
        <el-option label="会员储值" value="BALANCE" />
      </el-select>
      <el-date-picker
        v-model="dateRange"
        type="daterange"
        range-separator="至"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        value-format="YYYY-MM-DD"
        style="width: 260px"
      />
      <el-input-number v-model="query.minAmount" :min="0" placeholder="最小金额(分)" controls-position="right" style="width: 150px" />
      <el-input-number v-model="query.maxAmount" :min="0" placeholder="最大金额(分)" controls-position="right" style="width: 150px" />
      <el-button type="primary" @click="load">查询</el-button>
      <el-button @click="resetFilter">重置</el-button>
    </div>

    <!-- 订单列表 -->
    <div class="paper-card table-card">
      <el-table :data="rows" v-loading="loading" stripe border style="width: 100%" size="small">
        <el-table-column prop="createdAt" label="时间" width="160" />
        <el-table-column prop="orderNo" label="订单号" width="180" show-overflow-tooltip />
        <el-table-column prop="storeName" label="商户/门店" width="140" show-overflow-tooltip />
        <el-table-column prop="channelId" label="渠道" width="100">
          <template #default="{ row }">{{ row.channelId || '—' }}</template>
        </el-table-column>
        <el-table-column prop="payMethod" label="支付方式" width="100">
          <template #default="{ row }">{{ payMethodName(row.payMethod) }}</template>
        </el-table-column>
        <el-table-column label="支付金额" width="120" align="right">
          <template #default="{ row }">¥{{ yuan(row.paidAmount) }}</template>
        </el-table-column>
        <el-table-column label="手续费" width="100" align="right">
          <template #default="{ row }">¥{{ yuan(row.feeAmount) }}</template>
        </el-table-column>
        <el-table-column label="订单状态" width="110">
          <template #default="{ row }">
            <span class="status-tag" :class="'st-' + row.status.toLowerCase()">{{ statusLabel(row.status) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="分账状态" width="100">
          <template #default="{ row }">{{ splitStatusLabel(row.splitStatus) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row.id)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.pageSize"
          :total="total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="load"
          @size-change="load"
        />
      </div>
    </div>

    <!-- 退款单区块：仅 refund:view 可见 -->
    <div v-if="canRefundView" class="paper-card refund-section">
      <div class="section-head">
        <h3>退款单</h3>
        <el-button size="small" @click="loadRefunds">刷新</el-button>
      </div>
      <el-table :data="refundRows" v-loading="refundLoading" stripe border size="small">
        <el-table-column prop="id" label="退款单号" width="160" />
        <el-table-column prop="orderId" label="订单号" width="160" />
        <el-table-column label="金额" width="110" align="right">
          <template #default="{ row }">-¥{{ yuan(row.amount) }}</template>
        </el-table-column>
        <el-table-column prop="reason" label="原因" show-overflow-tooltip />
        <el-table-column prop="status" label="状态" width="100" />
        <el-table-column prop="createdAt" label="时间" width="160" />
      </el-table>
    </div>

    <!-- 订单详情弹窗 -->
    <el-dialog v-model="detailVisible" title="订单详情" width="760px" destroy-on-close>
      <div v-if="detail" class="detail-body">
        <div class="detail-grid">
          <div><span>订单号</span><b>{{ detail.orderNo }}</b>
            <el-button link size="small" @click="copy(detail.orderNo)">复制</el-button></div>
          <div><span>流水号</span><b>{{ detail.tradeNo || '—' }}</b>
            <el-button v-if="detail.tradeNo" link size="small" @click="copy(detail.tradeNo!)">复制</el-button></div>
          <div><span>门店</span><b>{{ detail.storeName }}</b></div>
          <div><span>渠道/方式</span><b>{{ detail.channelId || '—' }} / {{ payMethodName(detail.payMethod) }}</b></div>
          <div><span>会员</span><b>{{ detail.memberName || '—' }}</b></div>
          <div><span>收银员</span><b>{{ detail.cashierName || '—' }}</b></div>
          <div><span>创建时间</span><b>{{ detail.createdAt }}</b></div>
          <div><span>完成时间</span><b>{{ detail.completedAt || '—' }}</b></div>
        </div>

        <div class="amount-row">
          <div><span>原金额</span><b>¥{{ yuan(detail.originalAmount) }}</b></div>
          <div><span>优惠</span><b>-¥{{ yuan(detail.discountAmount) }}</b></div>
          <div><span>应收</span><b>¥{{ yuan(detail.receivableAmount) }}</b></div>
          <div><span>手续费</span><b>¥{{ yuan(detail.feeAmount) }}</b></div>
          <div class="em"><span>实收</span><b>¥{{ yuan(detail.paidAmount) }}</b></div>
        </div>

        <h4>商品项</h4>
        <el-table :data="detail.items" size="small" border>
          <el-table-column prop="name" label="商品" />
          <el-table-column prop="qty" label="数量" width="80" />
          <el-table-column label="单价" width="110"><template #default="{ row }">¥{{ yuan(row.price) }}</template></el-table-column>
          <el-table-column label="金额" width="110"><template #default="{ row }">¥{{ yuan(row.amount) }}</template></el-table-column>
        </el-table>

        <h4>分账明细</h4>
        <el-table :data="detail.splits" size="small" border>
          <el-table-column prop="receiver" label="收益方" />
          <el-table-column label="比例" width="100">
            <template #default="{ row }">{{ row.ratio == null ? '—' : row.ratio + '%' }}</template>
          </el-table-column>
          <el-table-column label="金额" width="120"><template #default="{ row }">¥{{ yuan(row.amount) }}</template></el-table-column>
          <el-table-column prop="status" label="状态" width="100" />
        </el-table>
        <p v-if="detail.splits.length === 0" class="empty-tip">暂无分账明细</p>

        <h4>退款记录</h4>
        <el-table v-if="canRefundView" :data="detail.refunds" size="small" border>
          <el-table-column label="金额" width="110"><template #default="{ row }">-¥{{ yuan(row.amount) }}</template></el-table-column>
          <el-table-column prop="reason" label="原因" />
          <el-table-column prop="status" label="状态" width="100" />
          <el-table-column prop="createdAt" label="时间" width="160" />
        </el-table>
        <p v-else class="empty-tip">需 refund:view 权限查看</p>

        <template v-if="canInitiateRefund && (detail.status === 'SUCCESS' || detail.status === 'PARTIAL_REFUNDED')">
          <h4>发起退款</h4>
          <div class="refund-form">
            <el-radio-group v-model="refundMode" size="small">
              <el-radio-button value="full">全额退款</el-radio-button>
              <el-radio-button value="partial">部分退款</el-radio-button>
            </el-radio-group>
            <el-input-number
              v-if="refundMode === 'partial'"
              v-model="refundAmountYuan"
              :min="0.01"
              :max="detail.refundableAmount / 100"
              :precision="2"
              :step="1"
              style="width: 160px"
            />
            <span class="unit">实付 ¥{{ yuan(detail.paidAmount) }} · 已退 ¥{{ yuan(detail.refundedAmount) }} · 剩余可退 ¥{{ yuan(detail.refundableAmount) }}</span>
            <el-input v-model="refundReason" placeholder="退款原因" style="width: 200px" />
            <el-button
              type="danger"
              :loading="refunding"
              :disabled="refundNeedsReview"
              :title="refundNeedsReview ? '单笔超 500 元需财务总监/CFO 复核（refund:approve）' : ''"
              @click="doRefund"
            >确认退款</el-button>
          </div>
          <p v-if="refundNeedsReview" class="review-hint">
            当前退款金额超过 500 元：需由财务总监/CFO（具备 refund:approve 权限）操作，当前账号无权直接退款，请切换账号在交易中心发起。
          </p>
        </template>
        <p v-else-if="detail.status === 'REFUNDED'" class="empty-tip">该订单已全额退款，不可再次退款</p>

        <!-- 事件：仅 order:event:view 可见 -->
        <template v-if="canEventView">
          <h4>回调 / 事件日志</h4>
          <el-table :data="events" size="small" border v-loading="eventLoading">
            <el-table-column prop="eventType" label="类型" width="140" />
            <el-table-column prop="statusCode" label="状态码" width="100" />
            <el-table-column prop="description" label="说明" />
            <el-table-column prop="createdAt" label="时间" width="160" />
          </el-table>
          <p v-if="events.length === 0 && !eventLoading" class="empty-tip">暂无事件记录</p>
        </template>
      </div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { can } from '@/api/auth'
import {
  listOrders, getOrderDetail, getOrderEvents, listRefunds, refund, exportOrdersCsv, yuan,
  type OrderQuery, type OrderListItem, type OrderDetail, type EventRecord, type RefundRecord, type Overview,
} from '@/api/adminOrders'

const loading = ref(false)
const exporting = ref(false)
const rows = ref<OrderListItem[]>([])
const total = ref(0)
const overview = ref<Overview>({ totalCount: 0, totalAmount: 0, refundCount: 0, refundAmount: 0 })

const query = reactive<OrderQuery>({
  keyword: '', status: 'ALL', method: undefined, startDate: undefined, endDate: undefined,
  minAmount: undefined, maxAmount: undefined, page: 1, pageSize: 20,
})
const dateRange = ref<[string, string] | null>(null)
watch(dateRange, (v) => {
  query.startDate = v?.[0]
  query.endDate = v?.[1]
})

const statusTabs = [
  { label: '全部', value: 'ALL' },
  { label: '支付成功', value: 'SUCCESS' },
  { label: '待分账', value: 'PENDING_SPLIT' },
  { label: '已退款', value: 'REFUNDED' },
  { label: '已取消', value: 'CLOSED' },
  { label: '支付失败', value: 'FAILED' },
  { label: '异常订单', value: 'ABNORMAL' },
] as const

const STATUS_LABELS: Record<string, string> = {
  SUCCESS: '支付成功', PARTIAL_REFUNDED: '部分退款', REFUNDED: '已退款', PENDING: '待支付', CLOSED: '已取消', FAILED: '支付失败', ABNORMAL: '异常',
}
const SPLIT_STATUS_LABELS: Record<string, string> = {
  PENDING_SPLIT: '待分账', PENDING: '待分账', SPLIT: '已分账',
  SPLIT_FAILED: '分账失败', MANUAL_REVIEW: '待人工处理',
  REVERSED: '已冲销', REFUNDED: '已退款', NOT_REQUIRED: '不参与分账',
}
function statusLabel(s: string): string { return STATUS_LABELS[s] || s || '—' }
function splitStatusLabel(s: string): string { return SPLIT_STATUS_LABELS[s] || s || '—' }
function payMethodName(m: string): string {
  return ({
    scan: '扫码支付', card: '银行卡', balance: '会员储值', alipay_qr: '支付宝扫码',
    SCAN: '扫码支付', CARD: '银行卡', BALANCE: '会员储值', ALIPAY_QR: '支付宝扫码',
  } as Record<string, string>)[m] || m || '—'
}

const canRefundView = computed(() => can('refund:view'))
const canEventView = computed(() => can('order:event:view'))
const canInitiateRefund = computed(() => can('refund:initiate'))
const canRefundApprove = computed(() => can('refund:approve'))
const refundFen = computed(() => {
  if (!detail.value) return 0
  if (refundMode.value === 'full' || refundAmountYuan.value == null) return detail.value.refundableAmount
  return Math.round(refundAmountYuan.value * 100)
})
const refundNeedsReview = computed(() => refundFen.value > 50000 && !canRefundApprove.value)

async function load() {
  loading.value = true
  try {
    const res = await listOrders({ ...query })
    rows.value = res.list
    total.value = res.total
    overview.value = res.overview
  } catch (e: any) {
    ElMessage.error(e?.message || '加载订单失败')
  } finally {
    loading.value = false
  }
}

function switchStatus(v: OrderQuery['status']) {
  query.status = v
  query.page = 1
  load()
}

function resetFilter() {
  query.keyword = ''
  query.method = undefined
  query.minAmount = undefined
  query.maxAmount = undefined
  dateRange.value = null
  query.status = 'ALL'
  query.page = 1
  load()
}

async function exportCsv() {
  exporting.value = true
  try {
    // 走后端按当前筛选条件全量生成，服务端强制校验权限与数据范围，不受分页条数限制
    const csv = await exportOrdersCsv({ ...query })
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `交易中心明细_${new Date().toISOString().slice(0, 10)}.csv`
    a.click()
    URL.revokeObjectURL(url)
    ElMessage.success('已按当前筛选条件导出全部订单明细')
  } catch (e: any) {
    ElMessage.error(e?.message || '导出失败')
  } finally {
    exporting.value = false
  }
}

// 详情
const detailVisible = ref(false)
const detail = ref<OrderDetail | null>(null)
const events = ref<EventRecord[]>([])
const eventLoading = ref(false)
const refundMode = ref<'full' | 'partial'>('full')
const refundAmountYuan = ref<number>()
const refundReason = ref('')
const refunding = ref(false)

async function openDetail(id: string) {
  detailVisible.value = true
  detail.value = null
  events.value = []
  refundMode.value = 'full'
  refundAmountYuan.value = undefined
  refundReason.value = ''
  try {
    detail.value = await getOrderDetail(id)
    if (canEventView.value) {
      eventLoading.value = true
      try { events.value = await getOrderEvents(id) } finally { eventLoading.value = false }
    }
  } catch (e: any) {
    ElMessage.error(e?.message || '加载详情失败')
  }
}

async function doRefund() {
  if (!detail.value) return
  const fen = refundMode.value === 'full' || refundAmountYuan.value == null
    ? detail.value.refundableAmount
    : Math.round(refundAmountYuan.value * 100)
  if (fen > 50000 && !canRefundApprove.value) {
    ElMessage.warning('单笔退款超过 500 元需财务总监/CFO 复核操作（当前账号无 refund:approve 权限）')
    return
  }
  try {
    await refund({ orderId: detail.value.id, amount: fen, reason: refundReason.value || '后台发起退款' })
    ElMessage.success('退款成功')
    detailVisible.value = false
    load()
    if (canRefundView.value) loadRefunds()
  } catch (e: any) {
    ElMessage.error(e?.message || '退款失败')
  }
}

// 退款单
const refundRows = ref<RefundRecord[]>([])
const refundLoading = ref(false)
async function loadRefunds() {
  if (!canRefundView.value) return
  refundLoading.value = true
  try {
    refundRows.value = (await listRefunds({ page: 1, pageSize: 50 })).list
  } catch (e: any) {
    ElMessage.error(e?.message || '加载退款单失败')
  } finally {
    refundLoading.value = false
  }
}

async function copy(text: string) {
  try { await navigator.clipboard.writeText(text); ElMessage.success('已复制') }
  catch { ElMessage.warning('复制失败，请手动复制') }
}

load()
if (canRefundView.value) loadRefunds()
</script>

<style scoped>
.transaction-view { padding: 4px 0; }
.page-head { display: flex; justify-content: space-between; align-items: flex-end; margin-bottom: 16px; }
.page-head h2 { font-family: var(--font-serif); font-size: 22px; margin: 0 0 4px; font-weight: 500; }
.page-head p { margin: 0; color: var(--el-text-color-secondary); font-size: 13px; }
.head-actions { display: flex; gap: 8px; }
.overview-row { display: grid; grid-template-columns: repeat(4, 1fr); gap: 12px; margin-bottom: 14px; }
.stat { padding: 14px 16px; display: flex; flex-direction: column; gap: 6px; }
.stat-label { font-size: 12px; color: var(--el-text-color-secondary); }
.stat-value { font-family: var(--font-serif); font-size: 22px; }
.status-tabs { display: flex; gap: 6px; margin-bottom: 12px; flex-wrap: wrap; }
.status-tab { border: 1px solid var(--el-border-color); background: transparent; padding: 6px 14px; border-radius: 6px; cursor: pointer; font-size: 13px; color: var(--el-text-color-regular); }
.status-tab.active { background: var(--el-color-primary); color: #fff; border-color: var(--el-color-primary); }
.filter-bar { display: flex; gap: 8px; align-items: center; padding: 12px; margin-bottom: 12px; flex-wrap: wrap; }
.table-card { padding: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.refund-section { padding: 14px; margin-top: 16px; }
.section-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.section-head h3 { margin: 0; font-family: var(--font-serif); font-size: 16px; font-weight: 500; }
.status-tag { padding: 2px 8px; border-radius: 4px; font-size: 12px; background: var(--el-fill-color-light); }
.status-tag.st-success { color: #067d3a; background: #e6f7ee; }
.status-tag.st-refunded, .status-tag.st-partial_refunded { color: #b8860b; background: #fbf3d9; }
.status-tag.st-abnormal, .status-tag.st-failed { color: #c0392b; background: #fdecea; }
.status-tag.st-closed, .status-tag.st-pending { color: #6b7280; background: #f3f4f6; }
.detail-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px 20px; margin-bottom: 14px; }
.detail-grid > div { display: flex; align-items: center; gap: 8px; font-size: 13px; }
.detail-grid span { color: var(--el-text-color-secondary); min-width: 60px; }
.amount-row { display: flex; gap: 18px; padding: 12px; background: var(--el-fill-color-lighter); border-radius: 6px; margin-bottom: 14px; }
.amount-row > div { display: flex; flex-direction: column; gap: 4px; }
.amount-row span { font-size: 12px; color: var(--el-text-color-secondary); }
.amount-row b { font-size: 15px; }
.amount-row .em b { color: var(--el-color-primary); }
.detail-body h4 { font-family: var(--font-serif); font-size: 14px; margin: 16px 0 8px; font-weight: 500; }
.empty-tip { color: var(--el-text-color-secondary); font-size: 12px; }
.refund-form { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
.refund-form .unit { font-size: 12px; color: var(--el-text-color-secondary); }
.review-hint { margin: 8px 0 0; padding: 8px 10px; font-size: 12px; line-height: 1.6; color: var(--cinnabar);
  background: rgba(178, 58, 46, 0.06); border: 1px solid var(--line); border-radius: 4px; }
</style>
