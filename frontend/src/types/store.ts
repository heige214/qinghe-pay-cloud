/** 门店终端业务模型（金额单位：分） */

export type PayMethod = 'scan' | 'card' | 'balance' | 'alipay_qr'
export type OrderStatus = 'pending' | 'paid' | 'refunded' | 'closed'
export type StaffLevel = 'manager' | 'clerk'
export type MemberLevel = '普通' | '银卡' | '金卡'
export type DeviceType = 'POS' | '收款码' | '平板' | '打印机'

export const payMethodNames: Record<PayMethod, string> = {
  scan: '扫码支付',
  card: '银行卡',
  balance: '会员储值',
  alipay_qr: '支付宝扫码',
}

export const memberLevelConfig: Record<MemberLevel, { discount: number; label: string }> = {
  普通: { discount: 1, label: '无折扣' },
  银卡: { discount: 0.95, label: '95 折' },
  金卡: { discount: 0.9, label: '9 折' },
}

/** 商品 */
export interface StoreProduct {
  id: string
  name: string
  price: number
  color: string
}

/** 订单明细行 */
export interface OrderItem {
  name: string
  price: number
  qty: number
}

/** 本店订单 */
export interface StoreOrder {
  id: string
  orderNo: string
  items: OrderItem[]
  subtotal: number
  discount: number
  amount: number
  method: PayMethod
  memberId?: string
  memberName?: string
  status: OrderStatus
  cashierId: string
  cashierName: string
  createdAt: string
  refundAt?: string
  refundBy?: string
  tradeNo?: string
  channelId?: string
}

/** 本店会员 */
export interface StoreMember {
  id: string
  name: string
  phone: string
  level: MemberLevel
  balance: number
  createdAt: string
}

/** 会员充值 / 消费记录 */
export interface MemberLog {
  id: string
  memberId: string
  type: 'recharge' | 'consume' | 'refund'
  amount: number
  note: string
  createdAt: string
}

/** 本店店员 */
export interface StoreStaff {
  id: string
  name: string
  phone: string
  level: StaffLevel
  status: 'active' | 'disabled'
  onDuty: boolean
  shift: string
  createdAt: string
}

/** 终端设备 */
export interface StoreDevice {
  id: string
  name: string
  type: DeviceType
  code: string
  online: boolean
  lastActive: string
}

/** 交接班记录 */
export interface ShiftRecord {
  id: string
  date: string
  cashierName: string
  orders: number
  received: number
  refund: number
  counted: number
  difference: number
  confirmedBy: string
  confirmedAt: string
}

/** 当前班次 */
export interface CurrentShift {
  id?: string
  cashierId: string
  cashierName: string
  startedAt: string
  orderCount: number
}

/** 日结明细：按天 + 收款方式汇总 */
export interface DailyMethodStat {
  count: number
  amount: number
}

export interface DailySummary {
  /** yyyy-MM-dd */
  date: string
  methods: Record<PayMethod, DailyMethodStat>
  totalCount: number
  totalAmount: number
  refundCount: number
  refundAmount: number
}

/** 门店状态快照（持久化用） */
export interface StoreStateSnapshot {
  orders: StoreOrder[]
  members: StoreMember[]
  memberLogs: MemberLog[]
  staff: StoreStaff[]
  devices: StoreDevice[]
  shifts: ShiftRecord[]
  currentShift: CurrentShift
  soldOut: boolean
}

/** 门店端订单状态展示：已取消（未支付关闭）区别于已退款，避免把关闭单误显示为已退款 */
export const orderStatusMeta: Record<OrderStatus, { label: string; tone: 'ok' | 'warn' | 'danger' | 'info' }> = {
  paid: { label: '已支付', tone: 'ok' },
  refunded: { label: '已退款', tone: 'danger' },
  closed: { label: '已取消', tone: 'info' },
  pending: { label: '待支付', tone: 'warn' },
}

export function orderStatusLabel(status: OrderStatus): string {
  return orderStatusMeta[status]?.label ?? status
}

export function orderStatusTone(status: OrderStatus): 'ok' | 'warn' | 'danger' | 'info' {
  return orderStatusMeta[status]?.tone ?? 'info'
}
