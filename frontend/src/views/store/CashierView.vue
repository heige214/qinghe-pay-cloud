<template>
  <div class="cashier">
    <div class="sv-head">
      <div>
        <h2 class="sv-title">工作台 · 收银台</h2>
        <p class="sv-sub">点单、识别会员自动打折、选择支付方式并开具收款凭证</p>
      </div>
      <div class="sv-actions">
        <span v-if="terminal.soldOut" class="sv-tag danger">本店今日售罄</span>
        <button
          v-if="terminal.isManager"
          class="sv-btn"
          :class="{ danger: terminal.soldOut }"
          @click="onToggleSoldOut"
        >{{ terminal.soldOut ? '取消售罄标记' : '标记本店今日售罄' }}</button>
      </div>
    </div>

    <div v-if="!terminal.isManager" class="sv-notice">
      <span class="nt-tag">店员</span>
      可正常点单收银；「本店今日售罄」仅店长可标记。
    </div>
    <div v-if="!terminal.currentShift.cashierId" class="sv-notice">
      <span class="nt-tag">未开班</span>
      当前未开班，请店长在「本店店员」中指定当班收银员后再收款。
    </div>
    <div v-else-if="terminal.isCrossDayShift" class="sv-notice">
      <span class="nt-tag">跨日未交班</span>
      当前班次（{{ terminal.currentShift.cashierName }} · {{ terminal.currentShift.startedAt }} 开班）已跨日未交班，按自然日隔离不可继续收款；请当班收银员先确认交班，或由店长在「本店店员」重新指定当班收银员。
    </div>
    <div v-else-if="!terminal.isOnDuty" class="sv-notice">
      <span class="nt-tag">非当班</span>
      当前当班收银员为 {{ terminal.currentShift.cashierName }}，仅本人可开单收款。
    </div>
    <div v-if="qrCloseFailed" class="sv-notice qr-close-alert">
      <span class="nt-tag">关单待处理</span>
      订单 {{ qrCloseFailed.orderNo }} 支付宝侧关单未成功（{{ qrCloseFailed.message }}），请勿重复收款。
      <div class="qr-close-actions">
        <button class="sv-btn sm" :disabled="qrCloseHandling" @click="retryCloseFailed">重试关单</button>
        <button class="sv-btn sm" :disabled="qrCloseHandling" @click="reconcileCloseFailed">核对并关闭本地单</button>
      </div>
    </div>

    <div class="cashier-grid">
      <!-- 商品区 -->
      <section class="paper-card sv-panel product-panel">
        <div class="sv-panel-title">
          <span>选择商品 <small>点击加入订单</small></span>
          <button v-if="terminal.isManager" class="sv-btn sm" @click="openAddProduct">＋ 添加商品</button>
        </div>
        <div class="products">
          <div
            v-for="p in terminal.products"
            :key="p.name"
            class="product"
            @click="add(p)"
          >
            <div class="drink" :style="{ background: p.color }">
              <span class="cup" /><span class="straw" />
            </div>
            <span class="product-name">{{ p.name }}</span>
            <span class="product-price">¥{{ fen(p.price) }}</span>
            <span v-if="countOf(p.name)" class="badge">{{ countOf(p.name) }}</span>
          </div>
        </div>
      </section>

      <!-- 订单区 -->
      <section class="paper-card sv-panel order-panel">
        <div class="sv-panel-title">当前订单 <small>{{ terminal.currentShift.cashierId ? `${terminal.currentShift.cashierName} 当班` : '未开班' }}</small></div>

        <div v-if="cart.length" class="cart-list">
          <div v-for="line in cart" :key="line.name" class="cart-line">
            <span class="cart-name">{{ line.name }}</span>
            <div class="stepper">
              <button aria-label="减少" @click="minus(line.name)">−</button>
              <span>{{ line.qty }}</span>
              <button aria-label="增加" @click="add(line.product)">+</button>
            </div>
            <span class="cart-amount">¥{{ fen(line.product.price * line.qty) }}</span>
          </div>
        </div>
        <div v-else class="cart-empty">点击左侧商品加入订单</div>

        <!-- 会员识别 -->
        <div class="member-box">
          <div class="box-label">识别会员 <small>自动按等级打折</small></div>
          <div class="member-search">
            <input
              v-model="memberPhone"
              class="sv-input"
              placeholder="输入手机号搜索会员"
              @keyup.enter="searchMember"
            />
            <button class="sv-btn" @click="searchMember">识别</button>
          </div>
          <div v-if="memberHint" class="sv-error" style="margin: 8px 0 0">{{ memberHint }}</div>
          <div v-if="member" class="member-card">
            <div class="member-info">
              <strong>{{ member.name }}</strong>
              <span class="sv-tag info">{{ member.level }} · {{ memberLevelConfig[member.level].label }}</span>
            </div>
            <div class="member-meta">
              储值余额 ¥{{ fen(member.balance) }} · {{ member.phone }}
            </div>
            <button class="sv-btn sm ghost" @click="clearMember">取消识别</button>
          </div>
        </div>

        <!-- 支付方式 -->
        <div class="pay-methods">
          <div class="box-label">支付方式</div>
          <div class="method-row">
            <button
              v-for="m in methods"
              :key="m.key"
              class="method"
              :class="{ active: payMethod === m.key }"
              :disabled="m.key === 'balance' && !member"
              @click="payMethod = m.key"
            >
              <span class="method-icon">{{ m.icon }}</span>{{ m.label }}
            </button>
          </div>
        </div>

        <!-- 金额汇总 -->
        <div class="amount-box">
          <div class="amount-line"><span>原价合计</span><span>¥{{ fen(subtotal) }}</span></div>
          <div v-if="discount > 0" class="amount-line off">
            <span>会员优惠（{{ memberLevelConfig[member!.level].label }}）</span>
            <span>− ¥{{ fen(discount) }}</span>
          </div>
          <div class="amount-total"><span>应收</span><strong>¥{{ fen(total) }}</strong></div>
        </div>

        <button class="pay-btn" :disabled="!cart.length || terminal.soldOut || !terminal.isOnDuty || terminal.isCrossDayShift" @click="submitOrder">
          {{ !terminal.currentShift.cashierId ? '未开班，暂不可收款' : terminal.isCrossDayShift ? '跨日未交班，请先交班/重新指定当班' : !terminal.isOnDuty ? '仅当班收银员可收款' : terminal.soldOut ? '本店今日已售罄' : '确认收款' }}
        </button>
      </section>
    </div>

    <!-- 支付宝当面付扫码弹窗 -->
    <StoreModal v-model="qrVisible" title="支付宝扫码支付">
      <div class="qr-box">
        <img v-if="qrImage" :src="qrImage" class="qr-img" alt="支付宝收款二维码" />
        <div class="qr-amount">¥{{ fen(qrOrder?.amount ?? 0) }}</div>
        <div class="qr-line"><span>订单号</span><span>{{ qrOrder?.orderNo }}</span></div>
        <div class="qr-tip">{{ qrStatusText }}</div>
      </div>
      <template #footer>
        <button class="sv-btn" @click="cancelQrPayment">取消支付</button>
        <button class="sv-btn primary" :disabled="qrChecking" @click="checkQrPayment">
          {{ qrChecking ? '查询中…' : '我已支付，刷新状态' }}
        </button>
      </template>
    </StoreModal>

    <!-- 添加商品（仅店长） -->
    <StoreModal v-model="productVisible" title="添加商品">
      <div class="sv-form-row">
        <label>商品名称</label>
        <input v-model="productForm.name" class="sv-input" placeholder="如 桂花酒酿" maxlength="64" />
      </div>
      <div class="sv-form-row">
        <label>单价（元）</label>
        <input v-model.number="productForm.priceYuan" class="sv-input" type="number" min="0.01" step="0.01" placeholder="例如 18" />
      </div>
      <div class="sv-form-row">
        <label>商品色块</label>
        <div class="color-row">
          <button
            v-for="c in presetColors"
            :key="c"
            type="button"
            class="color-dot"
            :class="{ active: productForm.color === c }"
            :style="{ background: c }"
            :aria-label="`色块 ${c}`"
            @click="productForm.color = c"
          />
        </div>
      </div>
      <p v-if="productError" class="sv-error">{{ productError }}</p>
      <p class="sv-hint">新商品添加后立即上架，所有店员在收银台可见；商品名称本店唯一。</p>
      <template #footer>
        <button class="sv-btn" @click="productVisible = false">取消</button>
        <button class="sv-btn primary" :disabled="productSubmitting" @click="onAddProduct">
          {{ productSubmitting ? '添加中…' : '确认添加' }}
        </button>
      </template>
    </StoreModal>
  </div>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import QRCode from 'qrcode'
