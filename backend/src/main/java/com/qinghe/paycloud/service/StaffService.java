package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.StoreDtos.ShiftInfoVo;
import com.qinghe.paycloud.dto.StoreDtos.StaffStatusReq;
import com.qinghe.paycloud.dto.StoreDtos.StaffVo;
import com.qinghe.paycloud.entity.Shift;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.entity.SysUserRole;
import com.qinghe.paycloud.mapper.ShiftMapper;
import com.qinghe.paycloud.mapper.StoreStaffMapper;
import com.qinghe.paycloud.mapper.SysUserRoleMapper;
import com.qinghe.paycloud.staff.dto.StaffRegisterRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Map;

/**
 * 本店店员：查看、店长开通账号（门店终端「注册」入口）、启停、设为当班并开启新班次。
 */
@Service
public class StaffService {

    public static final String DEFAULT_PASSWORD = "123456";

    private final StoreStaffMapper staffMapper;
    private final ShiftMapper shiftMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final ShiftService shiftService;
    private final AuditService auditService;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public StaffService(StoreStaffMapper staffMapper, ShiftMapper shiftMapper, SysUserRoleMapper userRoleMapper,
                        ShiftService shiftService, AuditService auditService) {
        this.staffMapper = staffMapper;
        this.shiftMapper = shiftMapper;
        this.userRoleMapper = userRoleMapper;
        this.shiftService = shiftService;
        this.auditService = auditService;
    }

    /** 店长与店员都可看本店全量名单（本店范围）；店员视图手机号脱敏，写操作由权限点强制拦截 */
    public List<StaffVo> list() {
        StoreStaff current = AuthContext.require();
        Shift active = findActiveShift(current.getStoreId());
        String onDutyId = active == null ? null : active.getCashierId();
        Set<String> managerIds = managerUserIds();
        boolean manager = managerIds.contains(current.getId());
        LambdaQueryWrapper<StoreStaff> q = new LambdaQueryWrapper<StoreStaff>()
                .eq(StoreStaff::getStoreId, current.getStoreId())
                .orderByAsc(StoreStaff::getCreatedAt)
                .orderByAsc(StoreStaff::getId);
        if (!manager) q.eq(StoreStaff::getStatus, 1); // 店员只读视图不展示已停用账号
        List<StoreStaff> staff = staffMapper.selectList(q);
        return staff.stream().map(s -> toVo(s, s.getId().equals(onDutyId), manager, managerIds.contains(s.getId()))).toList();
    }

    /** 从 sys_user_role 取 STORE_MANAGER 用户集合（v1.3 角色真源） */
    private Set<String> managerUserIds() {
        return userRoleMapper.selectList(new LambdaQueryWrapper<SysUserRole>()
                        .eq(SysUserRole::getRoleId, "STORE_MANAGER"))
                .stream().map(SysUserRole::getUserId).collect(Collectors.toSet());
    }

