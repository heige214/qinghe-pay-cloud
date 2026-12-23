/**
 * 管理后台 · 10 风控预警接口封装。
 * 对应后端 AdminRiskController：/api/v1/admin/risk-rules|risk-alerts|risk-lists。
 * 时间字符串统一 yyyy-MM-dd HH:mm:ss。
 */
import { http } from './http'

export interface AdminRiskPage<T> {
  list: T[]
  total: number
  page: number
  pageSize: number
}

export type RiskAlertLevel = 'WARN' | 'ERROR' | 'CRITICAL'
export type RiskHandleStatus = 'PENDING' | 'HANDLED' | 'IGNORED'
export type RiskListType = 'BLACK' | 'WHITE'
export type RiskObjectType = 'MEMBER' | 'USER' | 'PHONE' | 'DEVICE'

export interface RiskRuleItem {
  id: string
  name: string
  scenario: string
  conditionThreshold: string
  alertLevel: RiskAlertLevel | string
  /** 1 启用 / 0 停用 */
  status: number
  createdAt?: string | null
}

export interface RiskRulePayload {
  name: string
  scenario: string
  conditionThreshold: string
  alertLevel: RiskAlertLevel | string
  status?: number
}

export interface RiskAlertItem {
  id: string
  ruleId?: string | null
  ruleName?: string | null
  level: RiskAlertLevel | string
  targetType?: string | null
  targetId?: string | null
  orderId?: string | null
  handleStatus: RiskHandleStatus | string
  handledBy?: string | null
  handledByName?: string | null
  handledAt?: string | null
  detail?: string | null
  createdAt?: string | null
}

export interface RiskListItem {
  id: string
  listType: RiskListType | string
  objectType: RiskObjectType | string
  objectValue: string
  reason?: string | null
  expireAt?: string | null
  createdBy?: string | null
  createdByName?: string | null
  createdAt?: string | null
}

export interface RiskListPayload {
  listType: RiskListType | string
  objectType: RiskObjectType | string
  objectValue: string
  reason?: string | null
  expireAt?: string | null
}

export interface RiskRuleQuery {
  keyword?: string
  status?: number
  alertLevel?: string
  page?: number
  pageSize?: number
}

export interface RiskAlertQuery {
  level?: string
  handleStatus?: string
  startDate?: string
  endDate?: string
  keyword?: string
  page?: number
  pageSize?: number
}

export interface RiskListQuery {
  listType?: string
  objectType?: string
  keyword?: string
  page?: number
  pageSize?: number
}

function withQuery(path: string, params: object): string {
  const sp = new URLSearchParams()
  Object.entries(params).forEach(([key, value]) => {
    if (value === undefined || value === null) return
    const text = String(value).trim()
    if (text !== '') sp.set(key, text)
  })
  const query = sp.toString()
  return query ? `${path}?${query}` : path
}

// ---------------- 风控规则 ----------------

export function fetchAdminRiskRules(params: RiskRuleQuery = {}): Promise<AdminRiskPage<RiskRuleItem>> {
  return http<AdminRiskPage<RiskRuleItem>>(
    withQuery('/admin/risk-rules', {
      keyword: params.keyword,
      status: params.status,
      alertLevel: params.alertLevel,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function createAdminRiskRule(payload: RiskRulePayload): Promise<RiskRuleItem> {
  return http<RiskRuleItem>('/admin/risk-rules', { method: 'POST', body: payload })
}

export function updateAdminRiskRule(id: string, payload: RiskRulePayload): Promise<RiskRuleItem> {
  return http<RiskRuleItem>(`/admin/risk-rules/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function updateAdminRiskRuleStatus(id: string, status: number): Promise<RiskRuleItem> {
  return http<RiskRuleItem>(`/admin/risk-rules/${encodeURIComponent(id)}/status`, {
    method: 'PATCH',
    body: { status },
  })
}

export function deleteAdminRiskRule(id: string): Promise<void> {
  return http<void>(`/admin/risk-rules/${encodeURIComponent(id)}`, { method: 'DELETE' })
}

// ---------------- 风控预警 ----------------

export function fetchAdminRiskAlerts(params: RiskAlertQuery = {}): Promise<AdminRiskPage<RiskAlertItem>> {
  return http<AdminRiskPage<RiskAlertItem>>(
    withQuery('/admin/risk-alerts', {
      level: params.level,
      handleStatus: params.handleStatus,
      startDate: params.startDate,
      endDate: params.endDate,
      keyword: params.keyword,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function fetchAdminRiskAlert(id: string): Promise<RiskAlertItem> {
  return http<RiskAlertItem>(`/admin/risk-alerts/${encodeURIComponent(id)}`)
}

export function ackAdminRiskAlert(
  id: string,
  payload: { handleStatus?: RiskHandleStatus; remark?: string },
): Promise<RiskAlertItem> {
  return http<RiskAlertItem>(`/admin/risk-alerts/${encodeURIComponent(id)}/ack`, {
    method: 'POST',
    body: payload,
  })
}

export function freezeAdminRiskAlert(id: string): Promise<RiskAlertItem> {
  return http<RiskAlertItem>(`/admin/risk-alerts/${encodeURIComponent(id)}/freeze`, {
    method: 'POST',
  })
}

// ---------------- 黑白名单 ----------------

export function fetchAdminRiskLists(params: RiskListQuery = {}): Promise<AdminRiskPage<RiskListItem>> {
  return http<AdminRiskPage<RiskListItem>>(
    withQuery('/admin/risk-lists', {
      listType: params.listType,
      objectType: params.objectType,
      keyword: params.keyword,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function createAdminRiskList(payload: RiskListPayload): Promise<RiskListItem> {
  return http<RiskListItem>('/admin/risk-lists', { method: 'POST', body: payload })
}

export function updateAdminRiskList(id: string, payload: RiskListPayload): Promise<RiskListItem> {
  return http<RiskListItem>(`/admin/risk-lists/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function deleteAdminRiskList(id: string): Promise<void> {
  return http<void>(`/admin/risk-lists/${encodeURIComponent(id)}`, { method: 'DELETE' })
}
