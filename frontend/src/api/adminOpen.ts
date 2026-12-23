/**
 * 管理后台 · 11 开放平台接口封装。
 * 对应后端 AdminOpenController：/api/v1/admin/open-apps、/admin/open-call-logs。
 * 明文 appSecret / apiKey / signingSecret 仅在创建、轮换或首次保存时返回一次。
 */
import { http } from './http'

export interface AdminOpenPage<T> {
  list: T[]
  total: number
  page: number
  pageSize: number
}

export interface OpenAppItem {
  id: string
  name: string
  appKey: string
  status: number
  lastUsedAt?: string | null
  createdAt?: string | null
}

export interface OpenAppSecret {
  id: string
  name: string
  appKey: string
  appSecret: string
  status?: number
  createdAt?: string | null
}

export interface OpenAppQuery {
  keyword?: string
  status?: number | ''
  page?: number
  pageSize?: number
}

export interface ApiKeyItem {
  id: string
  name: string
  keyPrefix: string
  status: number
  lastUsedAt?: string | null
  createdAt?: string | null
}

export interface ApiKeyCreated {
  id: string
  name: string
  keyPrefix: string
  apiKey: string
  status?: number
  createdAt?: string | null
}

export interface WebhookItem {
  id: string
  url: string
  subscribedEvents: string[]
  status: number
  createdAt?: string | null
  /** 仅首次保存生成时返回一次 */
  signingSecret?: string | null
}

export interface WebhookPayload {
  url: string
  subscribedEvents: string[]
  status: number
}

export interface OpenCallLogItem {
  id: string
  apiKeyId?: string | null
  endpoint: string
  statusCode: number
  costMs: number
  createdAt: string
}

export interface OpenCallLogQuery {
  apiKeyId?: string
  endpoint?: string
  statusCode?: number | ''
  startDate?: string
  endDate?: string
  page?: number
  pageSize?: number
}

function withQuery(path: string, params: object): string {
  const sp = new URLSearchParams()
  Object.entries(params).forEach(([key, value]) => {
    if (value === undefined || value === null || value === '') return
    sp.set(key, String(value).trim())
  })
  const query = sp.toString()
  return query ? `${path}?${query}` : path
}

export function fetchOpenApps(params: OpenAppQuery = {}): Promise<AdminOpenPage<OpenAppItem>> {
  return http<AdminOpenPage<OpenAppItem>>(
    withQuery('/admin/open-apps', {
      keyword: params.keyword,
      status: params.status === '' ? undefined : params.status,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function createOpenApp(name: string): Promise<OpenAppSecret> {
  return http<OpenAppSecret>('/admin/open-apps', { method: 'POST', body: { name } })
}

export function updateOpenAppStatus(id: string, status: number): Promise<OpenAppItem> {
  return http<OpenAppItem>(`/admin/open-apps/${encodeURIComponent(id)}/status`, {
    method: 'PATCH',
    body: { status },
  })
}

export function rotateOpenAppSecret(id: string): Promise<OpenAppSecret> {
  return http<OpenAppSecret>(`/admin/open-apps/${encodeURIComponent(id)}/rotate-secret`, {
    method: 'POST',
  })
}

export function fetchOpenApiKeys(appId: string): Promise<ApiKeyItem[]> {
  return http<ApiKeyItem[]>(`/admin/open-apps/${encodeURIComponent(appId)}/keys`)
}

export function createOpenApiKey(appId: string, name: string): Promise<ApiKeyCreated> {
  return http<ApiKeyCreated>(`/admin/open-apps/${encodeURIComponent(appId)}/keys`, {
    method: 'POST',
    body: { name },
  })
}

export function fetchOpenWebhook(appId: string): Promise<WebhookItem | null> {
  return http<WebhookItem | null>(`/admin/open-apps/${encodeURIComponent(appId)}/webhook`)
}

export function saveOpenWebhook(appId: string, payload: WebhookPayload): Promise<WebhookItem> {
  return http<WebhookItem>(`/admin/open-apps/${encodeURIComponent(appId)}/webhook`, {
    method: 'PUT',
    body: payload,
  })
}

export function fetchOpenCallLogs(params: OpenCallLogQuery = {}): Promise<AdminOpenPage<OpenCallLogItem>> {
  return http<AdminOpenPage<OpenCallLogItem>>(
    withQuery('/admin/open-call-logs', {
      apiKeyId: params.apiKeyId,
      endpoint: params.endpoint,
      statusCode: params.statusCode === '' ? undefined : params.statusCode,
      startDate: params.startDate,
      endDate: params.endDate,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}