    /** 手机号脱敏：保留前3后4，中间打码 */
    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) return phone;
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    @Transactional
    public StaffVo registerClerk(StaffRegisterRequest request) {
        StoreStaff current = AuthContext.require();
        AuditService.requireManager(current, "仅店长可开通店员账号");
        String name = request.name().trim();
        String phone = request.phone().trim();
        Long exists = staffMapper.selectCount(new LambdaQueryWrapper<StoreStaff>().eq(StoreStaff::getPhone, phone));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.PHONE_EXISTS, "该手机号已存在");
        }
        // 门店端用手机号登录：sys_user.username 必须同时写入并与手机号一致（unique(tenant_id, username) 兜底）
        Long usernameExists = staffMapper.selectCount(new LambdaQueryWrapper<StoreStaff>()
                .eq(StoreStaff::getTenantId, current.getTenantId())
                .eq(StoreStaff::getUsername, phone));
        if (usernameExists != null && usernameExists > 0) {
            throw new BizException(ErrorCode.PHONE_EXISTS, "该手机号已存在");
        }
        LocalDateTime now = LocalDateTime.now();
        StoreStaff staff = new StoreStaff();
        staff.setId(TimeUtil.newId("st"));
        staff.setTenantId(current.getTenantId());
        staff.setStoreId(current.getStoreId());
        staff.setName(name);
        staff.setPhone(phone);
        staff.setUsername(phone);
        staff.setPasswordHash(passwordEncoder.encode(DEFAULT_PASSWORD));
        staff.setRole("clerk");
        staff.setShiftName("早班");
        staff.setStatus(1);
        staff.setCreatedAt(now);
        staffMapper.insert(staff);
        // 写入门店店员角色授权（v1.3 角色真源），否则新账号登录后拿不到任何权限
        SysUserRole grant = new SysUserRole();
        grant.setId(TimeUtil.newId("ur"));
        grant.setTenantId(current.getTenantId());
        grant.setUserId(staff.getId());
        grant.setRoleId("STORE_CLERK");
        grant.setScopeType("STORE");
        grant.setScopeIds("[\"" + current.getStoreId() + "\"]");
        grant.setGrantedBy(current.getId());
        grant.setGrantedAt(now);
        userRoleMapper.insert(grant);
        auditService.record("STAFF_CREATE", "staff", staff.getId(), Map.of("name", name, "phone", phone, "role", "clerk"));
        return toVo(staff, false);
    }

    @Transactional
    public StaffVo updateStatus(String id, StaffStatusReq req) {
        StoreStaff current = AuthContext.require();
        AuditService.requireManager(current, "仅店长可启用或停用店员");
        StoreStaff target = requireStaff(current.getStoreId(), id);
        if ("manager".equals(target.getRole())) {
            throw new BizException(ErrorCode.FORBIDDEN, "店长账号由组织与系统管理");
        }
        boolean active = req == null || !Boolean.FALSE.equals(req.active());
        if (!active) {
            Shift shift = findActiveShift(current.getStoreId());
            if (shift != null && target.getId().equals(shift.getCashierId())) {
                throw new BizException(30024, "当班收银员不可停用，请先完成交班");
            }
        }
        target.setStatus(active ? 1 : 0);
        staffMapper.updateById(target);
        auditService.record(active ? "STAFF_ENABLE" : "STAFF_DISABLE", "staff", target.getId(),
                Map.of("name", target.getName()));
        Shift shift = findActiveShift(current.getStoreId());
        return toVo(target, shift != null && target.getId().equals(shift.getCashierId()));
    }

    /** 设为当班收银员并开启新班次：已有进行中的班次时禁止换人 */
    @Transactional
    public ShiftInfoVo setOnDuty(String id) {
        StoreStaff current = AuthContext.require();
        AuditService.requireManager(current, "仅店长可设置当班收银员");
        StoreStaff target = requireStaff(current.getStoreId(), id);
        if (target.getStatus() == null || target.getStatus() != 1) {
            throw new BizException(30025, "该店员不可当班");
        }
        Shift active = findActiveShift(current.getStoreId());
        if (active != null) {
            boolean stale = active.getStartedAt() != null
                    && active.getStartedAt().toLocalDate().isBefore(LocalDate.now());
            if (stale) {
                // 跨日未交班次：允许店长重新指定当班，先按原自然日归档旧班次再开启今日新班次
                shiftService.closeStaleAsManager(active, current.getId());
            } else if (target.getId().equals(active.getCashierId())) {
                throw new BizException(30022, target.getName() + " 已是当班收银员");
            } else {
                StoreStaff oldCashier = staffMapper.selectById(active.getCashierId());
                String oldName = oldCashier == null ? "当前收银员" : oldCashier.getName();
                throw new BizException(30023, "当前班次（" + oldName + "）尚未交班，请先由本人确认交班后再指定新当班收银员");
            }
        }
        LocalDateTime now = LocalDateTime.now();
        Shift shift = new Shift();
        shift.setId(TimeUtil.newId("sh"));
        shift.setStoreId(current.getStoreId());
        shift.setCashierId(target.getId());
        shift.setStartedAt(now);
        shift.setStatus("OPEN");
        shift.setOrderCount(0);
        shift.setReceivedAmount(0L);
        shift.setRefundAmount(0L);
        shiftMapper.insert(shift);
        auditService.record("STAFF_SET_ON_DUTY", "staff", target.getId(), Map.of("name", target.getName()));
        return new ShiftInfoVo(shift.getId(), target.getId(), target.getName(), TimeUtil.fmt(now), 0);
    }

    private StoreStaff requireStaff(String storeId, String id) {
        StoreStaff staff = staffMapper.selectById(id);
        if (staff == null || !storeId.equals(staff.getStoreId())) {
            throw new BizException(30026, "店员不存在");
        }
        return staff;
    }

    private Shift findActiveShift(String storeId) {
        return shiftMapper.selectOne(new LambdaQueryWrapper<Shift>()
                .eq(Shift::getStoreId, storeId)
                .eq(Shift::getStatus, "OPEN")
                .orderByDesc(Shift::getStartedAt)
                .last("limit 1"));
    }

    private StaffVo toVo(StoreStaff s, boolean onDuty) { return toVo(s, onDuty, true, "manager".equals(s.getRole())); }

    private StaffVo toVo(StoreStaff s, boolean onDuty, boolean viewerManager, boolean isManager) {
        return new StaffVo(
                s.getId(), s.getName(), viewerManager ? s.getPhone() : maskPhone(s.getPhone()),
                isManager ? "manager" : "clerk",
                (s.getStatus() != null && s.getStatus() == 1) ? "active" : "disabled",
                onDuty,
                s.getShiftName(),
                TimeUtil.fmt(s.getCreatedAt())
        );
    }
}
