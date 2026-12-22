import { http } from './http'

/** 管理后台 · 08 会员与商品接口（只读，独立文件，不与其它模块共用） */

export interface AdminPage<T> {
  list: T[]
  total: number
  page: number
  pageSize: number
}

export interface AdminMemberItem {
  id: string
  memberNo: string
  name: string
  phone: string
  levelId?: string | null
  /** 等级中文名（后端已按 member_levels 解析，含旧编码兜底） */
  levelName?: string | null
  /** 折扣率百分比整数，95=95 折 */
  discountRate?: number | null
  storeId?: string | null
  storeName?: string | null
  /** 储值余额，单位分 */
  balance: number
  /** 累计消费，单位分 */
  totalConsumed: number
  /** 1 正常 / 0 停用 */
  status: number
  createdAt?: string | null
}

export interface AdminMemberLevel {
  id: string
  name: string
  /** 折扣率百分比整数，95=95 折 */
  discountRate?: number | null
  upgradeCondition?: string | null
}

export interface AdminWalletTransaction {
  id: string
  type: 'RECHARGE' | 'CONSUME' | 'REFUND_REVERSE' | string
  typeLabel: string
  /** 带符号金额，单位分，消费为负 */
  amount: number
  /** 变动后余额，单位分 */
  balanceAfter: number
  orderId?: string | null
  orderNo?: string | null
  createdAt?: string | null
}

export interface AdminProductItem {
  id: string
  name: string
  category?: string | null
  /** 售价，单位分 */
  price: number
  color?: string | null
  sortNo: number
  spec?: string | null
  imageUrl?: string | null
  status: 'ON' | 'OFF' | string
  createdAt?: string | null
}

export interface AdminProductStore {
  productId: string
  storeId: string
  storeCode?: string | null
  storeName?: string | null
  /** 关联状态 1 适用 / 0 停用 */
  status: number
}

export interface AdminMemberQuery {
  keyword?: string
  levelId?: string
  status?: number
  page?: number
  pageSize?: number
}

export interface AdminProductQuery {
  keyword?: string
  status?: string
  page?: number
  pageSize?: number
}

export interface AdminMemberPayload {
  name: string
  phone: string
  memberNo?: string | null
  levelId?: string | null
  storeId?: string | null
}

export interface AdminProductPayload {
  name: string
  category?: string | null
  price: number
  color?: string | null
  sortNo?: number | null
  spec?: string | null
  imageUrl?: string | null
  status?: string | null
}

export interface AdminMemberLevelPayload {
  name: string
  discountRate: number
  upgradeCondition?: string | null
}

export interface AdminStoreOption {
  id: string
  code?: string | null
  name: string
  status?: string | null
}

export interface AdminMemberLevelOption {
  id: string
  name: string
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

export function fetchAdminMembers(params: AdminMemberQuery = {}): Promise<AdminPage<AdminMemberItem>> {
  return http<AdminPage<AdminMemberItem>>(
    withQuery('/admin/members', {
      keyword: params.keyword,
      levelId: params.levelId,
      status: params.status,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function fetchAdminMemberLevels(): Promise<AdminMemberLevel[]> {
  return http<AdminMemberLevel[]>('/admin/member-levels')
}

export function fetchAdminMemberWalletTransactions(memberId: string): Promise<AdminWalletTransaction[]> {
  return http<AdminWalletTransaction[]>(
    `/admin/members/${encodeURIComponent(memberId)}/wallet-transactions`,
  )
}

export function fetchAdminProducts(params: AdminProductQuery = {}): Promise<AdminPage<AdminProductItem>> {
  return http<AdminPage<AdminProductItem>>(
    withQuery('/admin/products', {
      keyword: params.keyword,
      status: params.status,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function fetchAdminProductStores(productId: string): Promise<AdminProductStore[]> {
  return http<AdminProductStore[]>(`/admin/products/${encodeURIComponent(productId)}/stores`)
}

/** 管理后台门店下拉选项（只取前 100 家，需 store:info:list） */
export function fetchAdminStoreOptions(): Promise<AdminStoreOption[]> {
  return http<AdminPage<AdminStoreOption>>(
    withQuery('/admin/stores', { page: 1, pageSize: 100 }),
  ).then((res) => res.list ?? [])
}

// ---------------- 会员写接口 ----------------

export function createAdminMember(payload: AdminMemberPayload): Promise<AdminMemberItem> {
  return http<AdminMemberItem>('/admin/members', { method: 'POST', body: payload })
}

export function updateAdminMember(id: string, payload: AdminMemberPayload): Promise<AdminMemberItem> {
  return http<AdminMemberItem>(`/admin/members/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function deleteAdminMember(id: string): Promise<AdminMemberItem> {
  return http<AdminMemberItem>(`/admin/members/${encodeURIComponent(id)}`, { method: 'DELETE' })
}

export function rechargeAdminMember(
  id: string,
  payload: { amount: number; idempotencyKey?: string },
): Promise<AdminMemberItem> {
  return http<AdminMemberItem>(`/admin/members/${encodeURIComponent(id)}/recharge`, {
    method: 'POST',
    body: payload,
  })
}

export function updateAdminMemberLevel(id: string, levelId: string): Promise<AdminMemberItem> {
  return http<AdminMemberItem>(`/admin/members/${encodeURIComponent(id)}/level`, {
    method: 'PUT',
    body: { levelId },
  })
}

export function updateAdminMemberLevelDef(
  id: string,
  payload: AdminMemberLevelPayload,
): Promise<AdminMemberLevel> {
  return http<AdminMemberLevel>(`/admin/member-levels/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

// ---------------- 商品写接口 ----------------

export function createAdminProduct(payload: AdminProductPayload): Promise<AdminProductItem> {
  return http<AdminProductItem>('/admin/products', { method: 'POST', body: payload })
}

export function updateAdminProduct(id: string, payload: AdminProductPayload): Promise<AdminProductItem> {
  return http<AdminProductItem>(`/admin/products/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function deleteAdminProduct(id: string): Promise<void> {
  return http<void>(`/admin/products/${encodeURIComponent(id)}`, { method: 'DELETE' })
}

export function updateAdminProductStatus(id: string, status: string): Promise<AdminProductItem> {
  return http<AdminProductItem>(`/admin/products/${encodeURIComponent(id)}/status`, {
    method: 'PATCH',
    body: { status },
  })
}

export function updateAdminProductStores(
  id: string,
  storeIds: string[],
): Promise<AdminProductStore[]> {
  return http<AdminProductStore[]>(`/admin/products/${encodeURIComponent(id)}/stores`, {
    method: 'PUT',
    body: { storeIds },
  })
}
