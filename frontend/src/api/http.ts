import type { Result } from '@/types'
import { getSession, getToken, setSession } from './session'

const BASE_URL = '/api/v1'

/** 业务错误：code 为后端统一响应信封里的错误码 */
export class ApiError extends Error {
  code: number
  traceId?: string

  constructor(code: number, message: string, traceId?: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.traceId = traceId
  }
}

interface HttpOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  /** 显式指定令牌（登录后拉取 /auth/me 时使用，此时 session 还没落盘） */
  token?: string
  /** 显式指定端标识（登录时 session 尚未落盘） */
  portal?: 'ADMIN' | 'STORE'
  /** 自定义请求头（如写操作的 Idempotency-Key） */
  headers?: Record<string, string>
}

/**
 * 统一请求封装：自动带 Bearer 令牌、解包 { code, message, data, traceId }。
 * code !== 0 时抛 ApiError；20001 未登录会顺手清掉本地登录态。
 */
export async function http<T>(path: string, options: HttpOptions = {}): Promise<T> {
  const headers: Record<string, string> = {}
  if (options.body !== undefined) headers['Content-Type'] = 'application/json'
  const token = options.token ?? getToken()
  if (token) headers.Authorization = `Bearer ${token}`
  const portal = options.portal ?? getSession()?.portal
  if (portal) headers['X-Portal'] = portal
  if (options.headers) Object.assign(headers, options.headers)

  let res: Response
  try {
    res = await fetch(`${BASE_URL}${path}`, {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
    })
  } catch {
    throw new ApiError(-1, '无法连接服务器，请确认后端服务已启动')
  }

  let json: Result<T>
  try {
    json = (await res.json()) as Result<T>
  } catch {
    const offline = res.status === 502 || res.status === 503 || res.status === 504
    throw new ApiError(res.status, offline ? '后端服务未启动或代理异常，请先启动后端（8080）' : '服务器响应异常')
  }

  if (json.code !== 0) {
    if (json.code === 20001) setSession(null)
    throw new ApiError(json.code, json.message || '请求失败', json.traceId)
  }
  return json.data
}
