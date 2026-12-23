package com.qinghe.paycloud.dto;

import java.util.List;

/**
 * 管理后台 · 12 组织与系统 DTO（员工 / 角色权限 / 审批组 / 开票 / 通知模板 / 合规资料 / 日志 / 设置）。
 * 时间字符串统一 yyyy-MM-dd HH:mm:ss，日期 yyyy-MM-dd；列表统一返回 {list,total,page,pageSize}。
 */
public final class AdminOrgDtos {

    private AdminOrgDtos() {
    }

    /** 通用分页返回 */
    public record PageVo<T>(List<T> list, long total, int page, int pageSize) {
    }

    // ---------------- 员工账号 ----------------

    /** 员工角色授予项 */
    public record UserRoleVo(
            String roleId,
            String roleName,
            String portal,
            String scopeType,
            List<String> scopeIds
    ) {
    }

    /** 后台员工列表项 / 详情 */
    public record UserVo(
            String id,
            String username,
            String realName,
            String phone,
            int status,
            String storeId,
            String storeName,
            int permVersion,
            String lastLoginAt,
            String createdAt,
            List<UserRoleVo> roles
    ) {
    }

    /** 新建后台员工请求体（初始密码固定 123456） */
    public record UserCreateReq(
            String username,
            String realName,
            String phone,
            String roleId,
            String scopeType,
            List<String> scopeIds
    ) {
    }

    /** 编辑后台员工请求体；resetPassword=true 时重置密码为 123456 并递增 permVersion */
    public record UserUpdateReq(String realName, String phone, Boolean resetPassword) {
    }

    /** 员工启停请求体 */
    public record UserStatusReq(Integer status) {
    }

    /** 分配角色请求体 */
    public record UserRolesReq(String roleId, String scopeType, List<String> scopeIds) {
    }

    // ---------------- 角色与权限（只读） ----------------

    public record RoleVo(
            String id,
            String name,
            String portal,
            boolean isBuiltin,
            String description,
            String createdAt
    ) {
    }

    public record PermissionVo(
            String id,
            String module,
            String name,
            boolean isFund,
            boolean isSensitive,
            String description
    ) {
    }

    public record PermissionGroupVo(String module, List<PermissionVo> permissions) {
    }

    // ---------------- 审批组 ----------------

    public record ApprovalMemberVo(String userId, String userName, String username, String phone) {
    }

    public record ApprovalGroupVo(
            String id,
            int level,
            String name,
            long amountMin,
            List<ApprovalMemberVo> members
    ) {
    }

    public record ApprovalGroupSaveReq(Integer level, String name, Long amountMin, List<String> memberIds) {
    }

    // ---------------- 开票设置 ----------------

    /** 开票设置；taxRate 为万分比整数（600 = 6%） */
    public record InvoiceSettingsVo(
            String id,
            String invoiceTitle,
            String taxNo,
            String bankName,
            String bankAccount,
            String bankAddress,
            int taxRate,
            String invoiceFlow,
            String updatedBy,
            String createdAt
    ) {
    }

    public record InvoiceSettingsSaveReq(
            String invoiceTitle,
            String taxNo,
            String bankName,
            String bankAccount,
            String bankAddress,
            Integer taxRate,
            String invoiceFlow
    ) {
    }

    // ---------------- 通知模板 ----------------

    public record NotificationTemplateVo(
            String id,
            String channel,
            String triggerEvent,
            String content,
            int status,
            String createdAt
    ) {
    }

    public record NotificationTemplateSaveReq(
            String channel,
            String triggerEvent,
            String content,
            Integer status
    ) {
    }

    // ---------------- 合规资料 ----------------

    public record ComplianceDocumentVo(
            String id,
            String docType,
            String fileName,
            String fileUrl,
            String expireDate,
            String uploadedBy,
            String uploadedByName,
            String createdAt
    ) {
    }

    public record ComplianceDocumentSaveReq(String docType, String fileName, String fileUrl, String expireDate) {
    }

    // ---------------- 日志 ----------------

    public record LoginLogVo(
            String id,
            String username,
            String userId,
            String storeId,
            String loginMethod,
            String result,
            String ip,
            String userAgent,
            String createdAt
    ) {
    }

    public record AuditLogVo(
            Long id,
            String actorId,
            String actorName,
            String portal,
            String action,
            String resourceType,
            String resourceId,
            String result,
            String denyCode,
            String permission,
            String ip,
            String detail,
            String createdAt
    ) {
    }

    // ---------------- 系统设置 ----------------

    public record SettingVo(
            String id,
            String configKey,
            String configValue,
            String updatedBy,
            String createdAt
    ) {
    }

    public record SettingItem(String configKey, String configValue) {
    }

    public record SettingSaveReq(List<SettingItem> items) {
    }
}
