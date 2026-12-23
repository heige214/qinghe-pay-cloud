package com.qinghe.paycloud.auth;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.entity.StoreStaff;
public final class AuthContext {
    private static final ThreadLocal<StoreStaff> HOLDER = new ThreadLocal<>();
    private AuthContext() {}
    public static void set(StoreStaff u) { HOLDER.set(u); }
    public static StoreStaff get() { return HOLDER.get(); }
    public static StoreStaff require() {
        StoreStaff u = HOLDER.get();
        if (u == null) throw new BizException(ErrorCode.UNAUTHORIZED, "未登录或登录已过期");
        return u;
    }
    public static void clear() { HOLDER.remove(); }

    /**
     * 系统内部场景（支付宝异步通知、定时查单补偿）在已确定订单所属租户后绑定上下文，
     * 使后续所有 SQL 仍由 SQL 层租户拦截器强制带上正确的 tenant_id，结束后立即清理。
     */
    public static void runWithTenant(String tenantId, Runnable action) {
        StoreStaff ctx = new StoreStaff();
        ctx.setId("SYSTEM");
        ctx.setTenantId(tenantId);
        ctx.setPortal("ADMIN");
        set(ctx);
        try {
            action.run();
        } finally {
            clear();
        }
    }
}
