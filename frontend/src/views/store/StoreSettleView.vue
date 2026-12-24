<template>
  <div>
    <div class="sv-head">
      <div>
        <h2 class="sv-title">交接班与交班记录</h2>
        <p class="sv-sub">汇总当班实收、退款与差异，由当班收银员本人确认交班并归档；店长查看全店，店员仅查看本人收银记录与当班汇总</p>
      </div>
      <div class="sv-actions">
        <button
          class="sv-btn primary"
          :disabled="!terminal.isOnDuty"
          :title="terminal.isOnDuty ? '' : terminal.currentShift.cashierId ? '仅当班收银员本人可确认交班' : '当前未开班'"
          @click="openConfirm"
        >确认交班</button>
      </div>
    </div>

    <div v-if="!terminal.currentShift.cashierId" class="sv-notice">
      <span class="nt-tag">未开班</span>
      当前没有当班收银员，请店长在「本店店员」中指定当班收银员后开始收款；交班记录仍可查看。
    </div>
    <div v-else-if="!terminal.isOnDuty" class="sv-notice">
      <span class="nt-tag">仅查看</span>
      仅当班收银员 {{ terminal.currentShift.cashierName }} 本人可确认交班，其余人只能查看当班汇总与交班记录。
    </div>

    <div v-if="terminal.currentShift.cashierId" class="sv-notice" style="background: rgba(17, 94, 89, 0.06)">
      <span class="nt-tag" style="color: #115e59; border-color: #115e59">当班</span>
      收银员 {{ terminal.currentShift.cashierName }} · 开班时间 {{ terminal.currentShift.startedAt }}
    </div>
    <div v-if="terminal.isCrossDayShift" class="sv-notice" style="background: rgba(178, 58, 46, 0.07)">
      <span class="nt-tag">跨日未交班</span>
      当前班次为 {{ terminal.currentShift.startedAt }} 开班，按自然日隔离不可继续收款；当班收银员可确认交班归档原开班日汇总，或店长在「本店店员」重新指定当班（自动归档原班次并开启今日新班次）。
    </div>

    <div class="sv-kpis">
      <div class="paper-card sv-kpi">
        <div class="sv-kpi-label">当班订单数</div>
        <div class="sv-kpi-value">{{ terminal.shiftSummary.orders }}</div>
        <div class="sv-kpi-hint">含已退款 / 已取消订单</div>
      </div>
      <div class="paper-card sv-kpi">
        <div class="sv-kpi-label">当班实收（实时）</div>
        <div class="sv-kpi-value ok">¥{{ fen(terminal.shiftSummary.received) }}</div>
        <div class="sv-kpi-hint">已支付订单金额合计，随收款实时更新</div>
      </div>
      <div class="paper-card sv-kpi">
        <div class="sv-kpi-label">当班退款</div>
        <div class="sv-kpi-value em">¥{{ fen(terminal.shiftSummary.refund) }}</div>
        <div class="sv-kpi-hint">已退款订单金额合计</div>
      </div>
      <div class="paper-card sv-kpi">
        <div class="sv-kpi-label">系统净额</div>
        <div class="sv-kpi-value">¥{{ fen(net) }}</div>
        <div class="sv-kpi-hint">实收 − 退款，交班实点比对基准</div>
      </div>
    </div>

    <div class="paper-card sv-panel">
      <div class="sv-panel-title">{{ terminal.isManager ? "当班订单明细" : "我的当班收银记录" }} <small>共 {{ terminal.shiftOrders.length }} 笔</small></div>
      <div class="sv-table-wrap">
        <table class="sv-table">
          <thead><tr><th>订单号</th><th>时间</th><th>支付方式</th><th>实收</th><th>状态</th><th>收银员</th></tr></thead>
          <tbody>
            <tr v-for="o in terminal.shiftOrders" :key="o.id">
              <td class="mono">{{ o.orderNo }}</td>
              <td class="muted num">{{ o.createdAt.slice(5) }}</td>
              <td>{{ payMethodNames[o.method] }}</td>
              <td class="num strong">¥{{ fen(o.amount) }}</td>
              <td><span class="sv-tag" :class="orderStatusTone(o.status)">{{ orderStatusLabel(o.status) }}</span></td>
              <td>{{ o.cashierName }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-if="!terminal.shiftOrders.length" class="sv-empty">
        {{ terminal.currentShift.cashierId ? '本班暂无订单' : '当前未开班' }}
      </div>
    </div>

    <div class="paper-card sv-panel">
      <div class="sv-panel-title">{{ terminal.isManager ? "日结明细" : "我的收银汇总" }} <small>{{ terminal.isManager ? "全店按天汇总各收款方式的金额与笔数" : "仅自己收银的订单，按天汇总" }}</small></div>
      <div class="sv-table-wrap">
        <table class="sv-table">
          <thead>
            <tr>
              <th>日期</th>
              <th>扫码支付</th>
              <th>银行卡</th>
              <th>会员储值</th>
              <th>合计</th>
              <th>退款（不计入实收）</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="d in terminal.dailySummaries" :key="d.date">
              <td class="num">{{ d.date }}</td>
              <td class="num">{{ d.methods.scan.count }} 笔<br /><span class="strong">¥{{ fen(d.methods.scan.amount) }}</span></td>
              <td class="num">{{ d.methods.card.count }} 笔<br /><span class="strong">¥{{ fen(d.methods.card.amount) }}</span></td>
              <td class="num">{{ d.methods.balance.count }} 笔<br /><span class="strong">¥{{ fen(d.methods.balance.amount) }}</span></td>
              <td class="num strong">{{ d.totalCount }} 笔<br />¥{{ fen(d.totalAmount) }}</td>
              <td class="num muted">{{ d.refundCount ? `${d.refundCount} 笔 · ¥${fen(d.refundAmount)}` : '—' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-if="!terminal.dailySummaries.length" class="sv-empty">暂无日结明细</div>
    </div>

    <div class="paper-card sv-panel">
      <div class="sv-panel-title">{{ terminal.isManager ? "交班记录" : "我的交班记录" }} <small>{{ terminal.isManager ? "最近" : "本人最近" }} {{ terminal.shifts.length }} 次交班</small></div>
      <div class="sv-table-wrap">
        <table class="sv-table">
          <thead>
            <tr><th>开班日期</th><th>当班收银员</th><th>订单数</th><th>实收</th><th>退款</th><th>实点金额</th><th>差异</th><th>交班人</th><th>交班时间</th></tr>
          </thead>
          <tbody>
            <tr v-for="s in terminal.shifts" :key="s.id">
              <td class="num">{{ s.date }}</td>
              <td>{{ s.cashierName }}</td>
              <td class="num">{{ s.orders }}</td>
              <td class="num">¥{{ fen(s.received) }}</td>
              <td class="num">¥{{ fen(s.refund) }}</td>
              <td class="num">¥{{ fen(s.counted) }}</td>
              <td class="num" :class="s.difference === 0 ? '' : 'em strong'">
                {{ s.difference === 0 ? '平' : `${s.difference > 0 ? '+' : '−'}¥${fen(Math.abs(s.difference))}` }}
              </td>
              <td>{{ s.confirmedBy }}</td>
              <td class="muted num">{{ s.confirmedAt.slice(5) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-if="!terminal.shifts.length" class="sv-empty">暂无交班记录</div>
    </div>

    <StoreModal v-model="confirmVisible" title="确认交班">
      <dl class="sv-detail">
        <dt>当班收银员</dt><dd>{{ terminal.currentShift.cashierName }}</dd>
        <dt>当班订单数</dt><dd>{{ terminal.shiftSummary.orders }} 笔</dd>
        <dt>当班实收</dt><dd>¥{{ fen(terminal.shiftSummary.received) }}</dd>
        <dt>当班退款</dt><dd>¥{{ fen(terminal.shiftSummary.refund) }}</dd>
        <dt>系统净额</dt><dd class="strong">¥{{ fen(net) }}</dd>
      </dl>
      <div class="sv-form-row">
        <label>实点金额（元）</label>
        <input v-model.number="countedYuan" class="sv-input" type="number" step="0.01" />
      </div>
      <p class="sv-hint">
        差异 = 实点金额 − 系统净额，当前为
        <strong :style="{ color: diff === 0 ? 'var(--success)' : 'var(--cinnabar)' }">
          {{ diff === 0 ? '平账' : `${diff > 0 ? '+' : '−'}¥${fen(Math.abs(diff))}` }}
        </strong>
        。确认后归档为交班记录并清空当班，需店长在「本店店员」重新指定当班收银员后开始新班次。
      </p>
      <p v-if="formError" class="sv-error">{{ formError }}</p>
      <template #footer>
        <button class="sv-btn" @click="confirmVisible = false">取消</button>
        <button class="sv-btn primary" @click="onConfirm">确认交班</button>
      </template>
    </StoreModal>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import StoreModal from '@/components/store/StoreModal.vue'
import { toast } from '@/composables/useToast'
import { useStoreTerminal } from '@/stores/storeTerminal'
import { orderStatusLabel, orderStatusTone, payMethodNames } from '@/types/store'

const terminal = useStoreTerminal()
const fen = (v: number) => (v / 100).toFixed(2)
const net = computed(() => terminal.shiftSummary.received - terminal.shiftSummary.refund)

const confirmVisible = ref(false)
const countedYuan = ref(0)
const formError = ref('')
const countedFen = computed(() => Math.round(Number(countedYuan.value) * 100))
const diff = computed(() => countedFen.value - net.value)

function openConfirm() {
  if (!terminal.currentShift.cashierId) { toast('当前未开班，无法交班', true); return }
  if (!terminal.isOnDuty) { toast('仅当班收银员本人可确认交班', true); return }
  countedYuan.value = net.value / 100
  formError.value = ''
  confirmVisible.value = true
}
async function onConfirm() {
  const r = await terminal.confirmShift(countedFen.value)
  if (!r.ok) { formError.value = r.message; return }
  confirmVisible.value = false
  toast(r.message)
}
</script>
