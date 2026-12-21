/** 演示场景标识 */
export type ScenarioKey = 'chain-tea' | 'platform' | 'group'

/** 统一响应信封（金额单位：分） */
export interface Result<T> {
  code: number
  message: string
  data: T
  traceId: string
}

export type PayStatus = 'pending' | 'paid' | 'refunded'
export type ApprovalStatus = 'pending' | 'approved' | 'rejected'
/** 结算批次状态：库内 PENDING/CONFIRMED/PAID，展示映射为在途结算/已到账 */
export type SettlementStatus = 'PENDING' | 'CONFIRMED' | 'PAID'

/** 交易流水 */
export interface Transaction {
  id: string
  orderNo: string
  store: string
  amount: number
  status: PayStatus
  channel: 'wechat' | 'alipay' | 'card'
  createdAt: string
}

/** 分账规则 */
export interface SplitRule {
  id: string
  name: string
  parts: Array<{ name: string; ratio: number }>
}

/** 审批单 */
export interface Approval {
  id: string
  title: string
  amount: number
  status: ApprovalStatus
  applicant: string
  createdAt: string
}

/** 门店 */
export interface Store {
  id: string
  code: string
  name: string
  status: 'open' | 'closed'
  todayAmount: number
}

/** 工作台概览 */
export interface DashboardData {
  todayAmount: number
  orders: number
  stores: number
  pendingSettlement: number
  transactions: Transaction[]
  ranking: Array<{ name: string; amount: number }>
}
