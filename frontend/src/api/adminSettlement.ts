/**
 * 05 清结算中心接口封装。统一走 http.ts 的 http<T>()，金额一律分。
 * 路径对齐 openapi.yaml 第二套契约（无 admin 前缀）。
 */
import { http } from './http'
import { getToken } from './session'

export interface PageResult<T> { list: T[]; total: number }

export interface SubjectRuleVo { subjectType: string; subjectName: string; cycle: string; execTime: string; manualTrigger: boolean }
export interface RuleItemVo {
  id: string; name: string; subjectType: string; subjectName: string
  scopeType: string; scopeId: string; cycle: string; cutoffTime: string
  triggerMode: string; triggerExpr: string; minAmount: number; status: number
  updatedAt: string; updatedBy: string; canEdit: boolean
}
export interface RuleVo { id: string; cycle: string; cutoffTime: string; minAmount: number; status: number; subjects: SubjectRuleVo[]; items: RuleItemVo[] }
export interface RuleEditReq { cycle: string; cutoffTime: string; minAmount: number; status: number }
export interface RuleSaveReq {
  id?: string; name: string; subjectType: string; scopeType: string; scopeId?: string
  cycle: string; cutoffTime?: string; triggerMode: string; triggerExpr?: string
  minAmount: number; status: number
}

export interface BatchVo {
  id: string; batchNo: string; subject: string; cycle: string; itemCount: number
  totalAmount: number; totalFee: number; status: string; statusLabel: string
  arrivedAt: string; createdAt: string
}
export interface ItemVo {
  id: string; batchId: string; accountId: string; storeId: string
  accountName: string; storeName: string; dueAmount: number; feeAmount: number
  splitAmount: number; status: string; createdAt: string
}
export interface BatchCreateReq { subjectType?: string; periodStart?: string; periodEnd?: string; minAmount?: number }

export interface ReconBatchVo {
  id: string; statDate: string; channelId: string; channelName: string
  platformAmount: number; channelAmount: number; diffCount: number; status: string; createdAt: string
}
export interface DiffVo {
  id: string; batchId: string; channelId: string; channelName: string; orderNo: string
  diffType: string; diffTypeLabel: string; platformAmount: number; channelAmount: number
  diffAmount: number; handleStatus: string; handledBy: string; remark: string
  count: number; createdAt: string
}

export interface OverviewVo {
  todaySettledAmount: number; inTransitAmount: number
  reconcileCompletionRate: number; diffCount: number
}

export interface ExportTaskVo { taskId: string; type: string; status: string; downloadUrl: string; createdAt: string }

const q = (params: Record<string, string | number | undefined>) => {
  const usp = new URLSearchParams()
  Object.entries(params).forEach(([k, v]) => { if (v !== undefined && v !== '') usp.set(k, String(v)) })
  const s = usp.toString()
  return s ? `?${s}` : ''
}

export const settlementApi = {
  overview: () => http<OverviewVo>('/settlement/overview'),

  rule: () => http<RuleVo>('/settlement-rules'),
  editRule: (body: RuleEditReq) => http<RuleVo>('/settlement-rules', { method: 'PUT', body }),
  saveRule: (body: RuleSaveReq) => http<RuleItemVo>('/settlement-rules', { method: 'POST', body }),
  toggleRule: (id: string, status: number) => http<RuleItemVo>(`/settlement-rules/${id}/status`, { method: 'PATCH', body: { status } }),
  deleteRule: (id: string) => http<void>(`/settlement-rules/${id}`, { method: 'DELETE' }),
  triggerRule: (id: string) => http<BatchVo>(`/settlement-rules/${id}/trigger`, { method: 'POST' }),

  batches: (p: { status?: string; period_end?: string; cycle?: string; page?: number; pageSize?: number }) =>
    http<PageResult<BatchVo>>(`/settlement-batches${q({ ...p, page: p.page ?? 1, pageSize: p.pageSize ?? 20 })}`),
  generateBatch: (body: BatchCreateReq) => http<BatchVo>('/settlement-batches', { method: 'POST', body }),
  arrive: (id: string) => http<BatchVo>(`/settlement-batches/${id}/arrive`, { method: 'POST' }),
  items: (p: { batch_id?: string; store_id?: string; page?: number; pageSize?: number }) =>
    http<PageResult<ItemVo>>(`/settlement-items${q({ ...p, page: p.page ?? 1, pageSize: p.pageSize ?? 20 })}`),
  confirm: (id: string) => http<BatchVo>(`/settlements/${id}/confirm`, { method: 'POST' }),

  reconcile: (body: { statDate: string; channelId?: string }) =>
    http<ReconBatchVo>('/reconciliation-batches', { method: 'POST', body }),
  reconBatches: (p: { stat_date?: string; channel_id?: string; page?: number; pageSize?: number }) =>
    http<PageResult<ReconBatchVo>>(`/reconciliation-batches${q({ ...p, page: p.page ?? 1, pageSize: p.pageSize ?? 20 })}`),
  diffs: (p: { batch_id?: string; diff_type?: string; handle_status?: string; page?: number; pageSize?: number }) =>
    http<PageResult<DiffVo>>(`/reconciliation-diffs${q({ ...p, handle_status: p.handle_status ?? 'PENDING', page: p.page ?? 1, pageSize: p.pageSize ?? 20 })}`),
  handleDiff: (id: string, remark: string) =>
    http<DiffVo>('/reconciliation-diffs', { method: 'PUT', body: { id, handleStatus: 'HANDLED', remark } }),

  createExport: (body: { type: string; batchId?: string; diffType?: string; status?: string; period?: string }) =>
    http<ExportTaskVo>('/settlement/exports', { method: 'POST', body }),
  exportStatus: (taskId: string) => http<ExportTaskVo>(`/settlement/exports/${taskId}`),
}

/** 下载导出 CSV（原生 fetch 带鉴权头，返回带 BOM 的 CSV 文本）。 */
export async function downloadExportCsv(taskId: string, type: string): Promise<string> {
  const token = getToken() || ''
  const res = await fetch(`/api/v1/settlement/exports/${taskId}/download?type=${encodeURIComponent(type)}`, {
    headers: { Authorization: `Bearer ${token}`, 'X-Portal': 'ADMIN' },
  })
  const text = await res.text()
  if (!res.ok) {
    let msg = text
    try { msg = (JSON.parse(text).message) || text } catch { /* keep raw */ }
    throw new Error(msg || '下载失败')
  }
  return text
}

/** 触发浏览器下载 CSV 文件。 */
export function saveCsv(csv: string, filename: string) {
  const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}

/** 分（整数）→ 元字符串，展示用 */
export const fen2yuan = (fen: number | null | undefined): string =>
  `¥${(((fen ?? 0) / 100) as number).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