import StoreModal from '@/components/store/StoreModal.vue'
import { toast } from '@/composables/useToast'
import { useStoreTerminal } from '@/stores/storeTerminal'
import { memberLevelConfig, type PayMethod, type StoreMember, type StoreOrder, type StoreProduct } from '@/types/store'

const terminal = useStoreTerminal()
const router = useRouter()

const fen = (v: number) => (v / 100).toFixed(2)

interface CartLine { name: string; product: StoreProduct; qty: number }
const cart = ref<CartLine[]>([])
const memberPhone = ref('')
const memberHint = ref('')
const member = ref<StoreMember | null>(null)
const payMethod = ref<PayMethod>('scan')
const qrVisible = ref(false)
const qrImage = ref('')
const qrOrder = ref<StoreOrder | null>(null)
const qrStatusText = ref('请用沙箱支付宝 App 扫一扫完成付款')
const qrExpireAt = ref(0)
const qrPollErrors = ref(0)
const qrChecking = ref(false)
let qrTimer: number | null = null

// 添加商品（店长）
const presetColors = ['#cfe0c3', '#e2cfb8', '#f2d9a8', '#e8dda6', '#d8d2b0', '#e6dcc8']
const productVisible = ref(false)
const productSubmitting = ref(false)
const productError = ref('')
const productForm = ref({ name: '', priceYuan: 18, color: presetColors[0] })

