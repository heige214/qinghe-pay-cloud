/**
 * 04 账户与分账模块接口封装。
 * 路径口径：契约 openapi.yaml 无 /admin 前缀（P1-1），BASE_URL=/api/v1，故直接用 /split-rules 等。
 * 金额一律按分；ratio 一万分比整数（10000=100%）。
 */
import { http } from './http'

export interface ReceiverReq {
  receiverType: 'PLATFORM' | 'HQ' | 'STORE'
  /** 仅 PLATFORM / HQ 必填；STORE 不传，执行期按订单所属门店自动匹配收益账户 */
  accountId?: string | null
  ratio: number
  name?: string
}

export interface RuleVo {
  id: string
  name: string
  status: string
  effectiveAt: string | null
  enabled: boolean
  itemCount: number
  bizType: string
  subjectScope: string
}

export interface RuleItemVo {
  id: string
  receiverType: string
  ratio: string
  accountId: string | null
  accountName: string | null
  priority: number | null
}

export interface RuleDetailVo {
  id: string
  name: string
  status: string
  effectiveAt: string | null
  createdBy: string
  createdAt: string
  items: RuleItemVo[]
  bizType: string
  subjectScope: string
}

export interface PreviewDetailVo {
  receiverType: string
  name: string
  ratio: number
  amount: number
}

export interface PreviewVo {
  amount: number
  details: PreviewDetailVo[]
  remainder: number
}

export interface AccountVo {
  id: string
  name: string
  type: string
  ownerId: string | null
  parentId: string | null
  balance: number
  status: string
}

export interface AccountNodeVo extends AccountVo {
  children: AccountNodeVo[]
}

export interface LedgerVo {
  id: string
  accountId: string
  direction: string
  amount: number
  balanceAfter: number
  bizType: string
  bizNo: string | null
  createdAt: string
}

export interface RecordVo {
  id: string
  orderId: string
  receiverAccountId: string
  accountName: string | null
  ratio: number | null
  amount: number
  status: string
  ruleSnapshot: string | null
  failReason: string | null
  retryCount: number | null
  createdAt: string
}

export interface OverviewVo {
  mainBalance: number
  subAccountCount: number
  todaySplitAmount: number
  pendingCount: number
  retryingCount: number
  manualReviewCount: number
}

export interface PageVo<T> {
  list: T[]
  total: number
}

function qs(params: Record<string, unknown>): string {
  const p = new URLSearchParams()
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') p.append(k, String(v))
  })
  const s = p.toString()
  return s ? '?' + s : ''
}

/** 万分比 → 百分比字符串：7000 → 70.00% */
export function ratioPercent(ratio: number | null | undefined): string {
  if (ratio == null) return '—'
  return (ratio / 100).toFixed(2) + '%'
}

/** 分 → 元字符串（¥ 前缀） */
export function yuan(cents: number | null | undefined): string {
  if (cents == null) return '—'
  return '¥' + (cents / 100).toFixed(2)
}

// 规则
export const listRules = () => http<RuleVo[]>('/split-rules')
export const getRule = (id: string) => http<RuleDetailVo>(`/split-rules/${encodeURIComponent(id)}`)
export const createRule = (body: { name: string; receivers: ReceiverReq[]; status?: string; effectiveAt?: string; bizType?: string; subjectScope?: string }) =>
  http<RuleVo>('/split-rules', { method: 'POST', body })
export const updateRule = (id: string, body: { name: string; receivers: ReceiverReq[]; status?: string; effectiveAt?: string; bizType?: string; subjectScope?: string }) =>
  http<RuleVo>(`/split-rules/${encodeURIComponent(id)}`, { method: 'PUT', body })
export const previewSplit = (body: { amount: number; receivers: ReceiverReq[] }) =>
  http<PreviewVo>('/split-rules/preview', { method: 'POST', body })
export const changeRuleStatus = (id: string, body: { status: string; effectiveAt?: string }) =>
  http<RuleVo>(`/split-rules/${encodeURIComponent(id)}/status`, { method: 'POST', body })

// 账户
export const accountTree = () => http<AccountNodeVo[]>('/accounts/tree')
export const listAccounts = (params: { type?: string; ownerId?: string; page?: number; pageSize?: number }) =>
  http<PageVo<AccountVo>>(`/accounts${qs(params)}`)
export const createAccount = (body: { name: string; type: string; parentId?: string; ownerId?: string }) =>
  http<AccountVo>('/accounts', { method: 'POST', body })
export const accountLedger = (id: string, params: { bizType?: string; page?: number; pageSize?: number }) =>
  http<PageVo<LedgerVo>>(`/accounts/${encodeURIComponent(id)}/ledger${qs(params)}`)

// 分账记录
export const listRecords = (params: { order_id?: string; status?: string; page?: number; pageSize?: number }) =>
  http<PageVo<RecordVo>>(`/split-records${qs(params)}`)
export const executeSplit = (body: { orderId: string; amount?: number }) =>
  http<RecordVo[]>('/split-records/execute', { method: 'POST', body })
export const retryRecord = (id: string) =>
  http<RecordVo>(`/split-records/${encodeURIComponent(id)}/retry`, { method: 'POST' })
export const compensateRecord = (id: string) =>
  http<RecordVo>(`/split-records/${encodeURIComponent(id)}/compensate`, { method: 'POST' })

// 指标
export const accountOverview = () => http<OverviewVo>('/account/overview')
