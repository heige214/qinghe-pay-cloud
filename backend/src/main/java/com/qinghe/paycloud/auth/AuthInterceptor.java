package com.qinghe.paycloud.auth;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.Result;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import java.io.IOException;
@Component
public class AuthInterceptor implements org.springframework.web.servlet.HandlerInterceptor {
    private final JwtUtil jwtUtil;
    private final AuthService authService;
    private final ObjectMapper objectMapper;
    public AuthInterceptor(JwtUtil jwtUtil, AuthService authService, ObjectMapper objectMapper) {
        this.jwtUtil=jwtUtil; this.authService=authService; this.objectMapper=objectMapper;
    }
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        com.qinghe.paycloud.common.TraceContext.begin();
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) return deny(response, ErrorCode.UNAUTHORIZED, "未登录或登录已过期");
        Claims claims;
        try { claims = jwtUtil.parse(header.substring(7).trim()); }
        catch (Exception e) { return deny(response, ErrorCode.UNAUTHORIZED, "登录已过期，请重新登录"); }
        String userId = claims.getSubject();
        String portal = claims.get("portal", String.class);
        Object pv = claims.get("permVersion");
        int permVersion = pv == null ? 1 : ((Number) pv).intValue();
        com.qinghe.paycloud.entity.StoreStaff ctx = authService.buildContext(userId, portal, permVersion);
        if (ctx == null) return deny(response, ErrorCode.UNAUTHORIZED, "权限已变更或账号停用，请重新登录");
        String headerPortal = request.getHeader("X-Portal");
        if (headerPortal != null && !headerPortal.isBlank() && !headerPortal.equalsIgnoreCase(portal)) {
            return deny(response, ErrorCode.PORTAL_MISMATCH, "X-Portal 与令牌端不匹配");
        }
        // 管理后台接口强制 ADMIN 端：门店（STORE）令牌即使持有相同权限点也不得访问 /api/v1/admin/**，
        // 防止门店 token 越端调用后台退款等资金接口。统一在拦截器拦截，覆盖所有后台接口（含后续新增）。
        // 04 账户与分账模块遵循契约 P1-1 未加 /admin 前缀，仍是后台接口，纳入 ADMIN 强制范围，
        // 使 STORE token 返回 20003（仅管理后台可访问），而非落到权限点校验返回 20002。
        String path = request.getRequestURI();
        if (path != null && !"ADMIN".equalsIgnoreCase(portal) && isAdminOnlyPath(path)) {
            return deny(response, ErrorCode.PORTAL_MISMATCH, "仅管理后台可访问");
        }
        AuthContext.set(ctx);
        return true;
    }
    /** 后台专属路径：/api/v1/admin/** + 04 账户与分账 + 05 清结算契约路径（无 admin 前缀）。 */
    private static boolean isAdminOnlyPath(String path) {
        if (path.startsWith("/api/v1/admin/")) return true;
        if (!path.startsWith("/api/v1/")) return false;
        String p = path.substring("/api/v1/".length());
        return p.equals("split-rules") || p.startsWith("split-rules/")
                || p.equals("accounts") || p.startsWith("accounts/")
                || p.equals("split-records") || p.startsWith("split-records/")
                || p.equals("account/overview")
                // 05 清结算：契约路径无 /admin 前缀，须纳入 ADMIN 强制范围，
                // 使 STORE token 返 20003（仅管理后台可访问）而非 20002。
                || p.equals("settlement-rules") || p.startsWith("settlement-rules/")
                || p.equals("settlement-batches") || p.startsWith("settlement-batches/")
                || p.equals("settlement-items") || p.startsWith("settlement-items/")
                || p.equals("settlements") || p.startsWith("settlements/")
                || p.equals("settlement/overview") || p.startsWith("settlement/exports")
                || p.equals("reconciliation-batches") || p.startsWith("reconciliation-batches/")
                || p.equals("reconciliation-diffs") || p.startsWith("reconciliation-diffs/")
                // 06 转账付款：契约路径无 /admin 前缀，须纳入 ADMIN 强制范围，
                // 使 STORE token 返 20003（仅管理后台可访问）而非 20002。
                || p.equals("transfers") || p.startsWith("transfers/")
                || p.equals("transfer-approvals") || p.startsWith("transfer-approvals/")
                || p.equals("transfer/dicts") || p.equals("transfer/overview")
                || p.equals("export-tasks") || p.startsWith("export-tasks/");
    }
    public void afterCompletion(HttpServletRequest r, HttpServletResponse s, Object h, Exception e) {
        AuthContext.clear();
        com.qinghe.paycloud.common.TraceContext.clear();
    }
    private boolean deny(HttpServletResponse response, int code, String message) throws IOException {
        response.setStatus(200);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(Result.error(code, message)));
        return false;
    }
}