function openAddProduct() {
  if (!terminal.isManager) { toast('仅店长可添加商品', true); return }
  productForm.value = { name: '', priceYuan: 18, color: presetColors[0] }
  productError.value = ''
  productVisible.value = true
}

async function onAddProduct() {
  if (productSubmitting.value) return
  const name = productForm.value.name.trim()
  const price = Math.round(Number(productForm.value.priceYuan) * 100)
  if (!name) { productError.value = '请填写商品名称'; return }
  if (!Number.isFinite(price) || price <= 0) { productError.value = '请输入正确的单价'; return }
  productSubmitting.value = true
  try {
    const r = await terminal.addProduct({ name, price, color: productForm.value.color })
    if (!r.ok) { productError.value = r.message; return }
    productVisible.value = false
    toast(r.message)
  } finally {
    productSubmitting.value = false
  }
}

const methods = [
  { key: 'scan' as const, label: '扫码支付', icon: '▦' },
  { key: 'card' as const, label: '银行卡', icon: '▤' },
  { key: 'balance' as const, label: '会员储值', icon: '☺' },
  { key: 'alipay_qr' as const, label: '支付宝扫码', icon: '◉' },
]

function add(product: StoreProduct) {
  const line = cart.value.find((l) => l.name === product.name)
  if (line) line.qty += 1
  else cart.value.push({ name: product.name, product, qty: 1 })
}
function minus(name: string) {
  const line = cart.value.find((l) => l.name === name)
  if (!line) return
  line.qty -= 1
  if (line.qty <= 0) cart.value = cart.value.filter((l) => l.name !== name)
}
const countOf = (name: string) => cart.value.find((l) => l.name === name)?.qty ?? 0

const subtotal = computed(() => cart.value.reduce((s, l) => s + l.product.price * l.qty, 0))
const discount = computed(() =>
  member.value ? Math.round(subtotal.value * (1 - memberLevelConfig[member.value.level].discount)) : 0,
)
const total = computed(() => subtotal.value - discount.value)

function searchMember() {
  memberHint.value = ''
  const key = memberPhone.value.trim()
  if (!key) { memberHint.value = '请输入手机号'; return }
  const found = terminal.members.find((m) => m.phone.includes(key) || m.name.includes(key))
  if (!found) { memberHint.value = '未找到该会员'; member.value = null; return }
  member.value = found
  toast(`已识别会员 ${found.name} · ${memberLevelConfig[found.level].label}`)
}
function clearMember() {
  member.value = null
  memberPhone.value = ''
  if (payMethod.value === 'balance') payMethod.value = 'scan'
}

