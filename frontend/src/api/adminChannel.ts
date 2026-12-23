/**
 * 渠道中心（03·后台）接口封装 —— 真实渠道配置、路由策略与监控指标。
 * 对应后端 AdminChannelController：/api/v1/admin/channels|route-rules|channel-logs|channel-metrics。
 * feeRate 为万分比整数，由前端格式化为百分比展示。
 */
import { http } from './http'

export interface ChannelVo {
  id: string
  code: string
  name: string
  merchantNo: string | null
  feeRate: number | null
  supportedMethods: string | null
  status: string
  isDefault: boolean
  createdAt: string | null
}

export interface RouteRuleBriefVo {
  id: string
  name: string
  triggerCondition: string | null
  priority: number | null
  status: number | null
}

export interface ChannelDetailVo {
  channel: ChannelVo
  routes: RouteRuleBriefVo[]
}

export interface RouteRuleVo {
  id: string
  name: string
  triggerCondition: string | null
  channelId: string | null
  channelName: string | null
  priority: number | null
  status: number | null
  createdAt: string | null
}

export interface ChannelLogVo {
  id: string
  channelId: string | null
  channelName: string | null
  level: string
  content: string | null
  createdAt: string | null
}

export interface PageVo<T> {
  list: T[]
  total: number
}

export interface ChannelQuery {
  keyword?: string
  status?: string
  page?: number
  pageSize?: number
}

export interface ChannelLogQuery {
  channelId?: string
  level?: string
  hours?: number
  page?: number
  pageSize?: number
}

export interface ChannelWriteReq {
  code: string
  name: string
  merchantNo?: string | null
  supportedMethods: string[]
  feeRate?: number | null
  status?: string
  isDefault?: boolean
}

export interface RouteRuleWriteReq {
  name: string
  triggerCondition?: string | null
  channelId?: string | null
  priority?: number | null
  status?: number | null
}

export interface RoutePreviewReq {
  amountFen?: number
  payMethod?: string
  terminal?: string
}

export interface RoutePreviewVo {
  ruleId: string | null
  ruleName: string
  primaryChannelId: string
  sequence: string[]
  condition: string | null
}

export interface ChannelMetricVo {
  channelId: string
  channelName: string
  tps: number
  successRate: number | null
  avgResponseMs: number | null
  trend: number[]
  status: 'ONLINE' | 'ALERT' | 'DISABLED'
  maxResponseMs: number
}

export interface ChannelOverviewVo {
  todaySuccessRate: number | null
  avgResponseMs: number | null
  failoverCount: number
  channels: ChannelMetricVo[]
}

/** 支付方式可选项（与后端 AdminChannelService.METHODS 对齐） */
export const SUPPORTED_METHODS = [
  'JSAPI', 'SCAN', 'F2F', 'MAIN_SCAN', 'CARD', 'TRANSFER', 'BALANCE', 'MINIAPP', 'APP',
]

function qsOf(params: object): string {
  const params2 = new URLSearchParams()
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') params2.append(k, String(v))
  })
  const s = params2.toString()
  return s ? '?' + s : ''
}

/** 写操作幂等键 */
function idemKey(): string {
  return typeof crypto !== 'undefined' && crypto.randomUUID
    ? crypto.randomUUID()
    : `CH-${Date.now()}-${Math.random().toString(36).slice(2)}`
}

/** 渠道列表 */
export function listChannels(query: ChannelQuery): Promise<PageVo<ChannelVo>> {
  return http<PageVo<ChannelVo>>(`/admin/channels${qsOf(query)}`)
}

/** 渠道详情（含按权限裁剪的关联路由概要） */
export function getChannelDetail(id: string): Promise<ChannelDetailVo> {
  return http<ChannelDetailVo>(`/admin/channels/${encodeURIComponent(id)}`)
}

/** 某渠道的路由规则 */
export function getChannelRoutes(id: string): Promise<RouteRuleVo[]> {
  return http<RouteRuleVo[]>(`/admin/channels/${encodeURIComponent(id)}/routes`)
}

