package com.qinghe.paycloud.common;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.entity.AuditLog;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.mapper.AuditLogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.Map;
@Service
public class AuditService {
    private final AuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;
    public AuditService(AuditLogMapper auditLogMapper, ObjectMapper objectMapper) {
        this.auditLogMapper = auditLogMapper; this.objectMapper = objectMapper;
    }
    public void record(String action, String targetType, String targetId, Map<String, Object> detail) {
        StoreStaff current = AuthContext.get();
        if (current == null) return;
        AuditLog log = new AuditLog();
        log.setTenantId(current.getTenantId());
        // 支付宝异步通知/定时补偿等系统内部触发无登录用户，按既有审计约定记为 SYSTEM
        String actorId = current.getId() == null || current.getId().isBlank() ? "SYSTEM" : current.getId();
        log.setStaffId(actorId);
        log.setAction(action);
        log.setTargetType(targetType);
        log.setTargetId(targetId);
        log.setPortal(current.getPortal() == null ? "STORE" : current.getPortal());
        log.setResult("SUCCESS");
        if (detail != null) {
            try { log.setDetail(objectMapper.writeValueAsString(detail)); } catch (Exception ignored) {}
        }
        log.setCreatedAt(LocalDateTime.now());
        auditLogMapper.insert(log);
    }
    /** 拒绝类审计（如 SoD 互斥命中 20005）：独立事务写入，不随业务异常回滚。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDenied(String action, String targetType, String targetId, String permission,
                             Map<String, Object> detail, String denyCode) {
        StoreStaff current = AuthContext.get();
        if (current == null) return;
        AuditLog log = new AuditLog();
        log.setTenantId(current.getTenantId());
        String actorId = current.getId() == null || current.getId().isBlank() ? "SYSTEM" : current.getId();
        log.setStaffId(actorId);
        log.setAction(action);
        log.setTargetType(targetType);
        log.setTargetId(targetId);
        log.setPortal(current.getPortal() == null ? "STORE" : current.getPortal());
        log.setPermission(permission);
        log.setResult("DENY");
        log.setDenyCode(denyCode);
        if (detail != null) {
            try { log.setDetail(objectMapper.writeValueAsString(detail)); } catch (Exception ignored) {}
        }
        log.setCreatedAt(LocalDateTime.now());
        auditLogMapper.insert(log);
    }
    public static void requireManager(StoreStaff staff, String message) {
        if (staff == null || !"manager".equals(staff.getRole())) throw new BizException(ErrorCode.FORBIDDEN, message);
    }
}