async function onToggleSoldOut() {
  const r = await terminal.toggleSoldOut()
  toast(r.message, !r.ok)
}

function stopQrPolling() {
  if (qrTimer !== null) { clearInterval(qrTimer); qrTimer = null }
}
const qrClosePending = new Set<string>()
const qrCloseFailed = ref<{ id: string; orderNo: string; message: string } | null>(null)
const qrCloseHandling = ref(false)
async function requestCloseQrOrder(id: string, orderNo = '') {
  if (qrClosePending.has(id)) return
  qrClosePending.add(id)
  try {
    let r = await terminal.closeAlipayQrOrder(id)
    if (!r.ok) {
      // 网关偶发抖动时先自动重试一次；仍失败提供显式「重试 / 核对并关闭本地单」入口
      await new Promise((resolve) => setTimeout(resolve, 500))
      r = await terminal.closeAlipayQrOrder(id)
    }
    if (!r.ok) {
      qrCloseFailed.value = { id, orderNo: orderNo || id, message: r.message }
      toast('关单未成功，请重试或核对后关闭本地单，勿重复收款', true)
    } else if (qrCloseFailed.value?.id === id) {
      qrCloseFailed.value = null
    }
  } finally {
    qrClosePending.delete(id)
  }
}
async function retryCloseFailed() {
  const target = qrCloseFailed.value
  if (!target || qrCloseHandling.value) return
  qrCloseHandling.value = true
  try {
    await requestCloseQrOrder(target.id, target.orderNo)
  } finally {
    qrCloseHandling.value = false
  }
}
async function reconcileCloseFailed() {
  const target = qrCloseFailed.value
  if (!target || qrCloseHandling.value) return
  qrCloseHandling.value = true
  try {
    const r = await terminal.reconcileAndCloseQrOrder(target.id)
    if (r.ok) {
      qrCloseFailed.value = null
      toast(r.message)
    } else {
      toast(r.message, true)
    }
  } finally {
    qrCloseHandling.value = false
  }
}
function cancelQrPayment() {
  qrVisible.value = false
}
// 弹窗以任何方式关闭（取消支付/关闭按钮/遮罩）时，关闭支付宝侧未支付交易，避免 PENDING 悬挂
watch(qrVisible, (v, oldV) => {
  stopQrPolling()
  if (!v && oldV && qrOrder.value) {
    const id = qrOrder.value.id
    const orderNo = qrOrder.value.orderNo
    qrOrder.value = null
    void requestCloseQrOrder(id, orderNo)
  }
})
onUnmounted(() => {
  stopQrPolling()
  document.removeEventListener('visibilitychange', onQrVisibilityChange)
})

function goPaySuccess(order: StoreOrder | null, msg = '收款成功，已记入本店流水') {
  cart.value = []
  clearMember()
  payMethod.value = 'scan'
  if (!order) return
  toast(msg)
  void router.push({ name: 'store-pay-success', query: { orderId: order.id } })
}

async function handleQrPaid(order: StoreOrder) {
  stopQrPolling()
  qrOrder.value = null
  qrVisible.value = false
  goPaySuccess(order, '支付宝收款成功，已记入本店流水')
  // 班次刷新不得阻断支付成功页面跳转
  void terminal.refreshShift().catch(() => {})
}

async function pollQrStatus() {
  if (!qrOrder.value) return
  if (Date.now() > qrExpireAt.value) {
    // 到期先主动查一次，避免支付宝回调延迟时误关已支付订单
    try {
      const last = await terminal.orderStatus(qrOrder.value.id)
      if (last.status === 'paid') { handleQrPaid(last); return }
    } catch { /* 继续按过期处理 */ }
    stopQrPolling()
    qrStatusText.value = '二维码已过期，正在关闭订单'
    qrVisible.value = false
    toast('二维码已过期，请重新发起支付', true)
    return
  }
  try {
    const latest = await terminal.orderStatus(qrOrder.value.id)
    qrPollErrors.value = 0
    if (latest.status === 'paid') { handleQrPaid(latest); return }
    if (latest.status === 'closed' || latest.status === 'refunded') {
      stopQrPolling()
      qrStatusText.value = '订单已关闭，请重新发起支付'
      return
    }
    qrStatusText.value = '请用沙箱支付宝 App 扫一扫完成付款'
  } catch (e) {
    qrPollErrors.value += 1
    const msg = e instanceof Error ? e.message : '网络异常'
    qrStatusText.value = `${msg}，正在重试…（也可点「我已支付，刷新状态」）`
  }
}