/** 全部路由规则（含渠道名称） */
export function listRouteRules(): Promise<RouteRuleVo[]> {
  return http<RouteRuleVo[]>('/admin/route-rules')
}

/** 渠道日志（hours=0 表示全部历史） */
export function listChannelLogs(query: ChannelLogQuery): Promise<PageVo<ChannelLogVo>> {
  return http<PageVo<ChannelLogVo>>(`/admin/channel-logs${qsOf(query)}`)
}

/** 真实网关埋点指标 */
export function getChannelMetrics(): Promise<ChannelOverviewVo> {
  return http<ChannelOverviewVo>('/admin/channel-metrics')
}

/** 路由预览（当前规则下命中条件与通道顺序） */
export function previewRoute(query: RoutePreviewReq): Promise<RoutePreviewVo> {
  return http<RoutePreviewVo>(`/admin/route-rules/preview${qsOf(query)}`)
}

/** 新增渠道 */
export function createChannel(req: ChannelWriteReq): Promise<ChannelVo> {
  return http<ChannelVo>('/admin/channels', {
    method: 'POST', body: req, headers: { 'Idempotency-Key': idemKey() },
  })
}

/** 编辑渠道 */
export function updateChannel(id: string, req: ChannelWriteReq): Promise<ChannelVo> {
  return http<ChannelVo>(`/admin/channels/${encodeURIComponent(id)}`, {
    method: 'PUT', body: req, headers: { 'Idempotency-Key': idemKey() },
  })
}

/** 启用 / 停用渠道 */
export function setChannelStatus(id: string, status: 'ENABLED' | 'DISABLED'): Promise<ChannelVo> {
  return http<ChannelVo>(`/admin/channels/${encodeURIComponent(id)}/status`, {
    method: 'POST', body: { status }, headers: { 'Idempotency-Key': idemKey() },
  })
}

/** 指定默认渠道 */
export function setDefaultChannel(id: string): Promise<ChannelVo> {
  return http<ChannelVo>(`/admin/channels/${encodeURIComponent(id)}/default`, {
    method: 'POST', headers: { 'Idempotency-Key': idemKey() },
  })
}

/** 新增路由规则 */
export function createRouteRule(req: RouteRuleWriteReq): Promise<RouteRuleVo> {
  return http<RouteRuleVo>('/admin/route-rules', {
    method: 'POST', body: req, headers: { 'Idempotency-Key': idemKey() },
  })
}

/** 编辑路由规则 */
export function updateRouteRule(id: string, req: RouteRuleWriteReq): Promise<RouteRuleVo> {
  return http<RouteRuleVo>(`/admin/route-rules/${encodeURIComponent(id)}`, {
    method: 'PUT', body: req, headers: { 'Idempotency-Key': idemKey() },
  })
}

/** 启用 / 停用路由规则 */
export function setRouteRuleStatus(id: string, status: 0 | 1): Promise<RouteRuleVo> {
  return http<RouteRuleVo>(`/admin/route-rules/${encodeURIComponent(id)}/status`, {
    method: 'POST', body: { status }, headers: { 'Idempotency-Key': idemKey() },
  })
}

/** F04 支付宝网关自检结果（绝不回显私钥） */
export interface AlipaySelfCheckVo {
  configReady: boolean
  gatewayReachable: boolean
  signatureVerified: boolean
  responseMs: number
  appIdMasked: string
  gatewayHost: string
  message: string
  traceId: string | null
}

/** 支付宝网关连通性自检（不回显私钥、无资金动作） */
export function alipaySelfCheck(): Promise<AlipaySelfCheckVo> {
  return http<AlipaySelfCheckVo>('/admin/channels/alipay/self-check')
}

/** 万分比 → 百分比字符串：38 → 0.38% */
export function feePercent(feeRate: number | null | undefined): string {
  if (feeRate == null) return '—'
  return (feeRate / 100).toFixed(2) + '%'
}
