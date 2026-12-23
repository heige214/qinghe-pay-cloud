/**
 * 管理后台 · 12 组织与系统接口封装。
 * 对应后端 AdminOrgController：/api/v1/admin/org/*。
 * 时间字符串统一 yyyy-MM-dd HH:mm:ss，日期 yyyy-MM-dd。
 */
import { http } from './http'

export interface AdminOrgPage<T> {
  list: T[]
  total: number
  page: number
  pageSize: number
}

// ---------------- 员工账号 ----------------

export interface OrgUserRole {
  roleId: string
  roleName: string
  portal: string
  scopeType: string
  scopeIds: string[]
}

export interface OrgUserItem {
  id: string
  username: string
  realName: string
  phone?: string | null
  status: number
  storeId?: string | null
  storeName?: string | null
  permVersion: number
  lastLoginAt?: string | null
  createdAt?: string | null
  roles: OrgUserRole[]
}

export interface OrgUserCreatePayload {
  username: string
  realName: string
  phone?: string | null
  roleId?: string | null
  scopeType?: string
  scopeIds?: string[]
}

export interface OrgUserUpdatePayload {
  realName: string
  phone?: string | null
  resetPassword?: boolean
}

export interface OrgUserRolesPayload {
  roleId: string
  scopeType: string
  scopeIds?: string[]
}

export interface OrgUserQuery {
  keyword?: string
  status?: number | ''
  page?: number
  pageSize?: number
}

// ---------------- 角色与权限 ----------------

export interface OrgRoleItem {
  id: string
  name: string
  portal: string
  isBuiltin: boolean
  description?: string | null
  createdAt?: string | null
}

export interface OrgPermissionItem {
  id: string
  module: string
  name: string
  isFund: boolean
  isSensitive: boolean
  description?: string | null
}

export interface OrgPermissionGroup {
  module: string
  permissions: OrgPermissionItem[]
}

// ---------------- 审批组 ----------------

export interface OrgApprovalMember {
  userId: string
  userName: string
  username?: string | null
  phone?: string | null
}

export interface OrgApprovalGroup {
  id: string
  level: number
  name: string
  /** 金额下限，单位分 */
  amountMin: number
  members: OrgApprovalMember[]
}

export interface OrgApprovalGroupPayload {
  level: number
  name: string
  /** 金额下限，单位分 */
  amountMin: number
  memberIds: string[]
}

// ---------------- 开票设置 ----------------

export interface OrgInvoiceSettings {
  id?: string
  invoiceTitle: string
  taxNo: string
  bankName?: string | null
  bankAccount?: string | null
  bankAddress?: string | null
  /** 万分比整数，600 = 6% */
  taxRate: number
  invoiceFlow?: string | null
  updatedBy?: string | null
  createdAt?: string | null
}

export interface OrgInvoiceSettingsPayload {
  invoiceTitle: string
  taxNo: string
  bankName?: string | null
  bankAccount?: string | null
  bankAddress?: string | null
  /** 万分比整数，600 = 6% */
  taxRate: number
  invoiceFlow?: string | null
}

// ---------------- 通知模板 ----------------

export interface OrgNotificationItem {
  id: string
  channel: string
  triggerEvent: string
  content: string
  status: number
  createdAt?: string | null
}

export interface OrgNotificationPayload {
  channel: string
  triggerEvent: string
  content: string
  status?: number
}

export interface OrgNotificationQuery {
  channel?: string
  triggerEvent?: string
  keyword?: string
  page?: number
  pageSize?: number
}

// ---------------- 合规资料 ----------------

export interface OrgComplianceItem {
  id: string
  docType: string
  fileName: string
  fileUrl: string
  expireDate?: string | null
  uploadedBy?: string | null
  uploadedByName?: string | null
  createdAt?: string | null
}

export interface OrgCompliancePayload {
  docType: string
  fileName: string
  fileUrl: string
  expireDate?: string | null
}