async function checkQrPayment() {
  if (!qrOrder.value || qrChecking.value) return
  qrChecking.value = true
  qrStatusText.value = '正在向支付服务查询订单状态…'
  try {
    const latest = await terminal.orderStatus(qrOrder.value.id)
    qrPollErrors.value = 0
    if (latest.status === 'paid') { handleQrPaid(latest); return }
    if (latest.status === 'closed' || latest.status === 'refunded') {
      stopQrPolling()
      qrStatusText.value = '订单已关闭，请重新发起支付'
      toast('订单已关闭，请重新发起支付', true)
      return
    }
    qrStatusText.value = '尚未收到支付结果，请稍候再点「我已支付，刷新状态」'
  } catch (e) {
    qrStatusText.value = `查询失败：${e instanceof Error ? e.message : '网络异常'}，请重试`
  } finally {
    qrChecking.value = false
  }
}

function onQrVisibilityChange() {
  if (document.visibilityState === 'visible' && qrVisible.value) void pollQrStatus()
}
document.addEventListener('visibilitychange', onQrVisibilityChange)

async function startAlipayQr() {
  const r = await terminal.createAlipayQrOrder({
    items: cart.value.map((l) => ({ productId: l.product.id, qty: l.qty })),
    memberId: member.value?.id,
  })
  if (!r.ok || !r.qrCode || !r.order) { toast(r.message, true); return }
  qrOrder.value = r.order
  qrImage.value = await QRCode.toDataURL(r.qrCode, { width: 220, margin: 2 })
  qrStatusText.value = '请用沙箱支付宝 App 扫一扫完成付款'
  qrExpireAt.value = Date.now() + (r.expireSeconds ?? 120) * 1000
  qrPollErrors.value = 0
  qrVisible.value = true
  stopQrPolling()
  void pollQrStatus()
  qrTimer = window.setInterval(() => { void pollQrStatus() }, 2500)
}

async function submitOrder() {
  if (payMethod.value === 'alipay_qr') { await startAlipayQr(); return }
  const result = await terminal.createOrder({
    items: cart.value.map((l) => ({ productId: l.product.id, qty: l.qty })),
    method: payMethod.value,
    memberId: member.value?.id,
  })
  if (!result.ok) { toast(result.message, true); return }
  goPaySuccess(result.order ?? null)
}
</script>

