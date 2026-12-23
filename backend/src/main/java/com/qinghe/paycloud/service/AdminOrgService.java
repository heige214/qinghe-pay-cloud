package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminOrgDtos.ApprovalGroupSaveReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.ApprovalGroupVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.ApprovalMemberVo;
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
import com.qinghe.paycloud.dto.AdminOrgDtos.SettingItem;
import com.qinghe.paycloud.dto.AdminOrgDtos.SettingSaveReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.SettingVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserCreateReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserRoleVo;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserRolesReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserStatusReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserUpdateReq;
import com.qinghe.paycloud.dto.AdminOrgDtos.UserVo;
import com.qinghe.paycloud.entity.AuditLog;
import com.qinghe.paycloud.entity.CompanyInvoiceSettings;
import com.qinghe.paycloud.entity.CompanySetting;
import com.qinghe.paycloud.entity.ComplianceDocument;
import com.qinghe.paycloud.entity.LoginLog;
import com.qinghe.paycloud.entity.NotificationTemplate;
import com.qinghe.paycloud.entity.Store;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.entity.SysApprovalGroup;
import com.qinghe.paycloud.entity.SysApprovalGroupMember;
import com.qinghe.paycloud.entity.SysPermission;
import com.qinghe.paycloud.entity.SysRole;
import com.qinghe.paycloud.entity.SysRolePermission;
import com.qinghe.paycloud.entity.SysSodConstraint;
import com.qinghe.paycloud.entity.SysUser;
import com.qinghe.paycloud.entity.SysUserRole;
import com.qinghe.paycloud.mapper.AuditLogMapper;
import com.qinghe.paycloud.mapper.CompanyInvoiceSettingsMapper;
import com.qinghe.paycloud.mapper.CompanySettingMapper;
import com.qinghe.paycloud.mapper.ComplianceDocumentMapper;
import com.qinghe.paycloud.mapper.LoginLogMapper;
import com.qinghe.paycloud.mapper.NotificationTemplateMapper;
import com.qinghe.paycloud.mapper.StoreMapper;
import com.qinghe.paycloud.mapper.SysApprovalGroupMapper;
import com.qinghe.paycloud.mapper.SysApprovalGroupMemberMapper;
import com.qinghe.paycloud.mapper.SysPermissionMapper;
import com.qinghe.paycloud.mapper.SysRoleMapper;
import com.qinghe.paycloud.mapper.SysRolePermissionMapper;
import com.qinghe.paycloud.mapper.SysSodConstraintMapper;
import com.qinghe.paycloud.mapper.SysUserMapper;
import com.qinghe.paycloud.mapper.SysUserRoleMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 管理后台 · 12 组织与系统业务：
 * 员工账号 / 角色与权限（只读）/ 审批组 / 开票设置 / 通知模板 / 合规资料 / 登录日志 / 审计日志 / 系统设置。
 * 系统级表（sys_user、sys_role、sys_user_role、sys_permission、sys_sod_constraint、sys_approval_group*、login_logs）
 * 被 TenantLineInnerInterceptor 忽略，查询与写入均显式带 tenant_id 校验。
 */
@Service
public class AdminOrgService {

    public static final String DEFAULT_PASSWORD = "123456";
    private static final List<String> SCOPE_TYPES = List.of("ALL_GROUP", "REGION", "PLATFORM_ENTITY", "STORE");
    private static final List<String> CHANNELS = List.of("SMS", "EMAIL", "WECOM");
    private static final List<String> LOGIN_RESULTS = List.of("SUCCESS", "FAIL", "ABNORMAL");
    private static final List<String> AUDIT_RESULTS = List.of("SUCCESS", "DENY");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SysUserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final SysPermissionMapper permissionMapper;
    private final SysSodConstraintMapper sodConstraintMapper;
    private final SysApprovalGroupMapper approvalGroupMapper;
    private final SysApprovalGroupMemberMapper approvalGroupMemberMapper;
    private final StoreMapper storeMapper;
    private final CompanyInvoiceSettingsMapper invoiceSettingsMapper;
    private final NotificationTemplateMapper notificationTemplateMapper;
    private final ComplianceDocumentMapper complianceDocumentMapper;
    private final LoginLogMapper loginLogMapper;
    private final AuditLogMapper auditLogMapper;
    private final CompanySettingMapper companySettingMapper;
    private final AuditService auditService;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AdminOrgService(SysUserMapper userMapper, SysUserRoleMapper userRoleMapper,
                           SysRoleMapper roleMapper, SysRolePermissionMapper rolePermissionMapper,
                           SysPermissionMapper permissionMapper, SysSodConstraintMapper sodConstraintMapper,
                           SysApprovalGroupMapper approvalGroupMapper,
                           SysApprovalGroupMemberMapper approvalGroupMemberMapper,
                           StoreMapper storeMapper, CompanyInvoiceSettingsMapper invoiceSettingsMapper,
                           NotificationTemplateMapper notificationTemplateMapper,
                           ComplianceDocumentMapper complianceDocumentMapper,
                           LoginLogMapper loginLogMapper, AuditLogMapper auditLogMapper,
                           CompanySettingMapper companySettingMapper, AuditService auditService) {
        this.userMapper = userMapper;
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.rolePermissionMapper = rolePermissionMapper;
        this.permissionMapper = permissionMapper;
        this.sodConstraintMapper = sodConstraintMapper;
        this.approvalGroupMapper = approvalGroupMapper;
        this.approvalGroupMemberMapper = approvalGroupMemberMapper;
        this.storeMapper = storeMapper;
        this.invoiceSettingsMapper = invoiceSettingsMapper;
        this.notificationTemplateMapper = notificationTemplateMapper;
        this.complianceDocumentMapper = complianceDocumentMapper;
        this.loginLogMapper = loginLogMapper;
        this.auditLogMapper = auditLogMapper;
        this.companySettingMapper = companySettingMapper;
        this.auditService = auditService;
    }

    // ==================== 员工账号 ====================

    public PageVo<UserVo> listUsers(String keyword, Integer status, Integer page, Integer pageSize) {
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        LambdaQueryWrapper<SysUser> w = new LambdaQueryWrapper<SysUser>().eq(SysUser::getTenantId, tenant);
        String kw = emptyToNull(keyword);
        if (kw != null) {
            w.and(x -> x.like(SysUser::getUsername, kw)
                    .or().like(SysUser::getRealName, kw)
                    .or().like(SysUser::getPhone, kw));
        }
        if (status != null) {
            if (status != 0 && status != 1) {
                throw new BizException(ErrorCode.BAD_REQUEST, "状态仅支持 0（停用）或 1（启用）");
            }
            w.eq(SysUser::getStatus, status);
        }
        w.orderByDesc(SysUser::getCreatedAt).orderByAsc(SysUser::getId);
        List<SysUser> users = userMapper.selectList(w);
        Map<String, SysRole> roleMap = allRoleMap();
        Map<String, List<SysUserRole>> grantsByUser = grantsByUser(tenant);
        Map<String, String> storeNames = storeNames();
        List<UserVo> all = new ArrayList<>();
        for (SysUser u : users) {
            List<SysUserRole> gs = grantsByUser.getOrDefault(u.getId(), List.of());
            boolean hasAdminRole = gs.stream().anyMatch(g -> {
                SysRole r = roleMap.get(g.getRoleId());
                return r != null && "ADMIN".equals(r.getPortal());
            });
            // 仅展示后台员工：有 ADMIN 端角色，或尚未分配任何角色（新建未授权账号）；纯门店角色归门店模块
            if (!gs.isEmpty() && !hasAdminRole) {
                continue;
            }
            all.add(userVo(u, gs, roleMap, storeNames));
        }
        return page(all, page, pageSize);
    }