export interface OrgComplianceQuery {
  docType?: string
  keyword?: string
  page?: number
  pageSize?: number
}

// ---------------- 日志 ----------------

export interface OrgLoginLogItem {
  id: string
  username: string
  userId?: string | null
  storeId?: string | null
  loginMethod?: string | null
  result: string
  ip?: string | null
  userAgent?: string | null
  createdAt: string
}

export interface OrgLoginLogQuery {
  username?: string
  result?: string
  startDate?: string
  endDate?: string
  page?: number
  pageSize?: number
}

export interface OrgAuditLogItem {
  id: number
  actorId?: string | null
  actorName?: string | null
  portal?: string | null
  action: string
  resourceType?: string | null
  resourceId?: string | null
  result: string
  denyCode?: string | null
  permission?: string | null
  ip?: string | null
  detail?: string | null
  createdAt: string
}

export interface OrgAuditLogQuery {
  actorId?: string
  action?: string
  resourceType?: string
  result?: string
  startDate?: string
  endDate?: string
  page?: number
  pageSize?: number
}

// ---------------- 系统设置 ----------------

export interface OrgSettingItem {
  id: string
  configKey: string
  configValue?: string | null
  updatedBy?: string | null
  createdAt?: string | null
}

export interface OrgSettingSaveItem {
  configKey: string
  configValue: string | null
}

function withQuery(path: string, params: object): string {
  const sp = new URLSearchParams()
  Object.entries(params).forEach(([key, value]) => {
    if (value === undefined || value === null) return
    const text = String(value).trim()
    if (text !== '') sp.set(key, text)
  })
  const query = sp.toString()
  return query ? `${path}?${query}` : path
}

// ---------------- 员工账号 ----------------

