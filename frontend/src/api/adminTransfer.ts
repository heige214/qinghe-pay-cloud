import { http } from './http'

export interface PageResult<T> { list: T[]; total: number }

export interface ApprovalVo {
  id: string; level: number; approveRole: string; approverId: string; approverName: string
  result: string; opinion: string; createdAt: string
}
export interface TransferDetailVo {
  id: string; requestNo: string; payeeName: string; payeeAccount: string; bizType: string
  amount: number; purpose: string; fromAccountId: string; fromAccountName: string
  creatorId: string; creatorName: string; currentLevel: number; maxLevel: number
  status: string; statusLabel: string; execStatus: string; execStatusLabel: string
  receiptNo: string; createdAt: string; paidAt: string; approvals: ApprovalVo[]
}
export interface TransferCreateReq {
  payeeName: string; payeeAccount: string; amount: number; bizType: string; fromAccountId: string; purpose?: string
}
export interface BatchItemReq { payeeName: string; payeeAccount: string; amount: number; bizType: string; purpose?: string }
export interface TransferBatchReq { items: BatchItemReq[]; fromAccountId: string; scene?: string }
export interface TransferBatchResultVo {
  batchNo: string; total: number; successCount: number; failedCount: number
  requests: TransferDetailVo[]; failures: { payeeName: string; reason: string }[]
}
export interface DictItemVo { code: string; name: string }
export interface AccountDictVo { id: string; name: string; balance: number }
export interface TransferDictsVo { bizTypes: DictItemVo[]; accounts: AccountDictVo[] }
export interface TransferOverviewVo {
  todayTransferAmount: number; pendingMyApproval: number; inTransitAmount: number; monthSuccessRate: number
}
export interface TransferReceiptVo {
  receiptNo: string; requestNo: string; payeeName: string; payeeAccount: string; bizType: string
  amount: number; fromAccountName: string; paidAt: string; operatorName: string; batchNo: string
}
export interface ExportTaskVo {
  taskId: string; fileName: string; bizType: string; status: string
  rowCount: number; downloadUrl: string; createdAt: string
}

const q = (p: Record<string, unknown>) => {
  const s = new URLSearchParams()
  Object.entries(p).forEach(([k, v]) => { if (v !== undefined && v !== null && v !== '') s.append(k, String(v)) })
  const str = s.toString()
  return str ? '?' + str : ''
}

/** 生成幂等键（写操作防重复提交）。 */
export const newIdemKey = () =>
  (globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`)

const idemHeader = (key?: string): Record<string, string> =>
  key ? { 'Idempotency-Key': key } : {}

export const transferApi = {
  overview: () => http<TransferOverviewVo>('/transfer/overview'),
  dicts: () => http<TransferDictsVo>('/transfer/dicts'),
  pending: () => http<TransferDetailVo[]>('/transfers/pending'),
  list: (p: { status?: string; page?: number; pageSize?: number }) =>
    http<PageResult<TransferDetailVo>>(`/transfers${q({ ...p, page: p.page ?? 1, pageSize: p.pageSize ?? 20 })}`),
  approvals: (p: { request_id?: string; result?: string; page?: number; pageSize?: number }) =>
    http<PageResult<ApprovalVo>>(`/transfer-approvals${q({ ...p, page: p.page ?? 1, pageSize: p.pageSize ?? 20 })}`),
  create: (body: TransferCreateReq, idemKey?: string) =>
    http<TransferDetailVo>('/transfers', { method: 'POST', body, headers: idemHeader(idemKey ?? newIdemKey()) }),
  batch: (body: TransferBatchReq, idemKey?: string) =>
    http<TransferBatchResultVo>('/transfers/batch', { method: 'POST', body, headers: idemHeader(idemKey ?? newIdemKey()) }),
  approve: (id: string, comment?: string, idemKey?: string) =>
    http<TransferDetailVo>(`/transfers/${id}/approve`, {
      method: 'POST', body: { comment: comment ?? '' }, headers: idemHeader(idemKey ?? newIdemKey()),
    }),
  reject: (id: string, reason: string, remark?: string, idemKey?: string) =>
    http<TransferDetailVo>(`/transfers/${id}/reject`, {
      method: 'POST', body: { reason, remark }, headers: idemHeader(idemKey ?? newIdemKey()),
    }),
  pay: (id: string, idemKey?: string) =>
    http<TransferDetailVo>(`/transfers/${id}/pay`, { method: 'POST', headers: idemHeader(idemKey ?? newIdemKey()) }),
  retry: (id: string, idemKey?: string) =>
    http<TransferDetailVo>(`/transfers/${id}/retry`, { method: 'POST', headers: idemHeader(idemKey ?? newIdemKey()) }),
  receipt: (id: string) => http<TransferReceiptVo>(`/transfers/${id}/receipt`),
  export: (status?: string) =>
    http<ExportTaskVo>('/transfers/export', { method: 'POST', body: { status } }),
  exportStatus: (taskId: string) => http<ExportTaskVo>(`/export-tasks/${taskId}`),
  exportDownloadUrl: (taskId: string) => `/api/v1/export-tasks/${taskId}/download`,
}
