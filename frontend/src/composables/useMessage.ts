import { ElMessage } from 'element-plus'
import { ApiError } from '@/api/http'

/** 后端 50000 等统一兜底错误会带 traceId，展示出来便于定位，且不泄露堆栈或密钥 */
export function errorMessage(err: unknown, fallback = '操作失败'): void {
  const e = err as { message?: string; traceId?: string } | undefined
  const base = e?.message || fallback
  const trace = err instanceof ApiError ? err.traceId : e?.traceId
  const message = trace ? `${base}（traceId: ${trace}）` : base
  // grouping=true 合并同一条重复错误，避免连续点击时提示层层堆叠
  ElMessage({ type: 'error', message, grouping: true, duration: 3500, showClose: true })
}

export function warningMessage(message: string): void {
  ElMessage({ type: 'warning', message, grouping: true, duration: 2500 })
}
