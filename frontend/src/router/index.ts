import type { Component } from 'vue'
import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { hasAccess, isManager } from '@/api/auth'
import DashboardView from '@/views/admin/DashboardView.vue'
import ModuleView from '@/views/admin/ModuleView.vue'
import TransactionView from '@/views/admin/TransactionView.vue'
import ReportView from '@/views/admin/ReportView.vue'
import MemberProductView from '@/views/admin/MemberProductView.vue'
import FlowView from '@/views/admin/FlowView.vue'
import StoreTerminalView from '@/views/admin/StoreTerminalView.vue'
import AccountView from '@/views/admin/AccountView.vue'
import SettlementView from '@/views/admin/SettlementView.vue'
import TransferView from '@/views/admin/TransferView.vue'
import ChannelView from '@/views/admin/ChannelView.vue'
import OrgSystemView from '@/views/admin/OrgSystemView.vue'
import OpenView from '@/views/admin/OpenView.vue'
import RiskView from '@/views/admin/RiskView.vue'
import CashierView from '@/views/store/CashierView.vue'
import StoreFlowView from '@/views/store/StoreFlowView.vue'
import StoreMemberView from '@/views/store/StoreMemberView.vue'
import StoreSettleView from '@/views/store/StoreSettleView.vue'
import StoreStaffView from '@/views/store/StoreStaffView.vue'
import StoreDeviceView from '@/views/store/StoreDeviceView.vue'
import PaySuccessView from '@/views/store/PaySuccessView.vue'

export interface AdminModule {
  key: string
  no: number
  label: string
  icon: string
  /** 进入该模块所需权限点（体验层；服务端每次访问重复校验） */
  permission: string
}

/** 后台 13 模块 → 权限点映射（名称按定稿模块导航，key/权限点不变） */
export const adminModules: AdminModule[] = [
  { key: 'dashboard', no: 1, label: '工作台', icon: '▦', permission: 'report:view' },
  { key: 'transaction', no: 2, label: '交易中心', icon: '▤', permission: 'transaction:order:view' },
  { key: 'channel', no: 3, label: '渠道中心', icon: '⛓', permission: 'channel:view' },
  { key: 'split', no: 4, label: '账户与分账', icon: '⦀', permission: 'split:rule:view' },
  { key: 'settlement', no: 5, label: '清结算中心', icon: '▣', permission: 'settle:report' },
  { key: 'transfer', no: 6, label: '转账付款', icon: '⇄', permission: 'transfer:view' },
  { key: 'store', no: 7, label: '门店与终端', icon: '⌂', permission: 'store:info:list' },
  { key: 'member', no: 8, label: '会员与商品', icon: '☷', permission: 'member:info:view' },
  { key: 'report', no: 9, label: '报表分析', icon: '▥', permission: 'report:view' },
  { key: 'risk', no: 10, label: '风控预警', icon: '⛨', permission: 'risk:rule:edit' },
  { key: 'open', no: 11, label: '开放平台', icon: '⊞', permission: 'open:app:view' },
  { key: 'system', no: 12, label: '组织与系统', icon: '⚙', permission: 'org:system:config' },
  { key: 'flow', no: 13, label: '业务流程说明', icon: '☰', permission: 'flow:definition:view' },
]

export interface StorePage {
  key: string
  label: string
  menuLabel: string
  no: number
  icon: string
  component: Component
  /** 进入该模块所需权限点 */
  permission: string
  /** 仅店长可见/可进（如本店流水） */
  managerOnly?: boolean
}

/** 门店终端六大模块：path / 标题 / 侧栏编号与图标 */
export const storePages: StorePage[] = [
  { key: 'cashier', permission: 'cashier:order:create', label: '工作台', menuLabel: '工作台', no: 1, icon: '▣', component: CashierView },
  { key: 'flow', permission: 'flow:view', label: '本店流水', menuLabel: '本店流水', no: 2, icon: '▤', component: StoreFlowView, managerOnly: true },
  { key: 'member', permission: 'member:info:view', label: '本店会员', menuLabel: '本店会员', no: 3, icon: '☺', component: StoreMemberView },
  { key: 'settle', permission: 'shift:summary:view', label: '交接班与交班记录', menuLabel: '交接班 · 交班记录', no: 4, icon: '♙', component: StoreSettleView },
  { key: 'staff', permission: 'staff:account:list', label: '本店店员', menuLabel: '本店店员', no: 5, icon: '☷', component: StoreStaffView },
  { key: 'device', permission: 'device:view', label: '终端设备', menuLabel: '终端设备', no: 6, icon: '⛶', component: StoreDeviceView },
]

/** 已落地的后台模块组件（其余仍走占位 ModuleView）。新增模块只在此追加，不改 adminModules 菜单定义。 */
const adminPageComponents: Record<string, Component> = {
  transaction: TransactionView,
  report: ReportView,
  member: MemberProductView,
  flow: FlowView,
  store: StoreTerminalView,
  channel: ChannelView,
  split: AccountView,
  settlement: SettlementView,
  transfer: TransferView,
  risk: RiskView,
  system: OrgSystemView,
  open: OpenView,
}

const adminChildren: RouteRecordRaw[] = adminModules.map((m, i) => ({
  path: i === 0 ? '' : m.key,
  name: `admin-${m.key}`,
  component: i === 0 ? DashboardView : (adminPageComponents[m.key] ?? ModuleView),
  meta: { title: m.label, menuKey: m.key },
}))

const storeChildren: RouteRecordRaw[] = storePages.map((p, i) => ({
  path: i === 0 ? '' : p.key,
  name: `store-${p.key}`,
  component: p.component,
  meta: { title: p.label, tabKey: p.key },
}))
// 支付成功独立页面：不属于六大菜单，支付完成后由收银台跳转进入
storeChildren.push({
  path: 'pay-success',
  name: 'store-pay-success',
  component: PaySuccessView,
  meta: { title: '支付成功' },
})

const routes: RouteRecordRaw[] = [
  { path: '/', redirect: '/site' },
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/website/LoginView.vue'),
    meta: { title: '登录' },
  },
  {
    path: '/site',
    component: () => import('@/layouts/WebsiteLayout.vue'),
    children: [
      {
        path: '',
        name: 'site-home',
        component: () => import('@/views/website/HomeView.vue'),
        meta: { title: '官网首页' },
      },
    ],
  },
  {
    path: '/admin',
    component: () => import('@/layouts/AdminLayout.vue'),
    children: adminChildren,
  },
  {
    path: '/store',
    component: () => import('@/layouts/StoreLayout.vue'),
    children: storeChildren,
  },
  { path: '/:pathMatch(.*)*', redirect: '/site' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

// 登录守卫：后台与门店需对应角色登录态，否则跳登录页并携带回跳地址
router.beforeEach((to) => {
  if (to.path.startsWith('/admin') && !hasAccess('admin')) {
    return { path: '/login', query: { role: 'admin', redirect: to.fullPath } }
  }
  if (to.path.startsWith('/store') && !hasAccess('store')) {
    return { path: '/login', query: { role: 'store', redirect: to.fullPath } }
  }
  // 本店流水仅店长可访问，店员直接输地址也回到工作台
  if (to.path.startsWith('/store/flow') && !isManager()) {
    return { path: '/store' }
  }
  return true
})

router.afterEach((to) => {
  const title = (to.meta.title as string) || ''
  document.title = title ? `${title} · 青禾支付云` : '青禾支付云'
})

export default router