    @Transactional
    public UserVo createUser(UserCreateReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        String username = required(req.username(), "登录账号不能为空", 64, "登录账号");
        String realName = required(req.realName(), "姓名不能为空", 64, "姓名");
        String phone = optionalText(req.phone(), 20, "手机号");
        Long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "登录账号已存在：" + username);
        }
        SysRole role = null;
        String roleId = emptyToNull(req.roleId());
        String scopeType = null;
        List<String> scopeIds = List.of();
        if (roleId != null) {
            role = requireAdminRole(roleId);
            scopeType = normalizeScopeType(req.scopeType());
            scopeIds = normalizeScopeIds(req.scopeIds());
            if (!"ALL_GROUP".equals(scopeType) && scopeIds.isEmpty()) {
                throw new BizException(ErrorCode.BAD_REQUEST, "非 ALL_GROUP 数据范围须提供 scopeIds");
            }
        }
        LocalDateTime now = LocalDateTime.now();
        SysUser user = new SysUser();
        user.setId(TimeUtil.newId("u"));
        user.setTenantId(tenant);
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(DEFAULT_PASSWORD));
        user.setRealName(realName);
        user.setPhone(phone);
        user.setStatus(1);
        user.setPermVersion(1);
        user.setCreatedAt(now);
        userMapper.insert(user);
        if (role != null) {
            insertGrant(tenant, user.getId(), roleId, scopeType, scopeIds, current.getId(), now);
        }
        audit("ORG_USER_CREATE", "user", user.getId(), detail(
                "username", username, "realName", realName, "phone", phone,
                "roleId", roleId, "scopeType", scopeType, "scopeIds", scopeIds));
        return userVo(user.getId());
    }

    @Transactional
    public UserVo updateUser(String id, UserUpdateReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        SysUser user = requireAdminEmployee(id, tenant);
        String realName = required(req.realName(), "姓名不能为空", 64, "姓名");
        String phone = optionalText(req.phone(), 20, "手机号");
        boolean resetPassword = Boolean.TRUE.equals(req.resetPassword());
        int permVersion = user.getPermVersion() == null ? 1 : user.getPermVersion();
        UpdateWrapper<SysUser> w = new UpdateWrapper<SysUser>()
                .eq("id", id)
                .eq("tenant_id", tenant)
                .set("real_name", realName)
                .set("phone", phone);
        if (resetPassword) {
            permVersion = permVersion + 1;
            w.set("password_hash", passwordEncoder.encode(DEFAULT_PASSWORD))
                    .set("perm_version", permVersion);
        }
        userMapper.update(null, w);
        audit("ORG_USER_UPDATE", "user", id, detail(
                "username", user.getUsername(), "realName", realName, "phone", phone,
                "resetPassword", resetPassword, "permVersion", permVersion));
        return userVo(id);
    }

    @Transactional
    public UserVo updateUserStatus(String id, UserStatusReq req) {
        Integer newStatus = req == null ? null : req.status();
        if (newStatus == null || (newStatus != 0 && newStatus != 1)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "状态仅支持 0（停用）或 1（启用）");
        }
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        SysUser target = requireAdminEmployee(id, tenant);
        int oldStatus = target.getStatus() == null ? 0 : target.getStatus();
        if (oldStatus == newStatus) {
            return userVo(id);
        }
        if (newStatus == 0) {
            if (isSuperAdmin(id, tenant) && countOtherEnabledSuperAdmins(id, tenant) == 0) {
                throw new BizException(ErrorCode.BAD_REQUEST, "不能停用最后一个启用的超级管理员");
            }
            if (id.equals(current.getId())) {
                throw new BizException(ErrorCode.BAD_REQUEST, "不能停用当前登录账号");
            }
        }
        int permVersion = (target.getPermVersion() == null ? 1 : target.getPermVersion()) + 1;
        userMapper.update(null, new UpdateWrapper<SysUser>()
                .eq("id", id)
                .eq("tenant_id", tenant)
                .set("status", newStatus)
                .set("perm_version", permVersion));
        audit(newStatus == 1 ? "ORG_USER_ENABLE" : "ORG_USER_DISABLE", "user", id, detail(
                "username", target.getUsername(), "status", newStatus, "permVersion", permVersion));
        return userVo(id);
    }

    @Transactional
    public UserVo updateUserRoles(String id, UserRolesReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        SysUser target = requireAdminEmployee(id, tenant);
        String roleId = required(req.roleId(), "角色不能为空", 32, "角色");
        SysRole role = roleMapper.selectById(roleId);
        if (role == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色不存在：" + roleId);
        }
        if (!"ADMIN".equals(role.getPortal())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "仅允许分配 ADMIN 端角色");
        }
        String scopeType = normalizeScopeType(req.scopeType());
        List<String> scopeIds = normalizeScopeIds(req.scopeIds());
        if (!"ALL_GROUP".equals(scopeType) && scopeIds.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "非 ALL_GROUP 数据范围须提供 scopeIds");
        }
        List<SysUserRole> existing = grantsOf(id, tenant);
        Map<String, SysRole> roleMap = allRoleMap();
        List<SysUserRole> adminGrants = existing.stream().filter(g -> {
            SysRole r = roleMap.get(g.getRoleId());
            return r != null && "ADMIN".equals(r.getPortal());
        }).toList();
        // 角色与数据范围均未变化：幂等返回，避免重复授权与误触发 SoD
        if (adminGrants.size() == 1) {
            SysUserRole g = adminGrants.get(0);
            boolean sameScope = scopeType.equalsIgnoreCase(g.getScopeType() == null ? "" : g.getScopeType())
                    && ("ALL_GROUP".equals(scopeType) || scopeIds.equals(parseScopeIds(g.getScopeIds())));
            if (roleId.equals(g.getRoleId()) && sameScope) {
                return userVo(id);
            }
        }
        // 保护最后一个启用超管不被移除超管角色
        if (isSuperAdmin(id, tenant) && !"SUPER_ADMIN".equals(roleId)
                && target.getStatus() != null && target.getStatus() == 1
                && countOtherEnabledSuperAdmins(id, tenant) == 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该账号是最后一个启用的超级管理员，不能移除其超级管理员角色");
        }
        // 变更后生效权限 = 新角色权限 ∪ 用户保留的非 ADMIN 角色权限
        Set<String> effectivePerms = new HashSet<>(permissionsOfRoles(List.of(roleId)));
        List<String> keptRoleIds = existing.stream()
                .map(SysUserRole::getRoleId)
                .filter(rid -> {
                    SysRole r = roleMap.get(rid);
                    return r != null && !"ADMIN".equals(r.getPortal());
                })
                .distinct()
                .toList();
        if (!keptRoleIds.isEmpty()) {
            effectivePerms.addAll(permissionsOfRoles(keptRoleIds));
        }
        List<String> conflicts = findSodConflicts(effectivePerms);
        if (!conflicts.isEmpty()) {
            Map<String, Object> denyDetail = detail(
                    "roleId", roleId, "roleName", role.getName(), "scopeType", scopeType,
                    "scopeIds", scopeIds, "conflicts", conflicts);
            auditService.recordDenied("ORG_ROLE_GRANT_DENIED", "user", id, "org:role:grant", denyDetail, "20005");
            throw new BizException(20005, "违反职责分离互斥约束：" + String.join("；", conflicts));
        }
        List<String> adminRoleIds = roleMap.values().stream()
                .filter(r -> "ADMIN".equals(r.getPortal()))
                .map(SysRole::getId)
                .toList();
        if (!adminRoleIds.isEmpty()) {
            userRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>()
                    .eq(SysUserRole::getTenantId, tenant)
                    .eq(SysUserRole::getUserId, id)
                    .in(SysUserRole::getRoleId, adminRoleIds));
        }
        LocalDateTime now = LocalDateTime.now();
        insertGrant(tenant, id, roleId, scopeType, scopeIds, current.getId(), now);
        int permVersion = (target.getPermVersion() == null ? 1 : target.getPermVersion()) + 1;
        userMapper.update(null, new UpdateWrapper<SysUser>()
                .eq("id", id)
                .eq("tenant_id", tenant)
                .set("perm_version", permVersion));
        audit("ORG_ROLE_GRANT", "user", id, detail(
                "username", target.getUsername(), "roleId", roleId, "roleName", role.getName(),
                "scopeType", scopeType, "scopeIds", scopeIds, "permVersion", permVersion));
        return userVo(id);
    }

    // ==================== 角色与权限（只读） ====================

    public List<RoleVo> listRoles(String portal) {
        LambdaQueryWrapper<SysRole> w = new LambdaQueryWrapper<>();
        String p = optionalEnum(portal, List.of("ADMIN", "STORE"), "所属端");
        if (p != null) {
            w.eq(SysRole::getPortal, p);
        }
        w.orderByAsc(SysRole::getPortal).orderByAsc(SysRole::getId);
        return roleMapper.selectList(w).stream()
                .map(this::roleVo)
                .toList();
    }

    public List<PermissionVo> rolePermissions(String id) {
        SysRole role = id == null || id.isBlank() ? null : roleMapper.selectById(id);
        if (role == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        List<SysRolePermission> rps = rolePermissionMapper.selectList(
                new LambdaQueryWrapper<SysRolePermission>().eq(SysRolePermission::getRoleId, id));
        if (rps.isEmpty()) {
            return List.of();
        }
        Set<String> permIds = rps.stream().map(SysRolePermission::getPermissionId).collect(Collectors.toSet());
        return permissionMapper.selectList(new LambdaQueryWrapper<SysPermission>()
                        .in(SysPermission::getId, permIds)
                        .orderByAsc(SysPermission::getModule)
                        .orderByAsc(SysPermission::getId))
                .stream().map(this::permissionVo).toList();
    }

    public List<PermissionGroupVo> listPermissionsGrouped() {
        List<SysPermission> all = permissionMapper.selectList(new LambdaQueryWrapper<SysPermission>()
                .orderByAsc(SysPermission::getModule)
                .orderByAsc(SysPermission::getId));
        Map<String, List<PermissionVo>> grouped = new LinkedHashMap<>();
        for (SysPermission p : all) {
            grouped.computeIfAbsent(p.getModule(), k -> new ArrayList<>()).add(permissionVo(p));
        }
        return grouped.entrySet().stream()
                .map(e -> new PermissionGroupVo(e.getKey(), e.getValue()))
                .toList();
    }

    // ==================== 审批组 ====================

    public List<ApprovalGroupVo> listApprovalGroups() {
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        List<SysApprovalGroup> groups = approvalGroupMapper.selectList(new LambdaQueryWrapper<SysApprovalGroup>()
                .eq(SysApprovalGroup::getTenantId, tenant)
                .orderByAsc(SysApprovalGroup::getLevel));
        if (groups.isEmpty()) {
            return List.of();
        }
        List<String> groupIds = groups.stream().map(SysApprovalGroup::getId).toList();
        List<SysApprovalGroupMember> links = approvalGroupMemberMapper.selectList(
                new LambdaQueryWrapper<SysApprovalGroupMember>()
                        .in(SysApprovalGroupMember::getGroupId, groupIds)
                        .orderByAsc(SysApprovalGroupMember::getUserId));
        Map<String, List<String>> membersByGroup = new LinkedHashMap<>();
        for (SysApprovalGroupMember link : links) {
            membersByGroup.computeIfAbsent(link.getGroupId(), k -> new ArrayList<>()).add(link.getUserId());
        }
        Map<String, SysUser> users = usersById(tenant);
        return groups.stream().map(g -> {
            List<ApprovalMemberVo> members = membersByGroup.getOrDefault(g.getId(), List.of()).stream()
                    .map(uid -> {
                        SysUser u = users.get(uid);
                        return new ApprovalMemberVo(uid,
                                u == null ? uid : u.getRealName(),
                                u == null ? null : u.getUsername(),
                                u == null ? null : u.getPhone());
                    }).toList();
            return new ApprovalGroupVo(g.getId(), g.getLevel() == null ? 0 : g.getLevel(),
                    g.getName(), g.getAmountMin() == null ? 0L : g.getAmountMin(), members);
        }).toList();
    }

    @Transactional
    public ApprovalGroupVo createApprovalGroup(ApprovalGroupSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        Integer level = req.level();
        if (level == null || level < 1 || level > 99) {
            throw new BizException(ErrorCode.BAD_REQUEST, "审批级别须为 1-99 的整数");
        }
        String name = required(req.name(), "审批组名称不能为空", 64, "审批组名称");
        long amountMin = req.amountMin() == null ? 0L : req.amountMin();
        if (amountMin < 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "金额下限不能为负数");
        }
        List<String> memberIds = validateMemberIds(tenant, req.memberIds());
        Long dup = approvalGroupMapper.selectCount(new LambdaQueryWrapper<SysApprovalGroup>()
                .eq(SysApprovalGroup::getTenantId, tenant)
                .eq(SysApprovalGroup::getLevel, level));
        if (dup != null && dup > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "审批级别已存在：L" + level);
        }
        SysApprovalGroup group = new SysApprovalGroup();
        group.setId(TimeUtil.newId("ag"));
        group.setTenantId(tenant);
        group.setLevel(level);
        group.setName(name);
        group.setAmountMin(amountMin);
        approvalGroupMapper.insert(group);
        syncGroupMembers(group.getId(), memberIds);
        audit("ORG_APPROVAL_GROUP_CREATE", "approval_group", group.getId(), detail(
                "level", level, "name", name, "amountMin", amountMin, "memberIds", memberIds));
        return groupVo(group, memberIds, usersById(tenant));
    }

    @Transactional
    public ApprovalGroupVo updateApprovalGroup(String id, ApprovalGroupSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        SysApprovalGroup group = requireApprovalGroup(id, tenant);
        Integer level = req.level();
        if (level == null || level < 1 || level > 99) {
            throw new BizException(ErrorCode.BAD_REQUEST, "审批级别须为 1-99 的整数");
        }
        String name = required(req.name(), "审批组名称不能为空", 64, "审批组名称");
        long amountMin = req.amountMin() == null ? 0L : req.amountMin();
        if (amountMin < 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "金额下限不能为负数");
        }
        List<String> memberIds = validateMemberIds(tenant, req.memberIds());
        Long dup = approvalGroupMapper.selectCount(new LambdaQueryWrapper<SysApprovalGroup>()
                .eq(SysApprovalGroup::getTenantId, tenant)
                .eq(SysApprovalGroup::getLevel, level)
                .ne(SysApprovalGroup::getId, id));
        if (dup != null && dup > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "审批级别已存在：L" + level);
        }
        approvalGroupMapper.update(null, new UpdateWrapper<SysApprovalGroup>()
                .eq("id", id)
                .eq("tenant_id", tenant)
                .set("level", level)
                .set("name", name)
                .set("amount_min", amountMin));
        syncGroupMembers(id, memberIds);
        audit("ORG_APPROVAL_GROUP_UPDATE", "approval_group", id, detail(
                "level", level, "name", name, "amountMin", amountMin, "memberIds", memberIds));
        group.setLevel(level);
        group.setName(name);
        group.setAmountMin(amountMin);
        return groupVo(group, memberIds, usersById(tenant));
    }

    @Transactional
    public void deleteApprovalGroup(String id) {
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        SysApprovalGroup group = requireApprovalGroup(id, tenant);
        approvalGroupMemberMapper.delete(new LambdaQueryWrapper<SysApprovalGroupMember>()
                .eq(SysApprovalGroupMember::getGroupId, id));
        approvalGroupMapper.delete(new LambdaQueryWrapper<SysApprovalGroup>()
                .eq(SysApprovalGroup::getId, id)
                .eq(SysApprovalGroup::getTenantId, tenant));
        audit("ORG_APPROVAL_GROUP_DELETE", "approval_group", id, detail(
                "level", group.getLevel(), "name", group.getName(), "amountMin", group.getAmountMin()));
    }

    // ==================== 开票设置 ====================

    public InvoiceSettingsVo getInvoiceSettings() {
        StoreStaff current = AuthContext.require();
        CompanyInvoiceSettings s = invoiceSettingsMapper.selectOne(new LambdaQueryWrapper<CompanyInvoiceSettings>()
                .eq(CompanyInvoiceSettings::getTenantId, current.getTenantId())
                .last("LIMIT 1"));
        return s == null ? null : invoiceVo(s);
    }

    @Transactional
    public InvoiceSettingsVo saveInvoiceSettings(InvoiceSettingsSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        String invoiceTitle = required(req.invoiceTitle(), "开票主体不能为空", 128, "开票主体");
        String taxNo = required(req.taxNo(), "税号不能为空", 64, "税号");
        String bankName = optionalText(req.bankName(), 128, "开户行");
        String bankAccount = optionalText(req.bankAccount(), 64, "银行账号");
        String bankAddress = optionalText(req.bankAddress(), 255, "开户地址");
        int taxRate = req.taxRate() == null ? 0 : req.taxRate();
        if (taxRate < 0 || taxRate > 10000) {
            throw new BizException(ErrorCode.BAD_REQUEST, "税率须为 0-10000 的万分比整数（600=6%）");
        }
        String invoiceFlow = optionalText(req.invoiceFlow(), 64, "开票流程");
        CompanyInvoiceSettings existing = invoiceSettingsMapper.selectOne(
                new LambdaQueryWrapper<CompanyInvoiceSettings>()
                        .eq(CompanyInvoiceSettings::getTenantId, tenant)
                        .last("LIMIT 1"));
        String id;
        if (existing != null) {
            id = existing.getId();
            invoiceSettingsMapper.update(null, new UpdateWrapper<CompanyInvoiceSettings>()
                    .eq("id", id)
                    .eq("tenant_id", tenant)
                    .set("invoice_title", invoiceTitle)
                    .set("tax_no", taxNo)
                    .set("bank_name", bankName)
                    .set("bank_account", bankAccount)
                    .set("bank_address", bankAddress)
                    .set("tax_rate", taxRate)
                    .set("invoice_flow", invoiceFlow)
                    .set("updated_by", current.getId()));
        } else {
            CompanyInvoiceSettings s = new CompanyInvoiceSettings();
            s.setId(TimeUtil.newId("inv"));
            s.setTenantId(tenant);
            s.setInvoiceTitle(invoiceTitle);
            s.setTaxNo(taxNo);
            s.setBankName(bankName);
            s.setBankAccount(bankAccount);
            s.setBankAddress(bankAddress);
            s.setTaxRate(taxRate);
            s.setInvoiceFlow(invoiceFlow);
            s.setUpdatedBy(current.getId());
            s.setCreatedAt(LocalDateTime.now());
            invoiceSettingsMapper.insert(s);
            id = s.getId();
        }
        audit("INVOICE_SETTINGS_UPDATE", "invoice_settings", id, detail(
                "invoiceTitle", invoiceTitle, "taxNo", taxNo, "taxRate", taxRate, "invoiceFlow", invoiceFlow));
        return invoiceVo(invoiceSettingsMapper.selectById(id));
    }

    // ==================== 通知模板 ====================

    public PageVo<NotificationTemplateVo> listNotificationTemplates(
            String channel, String triggerEvent, String keyword, Integer page, Integer pageSize) {
        LambdaQueryWrapper<NotificationTemplate> w = new LambdaQueryWrapper<>();
        String ch = optionalEnum(channel, CHANNELS, "通知渠道");
        if (ch != null) {
            w.eq(NotificationTemplate::getChannel, ch);
        }
        String ev = emptyToNull(triggerEvent);
        if (ev != null) {
            w.like(NotificationTemplate::getTriggerEvent, ev);
        }
        String kw = emptyToNull(keyword);
        if (kw != null) {
            w.and(x -> x.like(NotificationTemplate::getTriggerEvent, kw)
                    .or().like(NotificationTemplate::getContent, kw));
        }
        w.orderByDesc(NotificationTemplate::getCreatedAt).orderByDesc(NotificationTemplate::getId);
        List<NotificationTemplateVo> all = notificationTemplateMapper.selectList(w).stream()
                .map(this::notificationVo).toList();
        return page(all, page, pageSize);
    }

    @Transactional
    public NotificationTemplateVo createNotificationTemplate(NotificationTemplateSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String channel = requiredEnum(req.channel(), CHANNELS, "通知渠道");
        String triggerEvent = required(req.triggerEvent(), "触发事件不能为空", 64, "触发事件");
        String content = required(req.content(), "模板内容不能为空", 2000, "模板内容");
        int status = statusOrDefault(req.status(), 1, "模板状态");
        if (notificationDuplicate(channel, triggerEvent, null)) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "该渠道下触发事件模板已存在：" + channel + " / " + triggerEvent);
        }
        NotificationTemplate tpl = new NotificationTemplate();
        tpl.setId(TimeUtil.newId("nt"));
        tpl.setTenantId(current.getTenantId());
        tpl.setChannel(channel);
        tpl.setTriggerEvent(triggerEvent);
        tpl.setContent(content);
        tpl.setStatus(status);
        tpl.setCreatedAt(LocalDateTime.now());
        notificationTemplateMapper.insert(tpl);
        audit("NOTIFICATION_TEMPLATE_CREATE", "notification_template", tpl.getId(), detail(
                "channel", channel, "triggerEvent", triggerEvent, "status", status));
        return notificationVo(tpl);
    }

    @Transactional
    public NotificationTemplateVo updateNotificationTemplate(String id, NotificationTemplateSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        NotificationTemplate tpl = requireNotificationTemplate(id);
        String channel = requiredEnum(req.channel(), CHANNELS, "通知渠道");
        String triggerEvent = required(req.triggerEvent(), "触发事件不能为空", 64, "触发事件");
        String content = required(req.content(), "模板内容不能为空", 2000, "模板内容");
        int status = statusOrDefault(req.status(), 1, "模板状态");
        if (notificationDuplicate(channel, triggerEvent, id)) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "该渠道下触发事件模板已存在：" + channel + " / " + triggerEvent);
        }
        notificationTemplateMapper.update(null, new UpdateWrapper<NotificationTemplate>()
                .eq("id", id)
                .set("channel", channel)
                .set("trigger_event", triggerEvent)
                .set("content", content)
                .set("status", status));
        audit("NOTIFICATION_TEMPLATE_UPDATE", "notification_template", id, detail(
                "channel", channel, "triggerEvent", triggerEvent, "status", status));
        return notificationVo(requireNotificationTemplate(id));
    }

    @Transactional
    public void deleteNotificationTemplate(String id) {
        NotificationTemplate tpl = requireNotificationTemplate(id);
        notificationTemplateMapper.deleteById(id);
        audit("NOTIFICATION_TEMPLATE_DELETE", "notification_template", id, detail(
                "channel", tpl.getChannel(), "triggerEvent", tpl.getTriggerEvent()));
    }

    // ==================== 合规资料 ====================

    public PageVo<ComplianceDocumentVo> listComplianceDocuments(
            String docType, String keyword, Integer page, Integer pageSize) {
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        LambdaQueryWrapper<ComplianceDocument> w = new LambdaQueryWrapper<>();
        String dt = emptyToNull(docType);
        if (dt != null) {
            w.eq(ComplianceDocument::getDocType, dt);
        }
        String kw = emptyToNull(keyword);
        if (kw != null) {
            w.and(x -> x.like(ComplianceDocument::getFileName, kw).or().like(ComplianceDocument::getFileUrl, kw));
        }
        w.orderByDesc(ComplianceDocument::getCreatedAt).orderByDesc(ComplianceDocument::getId);
        Map<String, String> userNames = userNames(tenant);
        List<ComplianceDocumentVo> all = complianceDocumentMapper.selectList(w).stream()
                .map(d -> complianceVo(d, userNames)).toList();
        return page(all, page, pageSize);
    }

    @Transactional
    public ComplianceDocumentVo createComplianceDocument(ComplianceDocumentSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        String docType = required(req.docType(), "资料类型不能为空", 32, "资料类型");
        String fileName = required(req.fileName(), "文件名称不能为空", 128, "文件名称");
        String fileUrl = required(req.fileUrl(), "文件 URL 不能为空", 255, "文件 URL");
        LocalDate expireDate = parseDateOnly(req.expireDate());
        ComplianceDocument doc = new ComplianceDocument();
        doc.setId(TimeUtil.newId("cd"));
        doc.setTenantId(tenant);
        doc.setDocType(docType);
        doc.setFileName(fileName);
        doc.setFileUrl(fileUrl);
        doc.setExpireDate(expireDate);
        doc.setUploadedBy(current.getId());
        doc.setCreatedAt(LocalDateTime.now());
        complianceDocumentMapper.insert(doc);
        audit("COMPLIANCE_DOC_CREATE", "compliance_document", doc.getId(), detail(
                "docType", docType, "fileName", fileName, "fileUrl", fileUrl, "expireDate", TimeUtil.fmtDate(expireDate)));
        return complianceVo(doc, userNames(tenant));
    }

    @Transactional
    public void deleteComplianceDocument(String id) {
        StoreStaff current = AuthContext.require();
        ComplianceDocument doc = id == null || id.isBlank() ? null : complianceDocumentMapper.selectById(id);
        if (doc == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "合规资料不存在");
        }
        complianceDocumentMapper.deleteById(id);
        audit("COMPLIANCE_DOC_DELETE", "compliance_document", id, detail(
                "docType", doc.getDocType(), "fileName", doc.getFileName(), "fileUrl", doc.getFileUrl()));
    }

    // ==================== 登录日志 ====================

    public PageVo<LoginLogVo> listLoginLogs(String username, String result,
                                            String startDate, String endDate,
                                            Integer page, Integer pageSize) {
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        LambdaQueryWrapper<LoginLog> w = new LambdaQueryWrapper<LoginLog>()
                .eq(LoginLog::getTenantId, tenant);
        String uname = emptyToNull(username);
        if (uname != null) {
            w.like(LoginLog::getAccount, uname);
        }
        String res = optionalEnum(result, LOGIN_RESULTS, "登录结果");
        if (res != null) {
            w.eq(LoginLog::getResult, res);
        }
        LocalDateTime start = parseDayStart(startDate);
        LocalDateTime end = parseDayEnd(endDate);
        if (start != null && end != null && start.isAfter(end)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "开始日期不能晚于结束日期");
        }
        if (start != null) {
            w.ge(LoginLog::getCreatedAt, start);
        }
        if (end != null) {
            w.le(LoginLog::getCreatedAt, end);
        }
        w.orderByDesc(LoginLog::getCreatedAt).orderByDesc(LoginLog::getId);
        List<LoginLogVo> all = loginLogMapper.selectList(w).stream()
                .map(l -> new LoginLogVo(l.getId(), l.getAccount(), l.getStaffId(), l.getStoreId(),
                        l.getLoginMethod(), l.getResult(), l.getIp(), l.getUserAgent(),
                        TimeUtil.fmt(l.getCreatedAt())))
                .toList();
        return page(all, page, pageSize);
    }

    // ==================== 审计日志 ====================

    public PageVo<AuditLogVo> listAuditLogs(String actorId, String action, String resourceType, String result,
                                            String startDate, String endDate, Integer page, Integer pageSize) {
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        LambdaQueryWrapper<AuditLog> w = new LambdaQueryWrapper<AuditLog>()
                .eq(AuditLog::getTenantId, tenant);
        String actor = emptyToNull(actorId);
        if (actor != null) {
            w.eq(AuditLog::getStaffId, actor);
        }
        String act = emptyToNull(action);
        if (act != null) {
            w.like(AuditLog::getAction, act);
        }
        String rt = emptyToNull(resourceType);
        if (rt != null) {
            w.eq(AuditLog::getTargetType, rt);
        }
        String res = optionalEnum(result, AUDIT_RESULTS, "审计结果");
        if (res != null) {
            w.eq(AuditLog::getResult, res);
        }
        LocalDateTime start = parseDayStart(startDate);
        LocalDateTime end = parseDayEnd(endDate);
        if (start != null && end != null && start.isAfter(end)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "开始日期不能晚于结束日期");
        }
        if (start != null) {
            w.ge(AuditLog::getCreatedAt, start);
        }
        if (end != null) {
            w.le(AuditLog::getCreatedAt, end);
        }
        w.orderByDesc(AuditLog::getCreatedAt).orderByDesc(AuditLog::getId);
        List<AuditLog> rows = auditLogMapper.selectList(w);
        Map<String, String> userNames = userNames(tenant);
        List<AuditLogVo> all = rows.stream().map(l -> new AuditLogVo(
                l.getId(), l.getStaffId(),
                l.getStaffId() == null ? null : (userNames.getOrDefault(l.getStaffId(), l.getStaffId())),
                l.getPortal(), l.getAction(), l.getTargetType(), l.getTargetId(), l.getResult(),
                l.getDenyCode(), l.getPermission(), l.getIp(), l.getDetail(), TimeUtil.fmt(l.getCreatedAt())
        )).toList();
        return page(all, page, pageSize);
    }

    // ==================== 系统设置 ====================

    public List<SettingVo> getSettings() {
        StoreStaff current = AuthContext.require();
        return companySettingMapper.selectList(new LambdaQueryWrapper<CompanySetting>()
                        .eq(CompanySetting::getTenantId, current.getTenantId())
                        .orderByAsc(CompanySetting::getConfigKey))
                .stream().map(this::settingVo).toList();
    }

    @Transactional
    public List<SettingVo> saveSettings(SettingSaveReq req) {
        if (req == null || req.items() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        Set<String> seen = new LinkedHashSet<>();
        List<SettingItem> items = new ArrayList<>();
        for (SettingItem item : req.items()) {
            if (item == null) {
                continue;
            }
            String key = required(item.configKey(), "配置键不能为空", 64, "配置键");
            if (!seen.add(key)) {
                throw new BizException(ErrorCode.BAD_REQUEST, "配置键重复：" + key);
            }
            if (item.configValue() != null && item.configValue().length() > 2000) {
                throw new BizException(ErrorCode.BAD_REQUEST, "配置值长度不能超过 2000 个字符");
            }
            items.add(new SettingItem(key, item.configValue() == null ? null : item.configValue().trim()));
        }
        Map<String, CompanySetting> existing = companySettingMapper.selectList(
                        new LambdaQueryWrapper<CompanySetting>().eq(CompanySetting::getTenantId, tenant))
                .stream().collect(Collectors.toMap(CompanySetting::getConfigKey, s -> s, (a, b) -> a));
        LocalDateTime now = LocalDateTime.now();
        for (SettingItem item : items) {
            CompanySetting old = existing.get(item.configKey());
            if (old != null) {
                companySettingMapper.update(null, new UpdateWrapper<CompanySetting>()
                        .eq("id", old.getId())
                        .eq("tenant_id", tenant)
                        .set("config_value", item.configValue())
                        .set("updated_by", current.getId()));
            } else {
                CompanySetting s = new CompanySetting();
                s.setId(TimeUtil.newId("cs"));
                s.setTenantId(tenant);
                s.setConfigKey(item.configKey());
                s.setConfigValue(item.configValue());
                s.setUpdatedBy(current.getId());
                s.setCreatedAt(now);
                companySettingMapper.insert(s);
            }
        }
        audit("ORG_SETTINGS_UPDATE", "company_settings", tenant, detail(
                "configKeys", new ArrayList<>(seen), "count", items.size()));
        return getSettings();
    }

    // ==================== 内部辅助 ====================

    private Map<String, SysRole> allRoleMap() {
        return roleMapper.selectList(null).stream()
                .collect(Collectors.toMap(SysRole::getId, r -> r, (a, b) -> a));
    }

    private Map<String, List<SysUserRole>> grantsByUser(String tenant) {
        return userRoleMapper.selectList(new LambdaQueryWrapper<SysUserRole>()
                        .eq(SysUserRole::getTenantId, tenant))
                .stream().collect(Collectors.groupingBy(SysUserRole::getUserId));
    }

    private List<SysUserRole> grantsOf(String userId, String tenant) {
        return userRoleMapper.selectList(new LambdaQueryWrapper<SysUserRole>()
                .eq(SysUserRole::getTenantId, tenant)
                .eq(SysUserRole::getUserId, userId));
    }

    private Map<String, String> storeNames() {
        return storeMapper.selectList(null).stream()
                .collect(Collectors.toMap(Store::getId, s -> s.getName() == null ? s.getId() : s.getName(), (a, b) -> a));
    }

    private Map<String, SysUser> usersById(String tenant) {
        return userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getTenantId, tenant))
                .stream().collect(Collectors.toMap(SysUser::getId, u -> u, (a, b) -> a));
    }

    private Map<String, String> userNames(String tenant) {
        return usersById(tenant).values().stream()
                .collect(Collectors.toMap(SysUser::getId,
                        u -> u.getRealName() == null ? u.getUsername() : u.getRealName(), (a, b) -> a));
    }

    private SysUser requireUser(String id, String tenant) {
        SysUser u = id == null || id.isBlank() ? null : userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getId, id)
                .eq(SysUser::getTenantId, tenant));
        if (u == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "员工账号不存在");
        }
        return u;
    }

    /** 目标须为后台员工（纯门店角色账号请走门店与终端模块） */
    private SysUser requireAdminEmployee(String id, String tenant) {
        SysUser u = requireUser(id, tenant);
        List<SysUserRole> gs = grantsOf(u.getId(), tenant);
        if (gs.isEmpty()) {
            return u;
        }
        Map<String, SysRole> roleMap = allRoleMap();
        boolean hasAdminRole = gs.stream().anyMatch(g -> {
            SysRole r = roleMap.get(g.getRoleId());
            return r != null && "ADMIN".equals(r.getPortal());
        });
        if (!hasAdminRole) {
            throw new BizException(ErrorCode.BAD_REQUEST, "门店员工请在门店与终端模块管理");
        }
        return u;
    }

    private SysRole requireAdminRole(String roleId) {
        SysRole role = roleMapper.selectById(roleId);
        if (role == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色不存在：" + roleId);
        }
        if (!"ADMIN".equals(role.getPortal())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "仅允许分配 ADMIN 端角色：" + roleId);
        }
        return role;
    }

    private void insertGrant(String tenant, String userId, String roleId, String scopeType,
                             List<String> scopeIds, String grantedBy, LocalDateTime now) {
        SysUserRole grant = new SysUserRole();
        grant.setId(TimeUtil.newId("ur"));
        grant.setTenantId(tenant);
        grant.setUserId(userId);
        grant.setRoleId(roleId);
        grant.setScopeType(scopeType);
        grant.setScopeIds("ALL_GROUP".equals(scopeType) ? null : scopeIdsJson(scopeIds));
        grant.setGrantedBy(grantedBy);
        grant.setGrantedAt(now);
        userRoleMapper.insert(grant);
    }

    private boolean isSuperAdmin(String userId, String tenant) {
        Long n = userRoleMapper.selectCount(new LambdaQueryWrapper<SysUserRole>()
                .eq(SysUserRole::getTenantId, tenant)
                .eq(SysUserRole::getUserId, userId)
                .eq(SysUserRole::getRoleId, "SUPER_ADMIN"));
        return n != null && n > 0;
    }

    private long countOtherEnabledSuperAdmins(String excludeUserId, String tenant) {
        List<SysUser> activeUsers = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getTenantId, tenant)
                .eq(SysUser::getStatus, 1));
        Set<String> superUserIds = userRoleMapper.selectList(new LambdaQueryWrapper<SysUserRole>()
                        .eq(SysUserRole::getTenantId, tenant)
                        .eq(SysUserRole::getRoleId, "SUPER_ADMIN"))
                .stream().map(SysUserRole::getUserId).collect(Collectors.toSet());
        return activeUsers.stream()
                .filter(u -> !u.getId().equals(excludeUserId) && superUserIds.contains(u.getId()))
                .count();
    }

    private Set<String> permissionsOfRoles(List<String> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return new HashSet<>();
        }
        return rolePermissionMapper.selectList(new LambdaQueryWrapper<SysRolePermission>()
                        .in(SysRolePermission::getRoleId, roleIds))
                .stream().map(SysRolePermission::getPermissionId).collect(Collectors.toSet());
    }

    /** 按 sys_sod_constraint 校验互斥权限对（支持 % / _ 通配符），返回命中说明列表 */
    private List<String> findSodConflicts(Set<String> permissionIds) {
        List<SysSodConstraint> constraints = sodConstraintMapper.selectList(null);
        List<String> conflicts = new ArrayList<>();
        for (SysSodConstraint c : constraints) {
            if (matchesAny(c.getPermissionA(), permissionIds) && matchesAny(c.getPermissionB(), permissionIds)) {
                conflicts.add(c.getId() + "(" + c.getPermissionA() + " × " + c.getPermissionB() + ")");
            }
        }
        return conflicts;
    }

    private static boolean matchesAny(String pattern, Set<String> permissionIds) {
        if (pattern == null || pattern.isBlank()) {
            return false;
        }
        String p = pattern.trim();
        if (!p.contains("%") && !p.contains("_")) {
            return permissionIds.contains(p);
        }
        String regex = Arrays.stream(p.split("", -1))
                .map(ch -> {
                    if ("%".equals(ch)) return ".*";
                    if ("_".equals(ch)) return ".";
                    if ("\\^$.|?*+()[]{}".contains(ch)) return "\\" + ch;
                    return ch;
                })
                .collect(Collectors.joining());
        java.util.regex.Pattern compiled = java.util.regex.Pattern.compile(regex);
        return permissionIds.stream().anyMatch(perm -> compiled.matcher(perm).matches());
    }

    private String normalizeScopeType(String raw) {
        String v = emptyToNull(raw);
        if (v == null) {
            return "ALL_GROUP";
        }
        v = v.toUpperCase();
        if (!SCOPE_TYPES.contains(v)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "数据范围仅支持：" + String.join(" / ", SCOPE_TYPES));
        }
        return v;
    }

    private static List<String> normalizeScopeIds(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        return ids.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
    }

    private static List<String> parseScopeIds(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String s = raw.trim();
        if (s.startsWith("[")) {
            s = s.substring(1);
        }
        if (s.endsWith("]")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.isBlank()) {
            return List.of();
        }
        return Arrays.stream(s.split(","))
                .map(x -> x.trim().replaceAll("^\"|\"$", ""))
                .filter(x -> !x.isEmpty())
                .toList();
    }

    private static String scopeIdsJson(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return null;
        }
        return ids.stream()
                .map(s -> "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .collect(Collectors.joining(",", "[", "]"));
    }

    private List<String> validateMemberIds(String tenant, List<String> memberIds) {
        List<String> ids = normalizeScopeIds(memberIds);
        if (ids.isEmpty()) {
            return ids;
        }
        Map<String, SysUser> users = usersById(tenant);
        for (String uid : ids) {
            if (!users.containsKey(uid)) {
                throw new BizException(ErrorCode.BAD_REQUEST, "审批组成员不存在：" + uid);
            }
        }
        return ids;
    }

    private void syncGroupMembers(String groupId, List<String> memberIds) {
        approvalGroupMemberMapper.delete(new LambdaQueryWrapper<SysApprovalGroupMember>()
                .eq(SysApprovalGroupMember::getGroupId, groupId));
        for (String uid : memberIds) {
            SysApprovalGroupMember m = new SysApprovalGroupMember();
            m.setGroupId(groupId);
            m.setUserId(uid);
            approvalGroupMemberMapper.insert(m);
        }
    }

    private SysApprovalGroup requireApprovalGroup(String id, String tenant) {
        SysApprovalGroup g = id == null || id.isBlank() ? null : approvalGroupMapper.selectOne(
                new LambdaQueryWrapper<SysApprovalGroup>()
                        .eq(SysApprovalGroup::getId, id)
                        .eq(SysApprovalGroup::getTenantId, tenant));
        if (g == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "审批组不存在");
        }
        return g;
    }

    private ApprovalGroupVo groupVo(SysApprovalGroup g, List<String> memberIds, Map<String, SysUser> users) {
        List<ApprovalMemberVo> members = memberIds.stream().map(uid -> {
            SysUser u = users.get(uid);
            return new ApprovalMemberVo(uid,
                    u == null ? uid : u.getRealName(),
                    u == null ? null : u.getUsername(),
                    u == null ? null : u.getPhone());
        }).toList();
        return new ApprovalGroupVo(g.getId(), g.getLevel() == null ? 0 : g.getLevel(),
                g.getName(), g.getAmountMin() == null ? 0L : g.getAmountMin(), members);
    }

    private boolean notificationDuplicate(String channel, String triggerEvent, String excludeId) {
        LambdaQueryWrapper<NotificationTemplate> w = new LambdaQueryWrapper<NotificationTemplate>()
                .eq(NotificationTemplate::getChannel, channel)
                .eq(NotificationTemplate::getTriggerEvent, triggerEvent);
        if (excludeId != null) {
            w.ne(NotificationTemplate::getId, excludeId);
        }
        Long n = notificationTemplateMapper.selectCount(w);
        return n != null && n > 0;
    }

    private NotificationTemplate requireNotificationTemplate(String id) {
        NotificationTemplate tpl = id == null || id.isBlank() ? null : notificationTemplateMapper.selectById(id);
        if (tpl == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "通知模板不存在");
        }
        return tpl;
    }

    private UserVo userVo(String id) {
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        SysUser u = requireUser(id, tenant);
        List<SysUserRole> gs = grantsOf(id, tenant);
        return userVo(u, gs, allRoleMap(), storeNames());
    }

    private UserVo userVo(SysUser u, List<SysUserRole> grants, Map<String, SysRole> roleMap,
                          Map<String, String> storeNames) {
        List<UserRoleVo> roles = grants.stream().map(g -> {
            SysRole r = roleMap.get(g.getRoleId());
            if (r == null) {
                return null;
            }
            return new UserRoleVo(g.getRoleId(), r.getName(), r.getPortal(),
                    g.getScopeType(), parseScopeIds(g.getScopeIds()));
        }).filter(Objects::nonNull).toList();
        return new UserVo(
                u.getId(), u.getUsername(), u.getRealName(), u.getPhone(),
                u.getStatus() == null ? 0 : u.getStatus(),
                u.getStoreId(),
                u.getStoreId() == null ? null : storeNames.get(u.getStoreId()),
                u.getPermVersion() == null ? 1 : u.getPermVersion(),
                TimeUtil.fmt(u.getLastLoginAt()), TimeUtil.fmt(u.getCreatedAt()), roles);
    }

    private RoleVo roleVo(SysRole r) {
        return new RoleVo(r.getId(), r.getName(), r.getPortal(),
                r.getIsBuiltin() != null && r.getIsBuiltin() == 1,
                r.getDescription(), TimeUtil.fmt(r.getCreatedAt()));
    }

    private PermissionVo permissionVo(SysPermission p) {
        return new PermissionVo(p.getId(), p.getModule(), p.getName(),
                p.getIsFund() != null && p.getIsFund() == 1,
                p.getIsSensitive() != null && p.getIsSensitive() == 1,
                p.getDescription());
    }

    private InvoiceSettingsVo invoiceVo(CompanyInvoiceSettings s) {
        return new InvoiceSettingsVo(s.getId(), s.getInvoiceTitle(), s.getTaxNo(),
                s.getBankName(), s.getBankAccount(), s.getBankAddress(),
                s.getTaxRate() == null ? 0 : s.getTaxRate(), s.getInvoiceFlow(),
                s.getUpdatedBy(), TimeUtil.fmt(s.getCreatedAt()));
    }

    private NotificationTemplateVo notificationVo(NotificationTemplate t) {
        return new NotificationTemplateVo(t.getId(), t.getChannel(), t.getTriggerEvent(), t.getContent(),
                t.getStatus() == null ? 0 : t.getStatus(), TimeUtil.fmt(t.getCreatedAt()));
    }

    private ComplianceDocumentVo complianceVo(ComplianceDocument d, Map<String, String> userNames) {
        return new ComplianceDocumentVo(d.getId(), d.getDocType(), d.getFileName(), d.getFileUrl(),
                TimeUtil.fmtDate(d.getExpireDate()), d.getUploadedBy(),
                d.getUploadedBy() == null ? null : userNames.getOrDefault(d.getUploadedBy(), d.getUploadedBy()),
                TimeUtil.fmt(d.getCreatedAt()));
    }

    private SettingVo settingVo(CompanySetting s) {
        return new SettingVo(s.getId(), s.getConfigKey(), s.getConfigValue(), s.getUpdatedBy(),
                TimeUtil.fmt(s.getCreatedAt()));
    }

    private static LocalDate parseDateOnly(String raw) {
        String s = emptyToNull(raw);
        if (s == null) {
            return null;
        }
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (Exception e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "日期格式应为 yyyy-MM-dd");
        }
    }

    private static LocalDateTime parseDayStart(String raw) {
        return parseDay(raw, false);
    }

    private static LocalDateTime parseDayEnd(String raw) {
        return parseDay(raw, true);
    }

    private static LocalDateTime parseDay(String raw, boolean endOfDay) {
        String s = emptyToNull(raw);
        if (s == null) {
            return null;
        }
        try {
            String normalized = s.replace('T', ' ');
            if (normalized.length() >= 19) {
                return LocalDateTime.parse(normalized.substring(0, 19), DATE_TIME);
            }
            LocalDate d = LocalDate.parse(normalized);
            return endOfDay ? d.atTime(23, 59, 59) : d.atStartOfDay();
        } catch (Exception e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "日期格式应为 yyyy-MM-dd");
        }
    }

    private static int statusOrDefault(Integer status, int defaultValue, String label) {
        if (status == null) {
            return defaultValue;
        }
        if (status != 0 && status != 1) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "仅支持 0（停用）或 1（启用）");
        }
        return status;
    }

    private static String requiredEnum(String raw, List<String> allowed, String label) {
        String v = emptyToNull(raw);
        if (v == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "不能为空");
        }
        v = v.toUpperCase();
        if (!allowed.contains(v)) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "仅支持：" + String.join(" / ", allowed));
        }
        return v;
    }

    private static String optionalEnum(String raw, List<String> allowed, String label) {
        String v = emptyToNull(raw);
        if (v == null) {
            return null;
        }
        v = v.toUpperCase();
        if (!allowed.contains(v)) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "仅支持：" + String.join(" / ", allowed));
        }
        return v;
    }

    private static String required(String raw, String emptyMsg, int maxLen, String label) {
        String v = emptyToNull(raw);
        if (v == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, emptyMsg);
        }
        if (v.length() > maxLen) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "长度不能超过 " + maxLen + " 个字符");
        }
        return v;
    }

    private static String optionalText(String raw, int maxLen, String label) {
        String v = emptyToNull(raw);
        if (v == null) {
            return null;
        }
        if (v.length() > maxLen) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "长度不能超过 " + maxLen + " 个字符");
        }
        return v;
    }

    private static String emptyToNull(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        return v.isEmpty() ? null : v;
    }

    /** 内存分页（项目未注册 MyBatis-Plus 分页插件）。 */
    private static <T> PageVo<T> page(List<T> all, Integer page, Integer pageSize) {
        int p = page == null || page < 1 ? 1 : page;
        int size = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 100);
        int from = (int) Math.min((long) (p - 1) * size, all.size());
        int to = (int) Math.min((long) from + size, all.size());
        List<T> rows = all.isEmpty() ? List.of() : new ArrayList<>(all.subList(from, to));
        return new PageVo<>(rows, all.size(), p, size);
    }

    private void audit(String action, String targetType, String targetId, Map<String, Object> detail) {
        auditService.record(action, targetType, targetId, detail);
    }

    private static Map<String, Object> detail(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }
}
