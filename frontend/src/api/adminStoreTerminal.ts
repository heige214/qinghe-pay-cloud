import { http } from './http'

/** 管理后台 · 07 门店与终端接口（只读，独立文件，不与其它模块共用） */

export interface AdminPage<T> {
  list: T[]
  total: number
  page: number
  pageSize: number
}

export interface AdminStoreItem {
  id: string
  code: string
  name: string
  type?: string | null
  address?: string | null
  regionId?: string | null
  status?: string | null
  /** 今日售罄日期 yyyy-MM-dd */
  soldOutDate?: string | null
  /** 当日营业额，单位分 */
  todayAmount: number
  createdAt?: string | null
}

export interface AdminStoreDetail extends AdminStoreItem {
  /** 该门店订单记录数 */
  orderCount: number
  /** 门店成员数 */
  memberCount: number
  /** 门店终端设备数 */
  deviceCount: number
}

export interface AdminStoreMemberItem {
  userId: string
  /** 登录账号（sys_user.username） */
  userName?: string | null
  realName?: string | null
  phone?: string | null
  inStoreRole?: 'MANAGER' | 'CLERK' | string | null
  /** 1 启用 / 0 停用 */
  status: number
  createdAt?: string | null
}

export interface AdminDeviceItem {
  id: string
  storeId?: string | null
  storeName?: string | null
  name: string
  /** 原码 POS / QRCODE / TABLET / PRINTER，前端做中文映射 */
  type?: string | null
  code?: string | null
  status?: 'ONLINE' | 'OFFLINE' | 'DISABLED' | string | null
  lastHeartbeatAt?: string | null
  createdAt?: string | null
}

export interface AdminTerminalEvent {
  id: string
  eventType?: string | null
  level?: string | null
  detail?: string | null
  createdAt?: string | null
}

export interface AdminStoreQuery {
  keyword?: string
  status?: string
  page?: number
  pageSize?: number
}

export interface AdminDeviceQuery {
  keyword?: string
  storeId?: string
  status?: string
  type?: string
  page?: number
  pageSize?: number
}

export interface AdminStorePayload {
  code: string
  name: string
  type?: string
  address?: string | null
  regionId?: string | null
  status?: string | null
}

export interface AdminStoreMemberCreatePayload {
  realName: string
  phone: string
  inStoreRole: string
}

export interface AdminStoreMemberUpdatePayload {
  inStoreRole?: string
  status?: number
}

export interface AdminDevicePayload {
  storeId: string
  name: string
  type: string
  code: string
  status?: string | null
}

function withQuery(path: string, params: Record<string, string | number | undefined | null>): string {
  const sp = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null) continue
    const text = String(value).trim()
    if (text !== '') sp.set(key, text)
  }
  const query = sp.toString()
  return query ? `${path}?${query}` : path
}

export function fetchAdminStores(params: AdminStoreQuery = {}): Promise<AdminPage<AdminStoreItem>> {
  return http<AdminPage<AdminStoreItem>>(
    withQuery('/admin/stores', {
      keyword: params.keyword,
      status: params.status,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function fetchAdminStoreDetail(storeId: string): Promise<AdminStoreDetail> {
  return http<AdminStoreDetail>(`/admin/stores/${encodeURIComponent(storeId)}`)
}

export function fetchAdminStoreMembers(
  storeId: string,
  params: { page?: number; pageSize?: number } = {},
): Promise<AdminPage<AdminStoreMemberItem>> {
  return http<AdminPage<AdminStoreMemberItem>>(
    withQuery(`/admin/stores/${encodeURIComponent(storeId)}/members`, {
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function fetchAdminDevices(params: AdminDeviceQuery = {}): Promise<AdminPage<AdminDeviceItem>> {
  return http<AdminPage<AdminDeviceItem>>(
    withQuery('/admin/devices', {
      keyword: params.keyword,
      storeId: params.storeId,
      status: params.status,
      type: params.type,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function fetchAdminDeviceEvents(deviceId: string): Promise<AdminTerminalEvent[]> {
  return http<AdminTerminalEvent[]>(`/admin/devices/${encodeURIComponent(deviceId)}/events`)
}

// ---------------- 写接口 ----------------

export function createAdminStore(payload: AdminStorePayload): Promise<AdminStoreDetail> {
  return http<AdminStoreDetail>('/admin/stores', { method: 'POST', body: payload })
}

export function updateAdminStore(id: string, payload: AdminStorePayload): Promise<AdminStoreDetail> {
  return http<AdminStoreDetail>(`/admin/stores/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function deleteAdminStore(id: string): Promise<void> {
  return http<void>(`/admin/stores/${encodeURIComponent(id)}`, { method: 'DELETE' })
}

export function createAdminStoreMember(
  storeId: string,
  payload: AdminStoreMemberCreatePayload,
): Promise<AdminStoreMemberItem> {
  return http<AdminStoreMemberItem>(`/admin/stores/${encodeURIComponent(storeId)}/members`, {
    method: 'POST',
    body: payload,
  })
}

export function updateAdminStoreMember(
  storeId: string,
  userId: string,
  payload: AdminStoreMemberUpdatePayload,
): Promise<AdminStoreMemberItem> {
  return http<AdminStoreMemberItem>(
    `/admin/stores/${encodeURIComponent(storeId)}/members/${encodeURIComponent(userId)}`,
    { method: 'PATCH', body: payload },
  )
}

export function deleteAdminStoreMember(storeId: string, userId: string): Promise<void> {
  return http<void>(
    `/admin/stores/${encodeURIComponent(storeId)}/members/${encodeURIComponent(userId)}`,
    { method: 'DELETE' },
  )
}

export function createAdminDevice(payload: AdminDevicePayload): Promise<AdminDeviceItem> {
  return http<AdminDeviceItem>('/admin/devices', { method: 'POST', body: payload })
}

export function updateAdminDevice(id: string, payload: AdminDevicePayload): Promise<AdminDeviceItem> {
  return http<AdminDeviceItem>(`/admin/devices/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function deleteAdminDevice(id: string): Promise<void> {
  return http<void>(`/admin/devices/${encodeURIComponent(id)}`, { method: 'DELETE' })
}

export function updateAdminDeviceStatus(id: string, status: string): Promise<AdminDeviceItem> {
  return http<AdminDeviceItem>(`/admin/devices/${encodeURIComponent(id)}/status`, {
    method: 'PATCH',
    body: { status },
  })
}
