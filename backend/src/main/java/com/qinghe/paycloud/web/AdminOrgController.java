package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.dto.AdminOrgDtos.ApprovalGroupSaveReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.ApprovalGroupVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.AuditLogVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.ComplianceDocumentSaveReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.ComplianceDocumentVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.InvoiceSettingsSaveReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.InvoiceSettingsVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.LoginLogVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.NotificationTemplateSaveReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.NotificationTemplateVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.PageVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.PermissionGroupVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.PermissionVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.RoleVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.SettingSaveReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.SettingVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserCreateReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserRolesReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserStatusReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserUpdateReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserVo;
import com.qinghe.paycloud.service.AdminOrgService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 管理后台 · 12 组织与系统（员工账号 / 角色权限 / 审批组 / 开票 / 通知模板 / 合规资料 / 日志 / 设置）。 */
@RestController
@RequestMapping("/api/v1/admin/org")
public class AdminOrgController {

    private final AdminOrgService adminOrgService;

    public AdminOrgController(AdminOrgService adminOrgService) {
        this.adminOrgService = adminOrgService;
    }

    // ---------------- 员工账号 ----------------

    @GetMapping("/users")
    @RequirePermission("org:user:list")
    public Result<PageVo<UserVo>> users(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminOrgService.listUsers(keyword, status, page, pageSize));
    }

    @PostMapping("/users")
    @RequirePermission("org:user:create")
    public Result<UserVo> createUser(@RequestBody UserCreateReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.createUser(req));
    }

    @PutMapping("/users/{id}")
    @RequirePermission("org:user:update")
    public Result<UserVo> updateUser(@PathVariable String id, @RequestBody UserUpdateReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.updateUser(id, req));
    }

    @PatchMapping("/users/{id}/status")
    @RequirePermission("org:user:disable")
    public Result<UserVo> updateUserStatus(@PathVariable String id, @RequestBody UserStatusReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.updateUserStatus(id, req));
    }

    @PutMapping("/users/{id}/roles")
    @RequirePermission("org:role:grant")
    public Result<UserVo> updateUserRoles(@PathVariable String id, @RequestBody UserRolesReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.updateUserRoles(id, req));
    }

    // ---------------- 角色与权限（只读） ----------------

    @GetMapping("/roles")
    @RequirePermission("org:role:grant")
    public Result<List<RoleVo>> roles(@RequestParam(required = false) String portal) {
        requireAdminPortal();
        return Result.ok(adminOrgService.listRoles(portal));
    }

    @GetMapping("/roles/{id}/permissions")
    @RequirePermission("org:role:grant")
    public Result<List<PermissionVo>> rolePermissions(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminOrgService.rolePermissions(id));
    }

    @GetMapping("/permissions")
    @RequirePermission("org:role:grant")
    public Result<List<PermissionGroupVo>> permissions() {
        requireAdminPortal();
        return Result.ok(adminOrgService.listPermissionsGrouped());
    }

    // ---------------- 审批组 ----------------

    @GetMapping("/approval-groups")
    @RequirePermission("org:approval:manage")
    public Result<List<ApprovalGroupVo>> approvalGroups() {
        requireAdminPortal();
        return Result.ok(adminOrgService.listApprovalGroups());
    }

    @PostMapping("/approval-groups")
    @RequirePermission("org:approval:manage")
    public Result<ApprovalGroupVo> createApprovalGroup(@RequestBody ApprovalGroupSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.createApprovalGroup(req));
    }

    @PutMapping("/approval-groups/{id}")
    @RequirePermission("org:approval:manage")
    public Result<ApprovalGroupVo> updateApprovalGroup(@PathVariable String id,
                                                       @RequestBody ApprovalGroupSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.updateApprovalGroup(id, req));
    }

    @DeleteMapping("/approval-groups/{id}")
    @RequirePermission("org:approval:manage")
    public Result<Void> deleteApprovalGroup(@PathVariable String id) {
        requireAdminPortal();
        adminOrgService.deleteApprovalGroup(id);
        return Result.ok();
    }

    // ---------------- 开票设置 ----------------

    @GetMapping("/invoice-settings")
    @RequirePermission("system:invoice:view")
    public Result<InvoiceSettingsVo> invoiceSettings() {
        requireAdminPortal();
        return Result.ok(adminOrgService.getInvoiceSettings());
    }

    @PutMapping("/invoice-settings")
    @RequirePermission("system:invoice:edit")
    public Result<InvoiceSettingsVo> saveInvoiceSettings(@RequestBody InvoiceSettingsSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.saveInvoiceSettings(req));
    }

    // ---------------- 通知模板 ----------------

    @GetMapping("/notification-templates")
    @RequirePermission("system:notification:view")
    public Result<PageVo<NotificationTemplateVo>> notificationTemplates(
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String triggerEvent,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminOrgService.listNotificationTemplates(
                channel, triggerEvent, keyword, page, pageSize));
    }

    @PostMapping("/notification-templates")
    @RequirePermission("system:notification:edit")
    public Result<NotificationTemplateVo> createNotificationTemplate(@RequestBody NotificationTemplateSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.createNotificationTemplate(req));
    }

    @PutMapping("/notification-templates/{id}")
    @RequirePermission("system:notification:edit")
    public Result<NotificationTemplateVo> updateNotificationTemplate(
            @PathVariable String id, @RequestBody NotificationTemplateSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.updateNotificationTemplate(id, req));
    }

    @DeleteMapping("/notification-templates/{id}")
    @RequirePermission("system:notification:edit")
    public Result<Void> deleteNotificationTemplate(@PathVariable String id) {
        requireAdminPortal();
        adminOrgService.deleteNotificationTemplate(id);
        return Result.ok();
    }

    // ---------------- 合规资料 ----------------

    @GetMapping("/compliance-documents")
    @RequirePermission("system:compliance:view")
    public Result<PageVo<ComplianceDocumentVo>> complianceDocuments(
            @RequestParam(required = false) String docType,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminOrgService.listComplianceDocuments(docType, keyword, page, pageSize));
    }

    @PostMapping("/compliance-documents")
    @RequirePermission("system:compliance:edit")
    public Result<ComplianceDocumentVo> createComplianceDocument(@RequestBody ComplianceDocumentSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.createComplianceDocument(req));
    }

    @DeleteMapping("/compliance-documents/{id}")
    @RequirePermission("system:compliance:edit")
    public Result<Void> deleteComplianceDocument(@PathVariable String id) {
        requireAdminPortal();
        adminOrgService.deleteComplianceDocument(id);
        return Result.ok();
    }

    // ---------------- 登录日志 ----------------

    @GetMapping("/login-logs")
    @RequirePermission("system:login:log:view")
    public Result<PageVo<LoginLogVo>> loginLogs(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminOrgService.listLoginLogs(
                username, result, startDate, endDate, page, pageSize));
    }

    // ---------------- 审计日志 ----------------

    @GetMapping("/audit-logs")
    @RequirePermission("audit:log:view")
    public Result<PageVo<AuditLogVo>> auditLogs(
            @RequestParam(required = false) String actorId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String resourceType,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminOrgService.listAuditLogs(
                actorId, action, resourceType, result, startDate, endDate, page, pageSize));
    }

    // ---------------- 系统设置 ----------------

    @GetMapping("/settings")
    @RequirePermission("org:system:config")
    public Result<List<SettingVo>> settings() {
        requireAdminPortal();
        return Result.ok(adminOrgService.getSettings());
    }

    @PutMapping("/settings")
    @RequirePermission("org:system:config")
    public Result<List<SettingVo>> saveSettings(@RequestBody SettingSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminOrgService.saveSettings(req));
    }

    /** 管理后台接口仅允许 ADMIN 端访问（AuthInterceptor 已统一拦截，此处二次校验）。 */
    private static void requireAdminPortal() {
        if (!"ADMIN".equals(AuthContext.require().getPortal())) {
            throw new BizException(ErrorCode.PORTAL_MISMATCH, "仅管理后台可访问");
        }
    }
}