export function fetchOrgUsers(params: OrgUserQuery = {}): Promise<AdminOrgPage<OrgUserItem>> {
  return http<AdminOrgPage<OrgUserItem>>(
    withQuery('/admin/org/users', {
      keyword: params.keyword,
      status: params.status === '' ? undefined : params.status,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function createOrgUser(payload: OrgUserCreatePayload): Promise<OrgUserItem> {
  return http<OrgUserItem>('/admin/org/users', { method: 'POST', body: payload })
}

export function updateOrgUser(id: string, payload: OrgUserUpdatePayload): Promise<OrgUserItem> {
  return http<OrgUserItem>(`/admin/org/users/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function updateOrgUserStatus(id: string, status: number): Promise<OrgUserItem> {
  return http<OrgUserItem>(`/admin/org/users/${encodeURIComponent(id)}/status`, {
    method: 'PATCH',
    body: { status },
  })
}

export function updateOrgUserRoles(id: string, payload: OrgUserRolesPayload): Promise<OrgUserItem> {
  return http<OrgUserItem>(`/admin/org/users/${encodeURIComponent(id)}/roles`, {
    method: 'PUT',
    body: payload,
  })
}

// ---------------- 角色与权限 ----------------

export function fetchOrgRoles(portal?: string): Promise<OrgRoleItem[]> {
  return http<OrgRoleItem[]>(withQuery('/admin/org/roles', { portal }))
}

export function fetchOrgRolePermissions(roleId: string): Promise<OrgPermissionItem[]> {
  return http<OrgPermissionItem[]>(`/admin/org/roles/${encodeURIComponent(roleId)}/permissions`)
}

export function fetchOrgPermissions(): Promise<OrgPermissionGroup[]> {
  return http<OrgPermissionGroup[]>('/admin/org/permissions')
}

// ---------------- 审批组 ----------------

export function fetchApprovalGroups(): Promise<OrgApprovalGroup[]> {
  return http<OrgApprovalGroup[]>('/admin/org/approval-groups')
}

export function createApprovalGroup(payload: OrgApprovalGroupPayload): Promise<OrgApprovalGroup> {
  return http<OrgApprovalGroup>('/admin/org/approval-groups', { method: 'POST', body: payload })
}

export function updateApprovalGroup(
  id: string,
  payload: OrgApprovalGroupPayload,
): Promise<OrgApprovalGroup> {
  return http<OrgApprovalGroup>(`/admin/org/approval-groups/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function deleteApprovalGroup(id: string): Promise<void> {
  return http<void>(`/admin/org/approval-groups/${encodeURIComponent(id)}`, { method: 'DELETE' })
}

// ---------------- 开票设置 ----------------

export function fetchInvoiceSettings(): Promise<OrgInvoiceSettings | null> {
  return http<OrgInvoiceSettings | null>('/admin/org/invoice-settings')
}

export function saveInvoiceSettings(payload: OrgInvoiceSettingsPayload): Promise<OrgInvoiceSettings> {
  return http<OrgInvoiceSettings>('/admin/org/invoice-settings', { method: 'PUT', body: payload })
}

// ---------------- 通知模板 ----------------

export function fetchNotificationTemplates(
  params: OrgNotificationQuery = {},
): Promise<AdminOrgPage<OrgNotificationItem>> {
  return http<AdminOrgPage<OrgNotificationItem>>(
    withQuery('/admin/org/notification-templates', {
      channel: params.channel,
      triggerEvent: params.triggerEvent,
      keyword: params.keyword,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function createNotificationTemplate(
  payload: OrgNotificationPayload,
): Promise<OrgNotificationItem> {
  return http<OrgNotificationItem>('/admin/org/notification-templates', {
    method: 'POST',
    body: payload,
  })
}

export function updateNotificationTemplate(
  id: string,
  payload: OrgNotificationPayload,
): Promise<OrgNotificationItem> {
  return http<OrgNotificationItem>(`/admin/org/notification-templates/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function deleteNotificationTemplate(id: string): Promise<void> {
  return http<void>(`/admin/org/notification-templates/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })
}

// ---------------- 合规资料 ----------------

export function fetchComplianceDocuments(
  params: OrgComplianceQuery = {},
): Promise<AdminOrgPage<OrgComplianceItem>> {
  return http<AdminOrgPage<OrgComplianceItem>>(
    withQuery('/admin/org/compliance-documents', {
      docType: params.docType,
      keyword: params.keyword,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function createComplianceDocument(
  payload: OrgCompliancePayload,
): Promise<OrgComplianceItem> {
  return http<OrgComplianceItem>('/admin/org/compliance-documents', {
    method: 'POST',
    body: payload,
  })
}

export function deleteComplianceDocument(id: string): Promise<void> {
  return http<void>(`/admin/org/compliance-documents/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })
}

// ---------------- 日志 ----------------

export function fetchLoginLogs(params: OrgLoginLogQuery = {}): Promise<AdminOrgPage<OrgLoginLogItem>> {
  return http<AdminOrgPage<OrgLoginLogItem>>(
    withQuery('/admin/org/login-logs', {
      username: params.username,
      result: params.result,
      startDate: params.startDate,
      endDate: params.endDate,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

export function fetchAuditLogs(params: OrgAuditLogQuery = {}): Promise<AdminOrgPage<OrgAuditLogItem>> {
  return http<AdminOrgPage<OrgAuditLogItem>>(
    withQuery('/admin/org/audit-logs', {
      actorId: params.actorId,
      action: params.action,
      resourceType: params.resourceType,
      result: params.result,
      startDate: params.startDate,
      endDate: params.endDate,
      page: params.page,
      pageSize: params.pageSize,
    }),
  )
}

// ---------------- 系统设置 ----------------

export function fetchOrgSettings(): Promise<OrgSettingItem[]> {
  return http<OrgSettingItem[]>('/admin/org/settings')
}

export function saveOrgSettings(items: OrgSettingSaveItem[]): Promise<OrgSettingItem[]> {
  return http<OrgSettingItem[]>('/admin/org/settings', { method: 'PUT', body: { items } })
}
