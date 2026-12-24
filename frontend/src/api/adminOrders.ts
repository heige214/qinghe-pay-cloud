/**
 * 交易中心（后台）接口封装 —— 组员B / 模块02。
 * 对应后端 AdminOrderController：/api/v1/admin/orders、/api/v1/admin/refunds。
 * 金额单位：分；时间：yyyy-MM-dd HH:mm:ss。
 */
import { http } from './http'
import { getToken } from './session'

export type OrderStatus =
  | 'ALL'
  | 'SUCCESS'
  | 'PENDING_SPLIT'
  | 'REFUNDED'
  | 'CLOSED'
  | 'FAILED'
  | 'ABNORMAL'

export interface OrderQuery {
  keyword?: string
  status?: OrderStatus
  method?: string
  startDate?: string
  endDate?: string
  storeId?: string
  channelId?: string
  minAmount?: number
  maxAmount?: number
  page?: number
  pageSize?: number
}

export interface Overview {
  totalCount: number
  totalAmount: number
  refundCount: number
  refundAmount: number
}

export interface OrderListItem {
  id: string
  orderNo: string
  tradeNo: string | null
  storeName: string
  channelId: string | null
  payMethod: string
  originalAmount: number
  discountAmount: number
  paidAmount: number
  feeAmount: number
  status: string
  splitStatus: string
  memberName: string | null
  cashierName: string | null
  createdAt: string
}

export interface OrderListResult {
  list: OrderListItem[]
  total: number
  overview: Overview
}

export interface OrderItem {
  name: string
  price: number
  qty: number
  amount: number
}

export interface PaymentInfo {
  payMethod: string
  amount: number
  status: string
  channelId: string | null
  paidAt: string | null
}

export interface SplitItem {
  receiver: string
  ratio: number | null
  amount: number
  status: string
}

export interface RefundRecord {
  id: string
  amount: number
  reason: string
  status: string
  operatorName: string | null
  createdAt: string
}

export interface EventRecord {
  eventType: string
  statusCode: string
  description: string
  createdAt: string
}

export interface OrderDetail {
  id: string
  orderNo: string
  tradeNo: string | null
  storeName: string
  channelId: string | null
  payMethod: string
  originalAmount: number
  discountAmount: number
  receivableAmount: number
  feeAmount: number
  paidAmount: number
  refundableAmount: number
  refundedAmount: number
  status: string
  memberName: string | null
  cashierName: string | null
  createdAt: string
  completedAt: string | null
  items: OrderItem[]
  payment: PaymentInfo | null
  splits: SplitItem[]
  refunds: RefundRecord[]
  events: EventRecord[]
}

export interface RefundQuery {
  page?: number
  pageSize?: number
  status?: string
  keyword?: string
}

export interface RefundListResult {
  list: RefundRecord[]
  total: number
}

export interface RefundReq {
  orderId: string
  amount: number
  reason: string
}

export interface RefundResult {
  refundId: string
  amount: number
  status: string
  message: string
}

/** 订单列表（筛选 + 分页 + 概览） */
export function listOrders(query: OrderQuery): Promise<OrderListResult> {
  const params = new URLSearchParams()
  Object.entries(query).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') params.append(k, String(v))
  })
  const qs = params.toString()
  return http<OrderListResult>(`/admin/orders${qs ? '?' + qs : ''}`)
}

/** 订单详情 */
export function getOrderDetail(id: string): Promise<OrderDetail> {
  return http<OrderDetail>(`/admin/orders/${encodeURIComponent(id)}`)
}

/** 订单事件 / 回调日志 */
export function getOrderEvents(id: string): Promise<EventRecord[]> {
  return http<EventRecord[]>(`/admin/orders/${encodeURIComponent(id)}/events`)
}

/** 退款单列表 */
export function listRefunds(query: RefundQuery): Promise<RefundListResult> {
  const params = new URLSearchParams()
  Object.entries(query).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') params.append(k, String(v))
  })
  const qs = params.toString()
  return http<RefundListResult>(`/admin/refunds${qs ? '?' + qs : ''}`)
}

/** 发起退款 */
export function refund(req: RefundReq): Promise<RefundResult> {
  return http<RefundResult>('/admin/refunds', { method: 'POST', body: req })
}

/** 按当前筛选条件导出全量订单明细 CSV（服务端生成，不受分页限制） */
export async function exportOrdersCsv(query: OrderQuery): Promise<string> {
  const params = new URLSearchParams()
  Object.entries(query).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') params.append(k, String(v))
  })
  const qs = params.toString()
  const token = getToken() || ''
  const res = await fetch(`/api/v1/admin/orders/export${qs ? '?' + qs : ''}`, {
    headers: { Authorization: `Bearer ${token}`, 'X-Portal': 'ADMIN' },
  })
  const text = await res.text()
  if (!res.ok) {
    let msg = text
    try { msg = (JSON.parse(text).message) || text } catch { /* keep raw */ }
    throw new Error(msg || '导出失败')
  }
  return text
}

/** 金额格式化：分 → 元 */
export function yuan(fen: number): string {
  return (fen / 100).toFixed(2)
}