<style scoped>
.cashier-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.1fr) minmax(340px, 0.9fr);
  gap: 14px;
  align-items: start;
}
.product-panel, .order-panel { margin-bottom: 0; }
.products {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
}
.product {
  padding: 14px 10px;
  position: relative;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  border: 1px solid var(--line);
  border-radius: 3px;
  background: var(--paper-card);
  transition: transform 0.15s, border-color 0.15s;
}
.product:hover { border-color: var(--cinnabar); }
.product:active { transform: scale(0.97); }
.drink {
  width: 40px;
  height: 50px;
  border-radius: 6px 6px 12px 12px;
  position: relative;
  border: 1px solid rgba(0, 0, 0, 0.08);
}
.cup {
  position: absolute; left: 5px; right: 5px; top: 5px; bottom: 5px;
  border-radius: 4px 4px 9px 9px; background: rgba(255, 255, 255, 0.35);
}
.straw {
  position: absolute; width: 4px; height: 20px; background: var(--cinnabar);
  top: -11px; left: 24px; transform: rotate(12deg); border-radius: 2px;
}
.product-name { font-size: 12px; }
.product-price { color: var(--cinnabar); font-weight: 600; font-size: 13px; }
.badge {
  position: absolute; top: 5px; right: 5px; min-width: 18px; height: 18px;
  padding: 0 4px; border-radius: 9px; background: var(--cinnabar); color: #fff;
  font-size: 11px; display: flex; align-items: center; justify-content: center;
}
.cart-list { display: flex; flex-direction: column; gap: 8px; min-height: 48px; }
.cart-line { display: flex; align-items: center; gap: 8px; font-size: 12px; }
.cart-name { flex: 1; }
.stepper { display: flex; align-items: center; gap: 8px; }
.stepper button {
  width: 22px; height: 22px; border: 1px solid var(--line);
  background: var(--paper-card); border-radius: 3px; cursor: pointer;
  color: var(--ink); font-size: 14px; line-height: 1;
}
.cart-amount { width: 64px; text-align: right; font-variant-numeric: tabular-nums; }
.cart-empty {
  padding: 16px 0; text-align: center; font-size: 12px; color: var(--ink-faint);
  border: 1px dashed var(--line); border-radius: 3px;
}
.box-label {
  font-size: 12px; color: var(--ink-soft); margin: 16px 0 8px;
  display: flex; justify-content: space-between; align-items: center;
}
.box-label small { font-size: 10px; color: var(--ink-faint); }
.member-box, .pay-methods { border-top: 1px dashed var(--line); }
.member-search { display: flex; gap: 8px; }
.member-search .sv-input { flex: 1; min-width: 0; }
.member-card {
  margin-top: 10px; padding: 10px 12px; border: 1px solid var(--line);
  border-radius: 3px; background: rgba(17, 94, 89, 0.04);
  position: relative;
}
.member-info { display: flex; align-items: center; gap: 8px; font-size: 13px; }
.member-meta { font-size: 11px; color: var(--ink-soft); margin: 6px 0 8px; }
.method-row { display: grid; grid-template-columns: repeat(2, 1fr); gap: 8px; }
.method {
  display: flex; align-items: center; justify-content: center; gap: 5px;
  height: 38px; font-size: 12px; font-family: inherit; cursor: pointer;
  color: var(--ink-soft); background: var(--paper-card);
  border: 1px solid var(--line-strong); border-radius: 3px;
}
.method:hover:not(:disabled) { border-color: var(--cinnabar); }
.method.active { color: #115e59; border-color: #115e59; background: rgba(17, 94, 89, 0.07); font-weight: 600; }
.method:disabled { opacity: 0.4; cursor: not-allowed; }
.method-icon { font-size: 14px; }
.qr-box { display: flex; flex-direction: column; align-items: center; gap: 10px; padding: 6px 0; }
.qr-img { width: 220px; height: 220px; border: 1px solid var(--line); background: #fff; padding: 8px; }
.qr-amount { font-size: 22px; font-weight: 600; color: var(--cinnabar); }
.qr-line { display: flex; gap: 16px; font-size: 12px; color: var(--ink-soft); }
.qr-tip { font-size: 12px; color: var(--ink-soft); text-align: center; }
.amount-box {
  margin-top: 16px; padding-top: 12px; border-top: 1px dashed var(--line-strong);
  font-size: 12px;
}
.amount-line, .amount-total { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.amount-line { color: var(--ink-soft); margin-bottom: 6px; }
.amount-line.off { color: var(--success); }
.amount-total { margin-top: 10px; padding-top: 10px; border-top: 1px solid var(--line); }
.amount-total strong { font-size: 24px; color: var(--cinnabar); font-variant-numeric: tabular-nums; }
.pay-btn {
  width: 100%; padding: 12px; margin-top: 14px; background: var(--cinnabar);
  color: #fff; border: none; border-radius: 4px; font-size: 14px;
  cursor: pointer; font-family: inherit;
}
.pay-btn:disabled { background: var(--line-strong); cursor: not-allowed; }
.color-row { display: flex; gap: 8px; flex-wrap: wrap; }
.color-dot {
  width: 28px; height: 28px; border-radius: 50%;
  border: 2px solid transparent; cursor: pointer; padding: 0;
  box-shadow: inset 0 0 0 1px var(--line-strong);
}
.color-dot.active { border-color: var(--cinnabar); }
.qr-close-alert { border-color: var(--cinnabar); color: var(--ink); }
.qr-close-actions { display: flex; gap: 8px; margin-top: 8px; }
@media (max-width: 1100px) {
  .cashier-grid { grid-template-columns: 1fr; }
  .products { grid-template-columns: repeat(4, 1fr); }
}
</style>
