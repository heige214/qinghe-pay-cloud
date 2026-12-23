<template>
  <div class="channel-view">
    <div class="page-head">
      <div>
        <span class="eyebrow">Channels · 03</span>
        <h2>渠道中心</h2>
        <p>
          管理支付通道、路由策略与实时监控 · 指标来自支付网关真实调用埋点
          <button type="button" class="live-badge" :class="{ busy: liveRefreshing }" title="每 10 秒自动拉取真实指标，点击立即刷新" @click="liveRefresh">
            <i class="live-dot" />实时 · 10s
          </button>
        </p>
      </div>
      <div class="head-actions">
        <el-button v-if="canView" :loading="selfChecking" class="head-btn" @click="runSelfCheck">支付宝网关自检</el-button>
        <el-button v-if="canConfig" type="primary" class="head-btn" @click="openChannelDialog()">新增渠道</el-button>
      </div>
    </div>

    <div v-if="selfCheckResult" class="self-check-bar paper-card" :class="{ ok: selfCheckResult.signatureVerified }">
      <strong>支付宝网关自检</strong>
      <span>配置 {{ selfCheckResult.configReady ? '就绪' : '缺失' }} · 连通 {{ selfCheckResult.gatewayReachable ? '正常' : '异常' }}
        · 验签 {{ selfCheckResult.signatureVerified ? '通过' : '失败' }} · {{ selfCheckResult.responseMs }}ms
        · APPID {{ selfCheckResult.appIdMasked }} · {{ selfCheckResult.gatewayHost }}</span>
      <span class="sc-msg">{{ selfCheckResult.message }}</span>
      <span v-if="selfCheckResult.traceId" class="sc-trace">traceId: {{ selfCheckResult.traceId }}</span>
    </div>

    <!-- 四格指标（真实埋点） -->
    <div class="metric-row">
      <div class="metric paper-card">
        <span class="metric-label">已接入渠道</span>
        <span class="metric-value">{{ allChannels.length }}</span>
      </div>
      <div class="metric paper-card">
        <span class="metric-label">今日成功率</span>
        <span class="metric-value">{{ fmtRate(overview?.todaySuccessRate) }}</span>
      </div>
      <div class="metric paper-card">
        <span class="metric-label">平均响应时间</span>
        <span class="metric-value">{{ fmtMs(overview?.avgResponseMs) }}</span>
      </div>
      <div class="metric paper-card">
        <span class="metric-label">故障切换次数</span>
        <span class="metric-value">{{ overview?.failoverCount ?? 0 }}</span>
      </div>
    </div>

    <!-- 接入渠道列表 -->
    <div class="filter-bar paper-card">
      <el-input v-model="channelQuery.keyword" placeholder="编码 / 名称" clearable style="width: 220px" @keyup.enter="reloadChannels" />
      <el-select v-model="channelQuery.status" placeholder="状态" clearable style="width: 140px">
        <el-option label="启用" value="ENABLED" />
        <el-option label="停用" value="DISABLED" />
      </el-select>
      <el-button type="primary" class="filter-btn" @click="reloadChannels">查询</el-button>
      <el-button class="filter-btn" @click="resetChannelQuery">重置</el-button>
    </div>

    <div v-if="error" class="paper-card err-state">加载失败：{{ error }} <el-button link type="primary" @click="reloadAll">重试</el-button></div>
    <div v-else-if="loading && !loaded" class="paper-card loading-state">加载中…</div>
    <div v-else-if="channels.list.length === 0" class="paper-card empty-state">
      <div class="empty-mark">◇</div>
      <p>暂无渠道数据</p>
      <small>点击右上角「新增渠道」开始配置真实支付通道。</small>
    </div>
    <div v-else class="paper-card table-card">
      <el-table :data="channelRows" stripe border size="small">
        <el-table-column label="渠道" min-width="150">
          <template #default="{ row }">
            <span class="channel-name">{{ row.name }}</span>
            <span v-if="row.isDefault" class="tag-default">默认</span>
          </template>
        </el-table-column>
        <el-table-column label="商户号" min-width="150">
          <template #default="{ row }"><span class="mono">{{ row.merchantNo || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="支持方式" min-width="150">
          <template #default="{ row }">
            <el-tag v-for="m in methodList(row.supportedMethods)" :key="m" size="small" effect="plain" class="method-tag">{{ m }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="费率" width="90" align="right">
          <template #default="{ row }"><span class="mono">{{ feePercent(row.feeRate) }}</span></template>
        </el-table-column>
        <el-table-column label="实时 TPS" width="100" align="right">
          <template #default="{ row }"><span class="mono">{{ row.tps.toFixed(2) }}</span></template>
        </el-table-column>
        <el-table-column label="成功率" width="95" align="right">
          <template #default="{ row }"><span class="mono">{{ fmtRate(row.successRate) }}</span></template>
        </el-table-column>
        <el-table-column label="趋势" width="160" align="center">
          <template #default="{ row }">
            <Sparkline :points="row.trend" :alert="row.state === 'ALERT'" :disabled="row.state === 'DISABLED'" />
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <span class="status-tag" :class="stateClass(row.state)">{{ stateText(row.state) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="配置" width="150">
          <template #default="{ row }">
            <el-button v-if="canConfig" link type="primary" size="small" @click="openChannelDialog(row)">配置</el-button>
            <el-button v-else link type="primary" size="small" @click="openDetail(row)">详情</el-button>
            <el-dropdown v-if="canConfig" trigger="click" @command="(cmd: string) => onChannelCommand(cmd, row)">
              <el-button link size="small" class="more-btn">···</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="toggle">{{ row.status === 'ENABLED' ? '停用渠道' : '启用渠道' }}</el-dropdown-item>
                  <el-dropdown-item command="default" :disabled="row.isDefault || row.status !== 'ENABLED'">设为默认</el-dropdown-item>
                  <el-dropdown-item command="detail">查看详情</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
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

    <!-- 底部双栏：左路由策略 / 右渠道日志 -->
    <div class="bottom-grid">
      <section class="paper-card panel" v-if="canRouteView">
        <div class="panel-head">
          <div>
            <h3>路由策略 · 当前生效</h3>
            <small>条件 → 通道顺序 · 保存后只对新订单生效</small>
          </div>
          <el-button v-if="canConfig" link type="primary" size="small" @click="openRouteDialog()">+ 新增策略</el-button>
        </div>
        <div v-if="routesLoading" class="mini-state">加载中…</div>
        <div v-else-if="routesError" class="mini-state err-text">加载失败：{{ routesError }} <el-button link type="primary" @click="loadRoutes">重试</el-button></div>
        <div v-else-if="routes.length === 0" class="mini-state">暂无路由策略</div>
        <div v-else class="route-list">
          <div v-for="r in activeRoutes" :key="r.id" class="route-card">
            <div class="route-card-head">
              <span class="route-name">{{ r.name }}</span>
              <el-button v-if="canConfig" link size="small" @click="onRouteStatus(r)">
                <span class="status-tag" :class="r.status === 1 ? 'st-on' : 'st-off'">{{ r.status === 1 ? '生效' : '停用' }}</span>
              </el-button>
              <span v-else class="status-tag" :class="r.status === 1 ? 'st-on' : 'st-off'">{{ r.status === 1 ? '生效' : '停用' }}</span>
            </div>
            <div class="route-line"><span class="route-key">When</span><span class="mono">{{ r.triggerCondition || '无条件' }}</span></div>
            <div class="route-line"><span class="route-key">Then</span><span>{{ r.channelName || r.channelId || '按默认通道顺序' }} <small>P{{ r.priority ?? 10 }}</small></span></div>
            <div v-if="canConfig" class="route-actions">
              <el-button link type="primary" size="small" @click="openRouteDialog(r)">编辑策略</el-button>
            </div>
          </div>
          <div v-if="activeRoutes.length < routes.length" class="mini-state">
            另有 {{ routes.length - activeRoutes.length }} 条已停用策略
            <el-button link type="primary" size="small" @click="showAllRoutes = !showAllRoutes">{{ showAllRoutes ? '收起' : '查看' }}</el-button>
          </div>
        </div>
      </section>

      <section class="paper-card panel" v-if="canLogView">
        <div class="panel-head">
          <div>
            <h3>渠道日志 · 近 24 小时</h3>
            <small>路由切换 / 响应超时 / 延迟告警 / 支付回调</small>
          </div>
          <el-button link type="primary" size="small" @click="openAllLogs">查看全部</el-button>
        </div>
        <div v-if="logsLoading && !logsLoaded" class="mini-state">加载中…</div>
        <div v-else-if="logsError" class="mini-state err-text">加载失败：{{ logsError }} <el-button link type="primary" @click="reloadLogs">重试</el-button></div>
        <div v-else-if="logs.list.length === 0" class="mini-state">近 24 小时暂无日志</div>
        <div v-else class="log-list">
          <div v-for="l in logs.list.slice(0, 8)" :key="l.id" class="log-row">
            <span class="log-badge" :class="logLevelClass(l.level)">{{ l.channelName || '全局' }}</span>
            <div class="log-body">
              <div class="log-content" :title="l.content || ''">{{ l.content }}</div>
              <span class="log-time mono">{{ l.createdAt }}</span>
            </div>
            <span class="status-tag" :class="logLevelClass(l.level)">{{ l.level }}</span>
          </div>
        </div>
      </section>
    </div>

    <!-- 渠道配置弹窗 -->
    <el-dialog v-model="channelDialogVisible" :title="editingChannel ? '配置渠道' : '新增渠道'" width="540px">
      <el-form label-width="96px" size="small">
        <el-form-item label="渠道编码" required>
          <el-input v-model="channelForm.code" :disabled="!!editingChannel" placeholder="如 CH_UNIONPAY（2-32 位字母/数字/下划线）" />
        </el-form-item>
        <el-form-item label="渠道名称" required>
          <el-input v-model="channelForm.name" placeholder="如 银联商务" />
        </el-form-item>
        <el-form-item label="商户号">
          <el-input v-model="channelForm.merchantNo" :placeholder="editingChannel ? `已配置（${editingChannel.merchantNo || '未设置'}），留空表示不修改` : '开通后填写真实商户号'" />
          <div v-if="editingChannel && !canFee" class="form-hint">修改商户号需 channel:fee:edit 独立授权</div>
        </el-form-item>
        <el-form-item label="支持方式" required>
          <el-checkbox-group v-model="channelForm.supportedMethods">
            <el-checkbox v-for="m in SUPPORTED_METHODS" :key="m" :label="m" size="small" border>{{ m }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="费率(%)">
          <el-input v-model="channelForm.feePercentInput" placeholder="如 0.38（万分比存储）" style="width: 180px" />
          <div v-if="editingChannel && !canFee" class="form-hint">修改费率需 channel:fee:edit 独立授权</div>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="channelForm.status" style="width: 150px">
            <el-option label="启用" value="ENABLED" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="默认渠道">
          <el-switch v-model="channelForm.isDefault" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="channelDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingChannel" @click="saveChannel">保存</el-button>
      </template>
    </el-dialog>

    <!-- 路由策略弹窗 -->
    <el-dialog v-model="routeDialogVisible" :title="editingRoute ? '编辑路由策略' : '新增路由策略'" width="540px">
      <el-form label-width="96px" size="small">
        <el-form-item label="规则名称" required>
          <el-input v-model="routeForm.name" placeholder="如 小额默认路由" />
        </el-form-item>
        <el-form-item label="When 条件">
          <el-input v-model="routeForm.triggerCondition" placeholder="留空为无条件；如 amount < 500000 AND method = alipay_qr" />
          <div class="form-hint">支持 amount（分）、method、terminal、hour、b2b、fail_rate 与 AND / OR / between</div>
        </el-form-item>
        <el-form-item label="Then 渠道">
          <el-select v-model="routeForm.channelId" clearable placeholder="首选渠道（可留空按通道顺序）" style="width: 100%">
            <el-option v-for="c in allChannels" :key="c.id" :label="`${c.name}（${c.code}）`" :value="c.id" />
          </el-select>
          <div class="form-hint">未开通真实网关的通道会自动按通道顺序切换并写入渠道日志</div>
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="routeForm.priority" :min="0" :max="9999" />
          <span class="form-hint inline">数值越小越先匹配</span>
        </el-form-item>
        <el-form-item label="生效状态">
          <el-select v-model="routeForm.status" style="width: 150px">
            <el-option label="生效" :value="1" />
            <el-option label="停用" :value="0" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="routeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingRoute" @click="saveRoute">保存</el-button>
      </template>
    </el-dialog>

    <!-- 渠道详情弹窗 -->
    <el-dialog v-model="detailVisible" :title="detail?.channel.name || '渠道详情'" width="540px">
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

    <!-- 全部日志弹窗 -->
    <el-dialog v-model="allLogsVisible" title="渠道日志 · 全部" width="820px" @close="onAllLogsClose">
      <div class="filter-bar paper-card">
        <el-select v-model="logQuery.channelId" placeholder="渠道" clearable filterable style="width: 190px" @change="reloadLogs">
          <el-option v-for="c in allChannels" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
        <el-select v-model="logQuery.level" placeholder="级别" clearable style="width: 120px" @change="reloadLogs">
          <el-option label="INFO" value="INFO" />
          <el-option label="WARN" value="WARN" />
          <el-option label="ERROR" value="ERROR" />
        </el-select>
        <el-button type="primary" class="filter-btn" @click="reloadLogs">查询</el-button>
      </div>
      <el-table :data="logs.list" stripe border size="small" max-height="460">
        <el-table-column prop="channelName" label="渠道" width="130">
          <template #default="{ row }"><span class="channel-name">{{ row.channelName || '全局' }}</span></template>
        </el-table-column>
        <el-table-column label="级别" width="85">
          <template #default="{ row }"><span class="status-tag" :class="logLevelClass(row.level)">{{ row.level }}</span></template>
        </el-table-column>
        <el-table-column prop="content" label="事件" min-width="300" />
        <el-table-column prop="createdAt" label="时间" width="165" />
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
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, defineComponent, h, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { errorMessage } from '@/composables/useMessage'
import { can } from '@/api/auth'
import {
  listChannels, getChannelDetail, listRouteRules, listChannelLogs, getChannelMetrics,
  createChannel, updateChannel, setChannelStatus, setDefaultChannel,
  createRouteRule, updateRouteRule, setRouteRuleStatus, feePercent, SUPPORTED_METHODS, alipaySelfCheck,
  type AlipaySelfCheckVo,
  type ChannelVo, type ChannelDetailVo, type RouteRuleVo, type ChannelLogVo,
  type ChannelOverviewVo, type ChannelMetricVo, type ChannelQuery, type ChannelLogQuery,
} from '@/api/adminChannel'

// 动态趋势小图（近 60 分钟真实埋点成功数）：密集平滑折线 + 面积渐变 + 右侧渐隐，数据变化时才重播动画
const Sparkline = defineComponent({
  name: 'ChannelSparkline',
  props: {
    points: { type: Array as () => number[], required: true },
    alert: { type: Boolean, default: false },
    disabled: { type: Boolean, default: false },
  },
  setup(props) {
    return () => {
      const pts = props.points ?? []
      const max = Math.max(1, ...pts)
      const x = (i: number) => (pts.length <= 1 ? 0 : (i * 140) / (pts.length - 1))
      const y = (v: number) => 30 - (v / max) * 26
      const coords = pts.map((v, i) => [x(i), y(v)] as const)
      let line = 'M0,30 L140,30'
      if (coords.length === 1) line = `M${coords[0][0].toFixed(1)},${coords[0][1].toFixed(1)}`
      else if (coords.length > 1) {
        line = `M${coords[0][0].toFixed(1)},${coords[0][1].toFixed(1)}`
        for (let i = 1; i < coords.length - 1; i++) {
          const mx = (coords[i][0] + coords[i + 1][0]) / 2
          const my = (coords[i][1] + coords[i + 1][1]) / 2
          line += ` Q${coords[i][0].toFixed(1)},${coords[i][1].toFixed(1)} ${mx.toFixed(1)},${my.toFixed(1)}`
        }
        const last = coords[coords.length - 1]
        line += ` L${last[0].toFixed(1)},${last[1].toFixed(1)}`
      }
      const area = coords.length
        ? `${line} L${coords[coords.length - 1][0].toFixed(1)},34 L${coords[0][0].toFixed(1)},34 Z`
        : ''
      const variant = props.alert ? 'alert' : props.disabled ? 'off' : 'online'
      const color = variant === 'alert' ? '#c08a2e' : variant === 'off' ? '#9a958b' : '#3f8f78'
      const key = pts.join(',')
      const total = pts.reduce((a, b) => a + b, 0)
      const tip = `近 60 分钟真实成功 ${total} 笔，最新 1 分钟 ${pts[pts.length - 1] ?? 0} 笔`
      return h('svg', {
        viewBox: '0 0 140 34', width: 140, height: 34, class: 'sparkline',
        role: 'img', 'aria-label': tip,
      }, [
        h('defs', [
          h('linearGradient', { id: 'sp-area-' + variant, x1: '0', y1: '0', x2: '0', y2: '1' }, [
            h('stop', { offset: '0%', 'stop-color': color, 'stop-opacity': '0.26' }),
            h('stop', { offset: '100%', 'stop-color': color, 'stop-opacity': '0' }),
          ]),
          h('linearGradient', { id: 'sp-fade-grad', x1: '0', y1: '0', x2: '1', y2: '0' }, [
            h('stop', { offset: '0%', 'stop-color': '#fff', 'stop-opacity': '1' }),
            h('stop', { offset: '72%', 'stop-color': '#fff', 'stop-opacity': '1' }),
            h('stop', { offset: '100%', 'stop-color': '#fff', 'stop-opacity': '0' }),
          ]),
          h('mask', { id: 'sp-fade-mask' }, [
            h('rect', { x: 0, y: 0, width: 140, height: 34, fill: 'url(#sp-fade-grad)' }),
          ]),
        ]),
        h('title', tip),
        h('g', { mask: 'url(#sp-fade-mask)' }, [
          area ? h('path', { key: 'a-' + key, d: area, fill: `url(#sp-area-${variant})`, class: 'sp-area' }) : null,
          h('path', {
            key: 'l-' + key,
            d: line,
            pathLength: 100,
            fill: 'none',
            stroke: color,
            'stroke-width': 1.5,
            'stroke-linecap': 'round',
            'stroke-linejoin': 'round',
            class: 'sp-line',
          }),
        ]),
      ])
    }
  },
})

const canView = computed(() => can('channel:view'))
const canConfig = computed(() => can('channel:route:edit'))
const selfChecking = ref(false)
const selfCheckResult = ref<AlipaySelfCheckVo | null>(null)
async function runSelfCheck() {
  selfChecking.value = true
  try {
    selfCheckResult.value = await alipaySelfCheck()
    ElMessage.success(selfCheckResult.value.signatureVerified ? '支付宝网关自检通过' : '支付宝网关自检未通过，请查看结果')
  } catch (e: any) {
    errorMessage(e, '自检失败')
  } finally {
    selfChecking.value = false
  }
}
const canFee = computed(() => can('channel:fee:edit'))
const canRouteView = computed(() => can('channel:route:view'))
const canLogView = computed(() => can('channel:log:view'))

type ChannelRow = ChannelVo & {
  tps: number
  successRate: number | null
  avgResponseMs: number | null
  trend: number[]
  state: 'ONLINE' | 'ALERT' | 'DISABLED'
}

const channels = reactive<{ list: ChannelVo[]; total: number }>({ list: [], total: 0 })
const channelQuery = reactive<ChannelQuery>({ keyword: '', status: undefined, page: 1, pageSize: 20 })
const loading = ref(false)
const loaded = ref(false)
const error = ref('')
const allChannels = ref<ChannelVo[]>([])
const overview = ref<ChannelOverviewVo | null>(null)
let channelReqSeq = 0

async function loadAllChannels() {
  try {
    const res = await listChannels({ page: 1, pageSize: 200 })
    allChannels.value = res.list
  } catch {
    allChannels.value = []
  }
}
async function loadMetrics() {
  try { overview.value = await getChannelMetrics() }
  catch { /* 单次拉取失败保留上次真实指标，不把趋势误清零 */ }
}
async function loadChannels() {
  const seq = ++channelReqSeq
  loading.value = true
  error.value = ''
  try {
    const res = await listChannels({ ...channelQuery })
    if (seq !== channelReqSeq) return
    channels.list = res.list
    channels.total = res.total
    loaded.value = true
  } catch (e: any) {
    if (seq === channelReqSeq) error.value = e?.message || '加载失败'
  } finally {
    if (seq === channelReqSeq) loading.value = false
  }
}
function onChannelPageChange(page: number) { channelQuery.page = page; loadChannels() }
function onChannelSizeChange(size: number) { channelQuery.pageSize = size; channelQuery.page = 1; loadChannels() }
function reloadChannels() { channelQuery.page = 1; loadChannels() }
function resetChannelQuery() { channelQuery.keyword = ''; channelQuery.status = undefined; reloadChannels() }

const channelRows = computed<ChannelRow[]>(() => channels.list.map((c) => {
  const m: ChannelMetricVo | undefined = overview.value?.channels.find((x) => x.channelId === c.id)
  return {
    ...c,
    tps: m?.tps ?? 0,
    successRate: m?.successRate ?? null,
    avgResponseMs: m?.avgResponseMs ?? null,
    trend: m?.trend ?? [],
    state: m?.status ?? (c.status === 'ENABLED' ? 'ONLINE' : 'DISABLED'),
  }
}))

function methodList(s: string | null): string[] {
  return (s || '').split(',').map((x) => x.trim()).filter(Boolean)
}
function fmtRate(v: number | null | undefined): string { return v == null ? '—' : v.toFixed(2) + '%' }
function fmtMs(v: number | null | undefined): string { return v == null ? '—' : v + ' ms' }
function stateText(s: ChannelRow['state']): string {
  return s === 'ALERT' ? '延迟告警' : s === 'DISABLED' ? '已停用' : '在线'
}
function stateClass(s: ChannelRow['state']): string {
  return s === 'ALERT' ? 'st-warn' : s === 'DISABLED' ? 'st-off' : 'st-on'
}
function logLevelClass(level: string): string {
  return level === 'ERROR' ? 'st-err' : level === 'WARN' ? 'st-warn' : 'st-on'
}

async function reloadAll() {
  await Promise.all([loadChannels(), loadAllChannels(), loadMetrics(), loadRoutes(), reloadLogs()])
}

// ---- 渠道写操作 ----
const channelDialogVisible = ref(false)
const editingChannel = ref<ChannelVo | null>(null)
const savingChannel = ref(false)
const channelForm = reactive({
  code: '', name: '', merchantNo: '', supportedMethods: [] as string[],
  feePercentInput: '', status: 'ENABLED', isDefault: false,
})
function openChannelDialog(row?: ChannelVo) {
  editingChannel.value = row ?? null
  channelForm.code = row?.code ?? ''
  channelForm.name = row?.name ?? ''
  channelForm.merchantNo = '' // 编辑时后端只返回脱敏值，留空表示不修改商户号
  channelForm.supportedMethods = methodList(row?.supportedMethods ?? null)
  channelForm.feePercentInput = row?.feeRate != null ? (row.feeRate / 100).toFixed(2) : '0.00'
  channelForm.status = row?.status ?? 'ENABLED'
  channelForm.isDefault = row?.isDefault ?? false
  channelDialogVisible.value = true
}
async function saveChannel() {
  if (!channelForm.name.trim()) return ElMessage.warning('请填写渠道名称')
  if (!editingChannel && !channelForm.code.trim()) return ElMessage.warning('请填写渠道编码')
  if (channelForm.supportedMethods.length === 0) return ElMessage.warning('请至少选择一种支持方式')
  const feePct = Number(channelForm.feePercentInput || '0')
  if (Number.isNaN(feePct) || feePct < 0 || feePct > 100) return ElMessage.warning('费率须在 0~100% 之间')
  const req = {
    code: channelForm.code.trim().toUpperCase(),
    name: channelForm.name.trim(),
    merchantNo: channelForm.merchantNo.trim() || null,
    supportedMethods: channelForm.supportedMethods,
    feeRate: Math.round(feePct * 100),
    status: channelForm.status,
    isDefault: channelForm.isDefault,
  }
  savingChannel.value = true
  try {
    if (editingChannel.value) await updateChannel(editingChannel.value.id, req)
    else await createChannel(req)
    ElMessage.success('渠道已保存')
    channelDialogVisible.value = false
    await reloadAll()
  } catch (e: any) {
    errorMessage(e, '保存失败')
  } finally {
    savingChannel.value = false
  }
}
async function onChannelCommand(cmd: string, row: ChannelVo) {
  try {
    if (cmd === 'toggle') {
      await setChannelStatus(row.id, row.status === 'ENABLED' ? 'DISABLED' : 'ENABLED')
      ElMessage.success('渠道状态已更新')
    } else if (cmd === 'default') {
      await setDefaultChannel(row.id)
      ElMessage.success('已设为默认渠道')
    } else if (cmd === 'detail') {
      await openDetail(row)
      return
    }
    await reloadAll()
  } catch (e: any) {
    errorMessage(e, '操作失败')
  }
}

// ---- 路由策略 ----
const routes = ref<RouteRuleVo[]>([])
const routesLoading = ref(false)
const routesError = ref('')
const showAllRoutes = ref(false)
const activeRoutes = computed(() => showAllRoutes.value ? routes.value : routes.value.filter((r) => r.status === 1))
async function loadRoutes() {
  if (!canRouteView.value) return
  routesLoading.value = true
  routesError.value = ''
  try { routes.value = await listRouteRules() }
  catch (e: any) { routesError.value = e?.message || '加载失败' }
  finally { routesLoading.value = false }
}
const routeDialogVisible = ref(false)
const editingRoute = ref<RouteRuleVo | null>(null)
const savingRoute = ref(false)
const routeForm = reactive({ name: '', triggerCondition: '', channelId: null as string | null, priority: 10, status: 1 })
function openRouteDialog(row?: RouteRuleVo) {
  editingRoute.value = row ?? null
  routeForm.name = row?.name ?? ''
  routeForm.triggerCondition = row?.triggerCondition ?? ''
  routeForm.channelId = row?.channelId ?? null
  routeForm.priority = row?.priority ?? 10
  routeForm.status = row?.status ?? 1
  routeDialogVisible.value = true
}
async function saveRoute() {
  if (!routeForm.name.trim()) return ElMessage.warning('请填写规则名称')
  savingRoute.value = true
  try {
    const req = {
      name: routeForm.name.trim(),
      triggerCondition: routeForm.triggerCondition.trim() || null,
      channelId: routeForm.channelId || null,
      priority: routeForm.priority,
      status: routeForm.status,
    }
    if (editingRoute.value) await updateRouteRule(editingRoute.value.id, req)
    else await createRouteRule(req)
    ElMessage.success('策略已保存，只对新订单生效')
    routeDialogVisible.value = false
    await loadRoutes()
  } catch (e: any) {
    errorMessage(e, '保存失败')
  } finally {
    savingRoute.value = false
  }
}
async function onRouteStatus(r: RouteRuleVo) {
  try {
    await setRouteRuleStatus(r.id, r.status === 1 ? 0 : 1)
    await loadRoutes()
    ElMessage.success('策略状态已更新')
  } catch (e: any) {
    errorMessage(e, '操作失败')
  }
}

// ---- 渠道日志 ----
const logs = reactive<{ list: ChannelLogVo[]; total: number }>({ list: [], total: 0 })
const logQuery = reactive<ChannelLogQuery>({ channelId: undefined, level: undefined, hours: 24, page: 1, pageSize: 20 })
const logsLoading = ref(false)
const logsLoaded = ref(false)
const logsError = ref('')
const allLogsVisible = ref(false)
let logReqSeq = 0
async function loadLogs() {
  if (!canLogView.value) return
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
function openAllLogs() {
  logQuery.hours = 0
  allLogsVisible.value = true
  reloadLogs()
}
function onAllLogsClose() {
  logQuery.hours = 24
  reloadLogs()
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
  try { detail.value = await getChannelDetail(row.id) }
  catch (e: any) { detailError.value = e?.message || '加载失败' }
  finally { detailLoading.value = false }
}
function retryDetail() { if (detailRow) openDetail(detailRow) }

// 真实指标与日志 10 秒自动刷新：只有后端分钟数据变化才触发趋势动画重播
const liveRefreshing = ref(false)
let liveTimer: number | undefined
async function liveRefresh() {
  if (liveRefreshing.value) return
  liveRefreshing.value = true
  try { await Promise.all([loadMetrics(), loadLogs()]) }
  finally { liveRefreshing.value = false }
}

onMounted(() => {
  reloadAll()
  liveTimer = window.setInterval(liveRefresh, 10_000)
})
onUnmounted(() => { if (liveTimer !== undefined) window.clearInterval(liveTimer) })
</script>

<style scoped>
.channel-view { display: flex; flex-direction: column; gap: 18px; }
.eyebrow { display: inline-block; font-size: 11px; letter-spacing: 1px; color: var(--ink-faint); margin-bottom: 6px; }
h2 { font-family: var(--font-serif); font-size: 22px; font-weight: 500; margin: 0 0 4px; }
.page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; }
.page-head p { margin: 0; font-size: 12px; color: var(--ink-soft); }
.head-btn { flex: 0 0 auto; }
.head-actions { display: flex; gap: 8px; flex: 0 0 auto; }
.self-check-bar { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; padding: 10px 14px;
  margin-bottom: 14px; font-size: 12px; border-left: 3px solid var(--cinnabar); }
.self-check-bar.ok { border-left-color: var(--success); }
.self-check-bar .sc-msg { color: var(--ink-soft); }
.self-check-bar .sc-trace { margin-left: auto; font-family: monospace; color: var(--ink-soft); }

.metric-row { display: grid; grid-template-columns: repeat(4, 1fr); gap: 0; border: 1px solid var(--line); border-radius: 4px; overflow: hidden; }
.metric { border: none; border-right: 1px solid var(--line); border-radius: 0; padding: 14px 18px; display: flex; flex-direction: column; gap: 6px; }
.metric:last-child { border-right: none; }
.metric-label { font-size: 11px; color: var(--ink-faint); }
.metric-value { font-family: var(--font-serif); font-size: 22px; color: var(--ink); font-variant-numeric: tabular-nums; }

.filter-bar { padding: 12px 14px; display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
.filter-btn { width: 84px; flex: 0 0 auto; margin: 0; }
.table-card { padding: 12px; }
.pager { display: flex; justify-content: flex-end; padding-top: 12px; }
.channel-name { font-weight: 600; margin-right: 6px; }
.tag-default { font-size: 10px; color: var(--cinnabar); border: 1px solid var(--cinnabar); border-radius: 2px; padding: 1px 5px; }
.method-tag { margin: 1px 3px 1px 0; font-size: 10px; }
.mono { font-family: ui-monospace, 'SFMono-Regular', Menlo, monospace; font-size: 12px; color: var(--ink-soft); }
.status-tag { font-size: 11px; padding: 2px 8px; border-radius: 10px; border: 1px solid var(--line); white-space: nowrap; }
.st-on { color: #3f8f78; background: #e2f0e9; border-color: #3f8f78; }
.st-off { color: var(--ink-faint); background: var(--paper-deep); }
.st-warn { color: #a5741f; background: #faf0d8; border-color: #c08a2e; }
.st-err { color: var(--cinnabar); background: var(--cinnabar-soft, #f7e6e2); border-color: var(--cinnabar); }
.more-btn { margin-left: 4px; }
.sparkline { display: block; }
@keyframes sp-draw { from { stroke-dashoffset: 100; } to { stroke-dashoffset: 0; } }
@keyframes sp-fade { from { opacity: 0; } to { opacity: 1; } }
@keyframes live-blink { 0%, 100% { opacity: 1; } 50% { opacity: 0.28; } }
.sp-line { stroke-dasharray: 100; stroke-dashoffset: 100; animation: sp-draw 1.25s cubic-bezier(.22,.61,.36,1) forwards; }
.sp-area { animation: sp-fade 1.35s ease-out forwards; }
.live-badge {
  display: inline-flex; align-items: center; gap: 5px; margin-left: 8px; padding: 1px 8px;
  border: 1px solid #cfe3d9; border-radius: 10px; background: #f2f8f5;
  color: #3f8f78; font-size: 11px; cursor: pointer; vertical-align: middle;
  transition: background .2s, opacity .2s;
}
.live-badge:hover { background: #e5f1eb; }
.live-badge.busy { opacity: .7; }
.live-dot { width: 6px; height: 6px; border-radius: 50%; background: #3f8f78; animation: live-blink 1.8s ease-in-out infinite; }
@media (prefers-reduced-motion: reduce) {
  .sp-line, .sp-area, .live-dot { animation: none; }
  .sp-line { stroke-dashoffset: 0; }
}

.loading-state, .empty-state, .err-state, .mini-state { padding: 24px; text-align: center; color: var(--ink-soft); font-size: 13px; }
.mini-state { padding: 18px 8px; }
.err-text { color: var(--cinnabar); }
.empty-mark { font-size: 30px; color: var(--line-strong); margin-bottom: 8px; }
.empty-state p { margin: 0 0 6px; font-size: 14px; }
.empty-state small { color: var(--ink-faint); font-size: 11px; }

/* minmax(0,1fr) + min-width:0：防止长日志 nowrap 文本撑开右栏、把左栏挤成竖排 */
.bottom-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 18px; align-items: start; }
.bottom-grid > .panel { min-width: 0; }
.panel { padding: 14px 16px; }
.panel-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; border-bottom: 1px solid var(--line); padding-bottom: 10px; margin-bottom: 10px; }
.panel-head h3 { font-family: var(--font-serif); font-size: 15px; font-weight: 500; margin: 0 0 3px; }
.panel-head small { font-size: 11px; color: var(--ink-faint); }
.route-list, .log-list { display: flex; flex-direction: column; gap: 10px; }
.route-card { border: 1px solid var(--line); border-radius: 4px; padding: 10px 12px; background: var(--paper-deep, transparent); }
.route-card-head { display: flex; align-items: center; gap: 10px; margin-bottom: 6px; }
.route-name { font-weight: 600; font-size: 13px; flex: 1; }
.route-line { display: flex; gap: 10px; font-size: 12px; padding: 2px 0; align-items: baseline; }
.route-key { min-width: 40px; color: var(--ink-faint); font-size: 11px; }
.route-line small { color: var(--ink-faint); }
.route-actions { margin-top: 4px; text-align: right; }
.log-row { display: flex; gap: 10px; align-items: flex-start; padding: 6px 0; border-bottom: 1px dashed var(--line); min-width: 0; }
.log-badge { font-size: 10px; padding: 2px 6px; border-radius: 3px; background: var(--paper-deep); border: 1px solid var(--line); white-space: nowrap; color: var(--ink-soft); }
.log-body { flex: 1; min-width: 0; }
.log-content { font-size: 12px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.log-time { font-size: 10px; color: var(--ink-faint); }

.detail-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px 20px; }
.detail-grid > div { display: flex; flex-direction: column; gap: 4px; font-size: 13px; }
.detail-label { font-size: 11px; color: var(--ink-faint); }
.detail-routes { margin-top: 18px; border-top: 1px solid var(--line); padding-top: 12px; }
h4 { font-family: var(--font-serif); font-size: 14px; font-weight: 500; margin: 0 0 10px; }
.route-brief { display: flex; align-items: center; gap: 10px; padding: 6px 0; border-bottom: 1px dashed var(--line); font-size: 12px; }
.route-cond { flex: 1; }
.route-priority { color: var(--cinnabar); }
.hint, .form-hint { font-size: 11px; color: var(--ink-faint); line-height: 1.5; }
.form-hint.inline { margin-left: 10px; }

@media (max-width: 1100px) { .bottom-grid { grid-template-columns: minmax(0, 1fr); } }
@media (max-width: 760px) {
  .metric-row { grid-template-columns: repeat(2, 1fr); }
  .metric:nth-child(2) { border-right: none; }
}
</style>
