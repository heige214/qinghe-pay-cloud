import { http } from './http'
import type {
  CurrentShift,
  DailySummary,
  DeviceType,
  MemberLevel,
  MemberLog,
  PayMethod,
  ShiftRecord,
  StoreDevice,
  StoreMember,
  StoreOrder,
  StoreProduct,
  StoreStaff,
} from '@/types/store'

export interface ProductListResult {
  soldOut: boolean
  products: StoreProduct[]
}

export interface CurrentShiftResult {
  shift: CurrentShift | null
  summary: { orders: number; received: number; refund: number }
  orders: StoreOrder[]
}

interface DailySummaryRaw {
  date: string
  scan: { count: number; amount: number }
  card: { count: number; amount: number }
  balance: { count: number; amount: number }
  alipayQr: { count: number; amount: number }
  totalCount: number
  totalAmount: number
  refundCount: number
  refundAmount: number
}

export const storeApi = {
  products: () => http<ProductListResult>('/products'),
  createProduct: (body: { name: string; price: number; color: string }) =>
    http<StoreProduct>('/products', { method: 'POST', body }),
  toggleSoldOut: () => http<{ soldOut: boolean }>('/products/sold-out/toggle', { method: 'POST' }),

  orders: () => http<StoreOrder[]>('/orders'),
  createOrder: (body: { items: { productId: string; qty: number }[]; method: PayMethod; memberId?: string }) =>
    http<StoreOrder>('/orders', { method: 'POST', body }),
  createAlipayQrOrder: (body: { items: { productId: string; qty: number }[]; memberId?: string }) =>
    http<{ order: StoreOrder; qrCode: string; expireSeconds: number }>('/orders/alipay-qr', {
      method: 'POST',
      body: { ...body, method: 'alipay_qr' as PayMethod },
    }),
  orderStatus: (id: string) => http<StoreOrder>(`/orders/${id}/status`),
  closeAlipayQrOrder: (id: string) =>
    http<boolean>(`/orders/${id}/alipay-close`, { method: 'POST', body: {} }),
  reconcileCloseAlipayQrOrder: (id: string) =>
    http<{ closed: boolean; paid: boolean; status: string; message: string }>(
      `/orders/${id}/alipay-close-reconcile`, { method: 'POST', body: {} },
    ),
  refundOrder: (id: string) => http<StoreOrder>(`/orders/${id}/refund`, { method: 'POST', body: {} }),

  members: () => http<StoreMember[]>('/members'),
  createMember: (body: { name: string; phone: string; level: MemberLevel }) =>
    http<StoreMember>('/members', { method: 'POST', body }),
  memberLogs: (id: string) => http<MemberLog[]>(`/members/${id}/logs`),
  recharge: (id: string, amount: number) =>
    http<StoreMember>(`/members/${id}/recharge`, { method: 'POST', body: { amount } }),
  updateMemberLevel: (id: string, level: MemberLevel) =>
    http<StoreMember>(`/members/${id}/level`, { method: 'PUT', body: { level } }),
  deleteMember: (id: string) => http<void>(`/members/${id}`, { method: 'DELETE' }),

  staff: () => http<StoreStaff[]>('/staff'),
  updateStaffStatus: (id: string, active: boolean) =>
    http<StoreStaff>(`/staff/${id}/status`, { method: 'PATCH', body: { active } }),
  setOnDuty: (id: string) => http<CurrentShift>(`/staff/${id}/on-duty`, { method: 'POST' }),

  devices: () => http<StoreDevice[]>('/devices'),
  createDevice: (body: { name: string; type: DeviceType; code: string }) =>
    http<StoreDevice>('/devices', { method: 'POST', body }),
  toggleDevice: (id: string) => http<StoreDevice>(`/devices/${id}/online`, { method: 'PATCH' }),

  currentShift: () => http<CurrentShiftResult>('/shifts/current'),
  shifts: () => http<ShiftRecord[]>('/shifts'),
  dailySummary: async (): Promise<DailySummary[]> => {
    const list = await http<DailySummaryRaw[]>('/shifts/daily-summary')
    return list.map((d) => ({
      date: d.date,
      methods: {
        scan: d.scan,
        card: d.card,
        balance: d.balance,
        alipay_qr: d.alipayQr ?? { count: 0, amount: 0 },
      },
      totalCount: d.totalCount,
      totalAmount: d.totalAmount,
      refundCount: d.refundCount,
      refundAmount: d.refundAmount,
    }))
  },
  confirmShift: (id: string, countedAmount: number) =>
    http<ShiftRecord>(`/shifts/${id}/confirm`, { method: 'POST', body: { countedAmount } }),
}
