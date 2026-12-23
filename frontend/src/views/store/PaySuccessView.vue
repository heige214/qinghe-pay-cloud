<template>
  <div class="pay-success">
    <div class="sv-head">
      <div>
        <h2 class="sv-title">支付成功</h2>
        <p class="sv-sub">款项已实时入账，本笔收款凭证已记入本店流水</p>
      </div>
    </div>

    <div class="success-wrap">
      <div v-if="loading" class="paper-card success-card state-card">正在加载支付凭证…</div>
      <div v-else-if="!order" class="paper-card success-card state-card">
        <p>未找到该订单的支付凭证，或订单不属于当前门店</p>
        <button class="sv-btn primary" @click="backToCashier">返回收银台</button>
      </div>
      <div v-else class="paper-card success-card">
        <div class="success-hero">
          <div class="success-check">✓</div>
          <h3>收款成功</h3>
          <div class="success-amount">¥{{ fen(order.amount) }}</div>
          <div class="success-tip">{{ payMethodNames[order.method] }} · 已记入本店流水</div>
          <span class="receipt-seal seal" :class="{ stamped }">收讫</span>
        </div>

        <div class="receipt-divider">· · · · · · · ·</div>
        <div class="receipt-row"><span>门店</span><span>{{ getSession()?.storeName || '门店' }}</span></div>
        <div class="receipt-row"><span>订单号</span><span>{{ order.orderNo }}</span></div>
        <div v-if="order.tradeNo" class="receipt-row"><span>渠道流水号</span><span>{{ order.tradeNo }}</span></div>
        <div class="receipt-row"><span>支付方式</span><span>{{ payMethodNames[order.method] }}</span></div>
        <div v-if="order.memberName" class="receipt-row"><span>会员</span><span>{{ order.memberName }}</span></div>
        <div class="receipt-row"><span>收银员</span><span>{{ order.cashierName }}</span></div>
        <div class="receipt-row"><span>时间</span><span>{{ order.createdAt }}</span></div>
        <div class="receipt-divider">· · · · · · · ·</div>
        <div v-for="line in order.items" :key="line.name" class="receipt-line">
          <span>{{ line.name }} ×{{ line.qty }}</span>
          <span>¥{{ fen(line.price * line.qty) }}</span>
        </div>
        <div v-if="order.discount > 0" class="receipt-line off">
          <span>会员优惠</span><span>− ¥{{ fen(order.discount) }}</span>
        </div>
        <small>本凭证为收款凭证 · 已记入本店流水</small>

        <div class="success-actions">
          <button class="sv-btn" @click="backToCashier">继续收款</button>
          <button v-if="terminal.isManager" class="sv-btn primary" @click="goFlow">查看本店流水</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { storeApi } from '@/api/store'
import { getSession } from '@/api/auth'
import { useStoreTerminal } from '@/stores/storeTerminal'
import { payMethodNames, type StoreOrder } from '@/types/store'

const route = useRoute()
const router = useRouter()
const terminal = useStoreTerminal()

const fen = (v: number) => (v / 100).toFixed(2)
const loading = ref(true)
const order = ref<StoreOrder | null>(null)
const stamped = ref(false)

async function loadOrder() {
  const id = String(route.query.orderId || '')
  loading.value = true
  order.value = null
  stamped.value = false
  if (!id) { loading.value = false; return }
  try {
    const o = await storeApi.orderStatus(id)
    order.value = o
    if (o) {
      void nextTick(() => { setTimeout(() => { stamped.value = true }, 260) })
    }
  } catch {
    order.value = null
  } finally {
    loading.value = false
  }
}

function backToCashier() {
  void router.push('/store')
}
function goFlow() {
  void router.push('/store/flow')
}

onMounted(loadOrder)
watch(() => route.query.orderId, loadOrder)
</script>

<style scoped>
.success-wrap { display: flex; justify-content: center; padding: 12px 0 24px; }
.success-card {
  width: min(100%, 480px);
  padding: 28px 32px 22px;
  position: relative;
  text-align: center;
  font-family: var(--font-serif);
}
.state-card { padding: 48px 24px; color: var(--ink-soft); font-family: var(--font-sans); }
.state-card p { margin: 0 0 18px; font-size: 13px; }
.success-hero { position: relative; padding: 4px 0 8px; }
.success-check {
  width: 56px; height: 56px; margin: 0 auto 12px;
  border-radius: 50%; background: var(--success); color: #fff;
  font-size: 30px; line-height: 56px; font-family: var(--font-sans);
}
.success-hero h3 { margin: 0; font-size: 16px; color: var(--ink); letter-spacing: 0.12em; }
.success-amount { font-size: 38px; color: var(--cinnabar); margin: 10px 0 6px; font-weight: 700; }
.success-tip { font-size: 12px; color: var(--ink-soft); font-family: var(--font-sans); }
.receipt-seal {
  position: absolute; top: 2px; right: 0;
  width: 54px; height: 54px; font-size: 15px;
  opacity: 0; transform: scale(2) rotate(-20deg);
  transition: opacity 0.25s, transform 0.25s cubic-bezier(0.2, 1.4, 0.4, 1);
}
.receipt-seal.stamped { opacity: 1; transform: scale(1) rotate(-8deg); }
.receipt-divider { color: var(--ink-faint); font-size: 11px; letter-spacing: 2px; margin: 12px 0; }
.receipt-row, .receipt-line {
  display: flex; justify-content: space-between; font-size: 12px; margin: 6px 0;
}
.receipt-row span:first-child { color: var(--ink-soft); }
.receipt-line.off { color: var(--success); }
.success-card small { display: block; margin-top: 14px; color: var(--ink-faint); font-family: var(--font-sans); font-size: 11px; }
.success-actions {
  display: flex; justify-content: center; gap: 10px;
  margin-top: 20px; padding-top: 16px; border-top: 1px dashed var(--line-strong);
  font-family: var(--font-sans);
}
</style>
