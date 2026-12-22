/**
 * 渠道中心（03·后台只读）接口封装 —— 组员B / 模块03。
 * 对应后端 AdminChannelController：/api/v1/admin/channels|route-rules|channel-logs。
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
  page?: number
  pageSize?: number
}

function qsOf(params: object): string {
  const params2 = new URLSearchParams()
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') params2.append(k, String(v))
  })
  const s = params2.toString()
  return s ? '?' + s : ''
}

/** 渠道列表 */
export function listChannels(query: ChannelQuery): Promise<PageVo<ChannelVo>> {
  return http<PageVo<ChannelVo>>(`/admin/channels${qsOf(query)}`)
}

/** 渠道详情（含关联路由概要） */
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

/** 渠道日志 */
export function listChannelLogs(query: ChannelLogQuery): Promise<PageVo<ChannelLogVo>> {
  return http<PageVo<ChannelLogVo>>(`/admin/channel-logs${qsOf(query)}`)
}

/** 万分比 → 百分比字符串：38 → 0.38% */
export function feePercent(feeRate: number | null | undefined): string {
  if (feeRate == null) return '—'
  return (feeRate / 100).toFixed(2) + '%'
}
