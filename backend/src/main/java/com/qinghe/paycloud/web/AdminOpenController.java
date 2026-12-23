package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.dto.AdminOpenDtos.ApiKeyCreateReq;
import com.qinghe.paycloud.dto.AdminOpenDtos.ApiKeyCreatedVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.ApiKeyVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenAppCreateReq;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenAppSecretVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenAppStatusReq;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenAppVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenCallLogVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.PageVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.WebhookSaveReq;
import com.qinghe.paycloud.dto.AdminOpenDtos.WebhookVo;
import com.qinghe.paycloud.service.AdminOpenService;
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

/** 管理后台 · 11 开放平台（应用 / API 密钥 / Webhook / 调用日志）。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminOpenController {

    private final AdminOpenService adminOpenService;

    public AdminOpenController(AdminOpenService adminOpenService) {
        this.adminOpenService = adminOpenService;
    }

    // ---------------- 应用 ----------------

    @GetMapping("/open-apps")
    @RequirePermission("open:app:view")
    public Result<PageVo<OpenAppVo>> apps(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminOpenService.listApps(keyword, status, page, pageSize));
    }

    @PostMapping("/open-apps")
    @RequirePermission("open:app:create")
    public Result<OpenAppSecretVo> createApp(@RequestBody OpenAppCreateReq req) {
        requireAdminPortal();
        return Result.ok(adminOpenService.createApp(req));
    }

    @PatchMapping("/open-apps/{id}/status")
    @RequirePermission("open:app:create")
    public Result<OpenAppVo> updateAppStatus(@PathVariable String id, @RequestBody OpenAppStatusReq req) {
        requireAdminPortal();
        return Result.ok(adminOpenService.updateAppStatus(id, req));
    }

    @PostMapping("/open-apps/{id}/rotate-secret")
    @RequirePermission("open:key:rotate")
    public Result<OpenAppSecretVo> rotateSecret(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminOpenService.rotateAppSecret(id));
    }

    // ---------------- API 密钥 ----------------

    @GetMapping("/open-apps/{id}/keys")
    @RequirePermission("open:app:view")
    public Result<List<ApiKeyVo>> keys(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminOpenService.listKeys(id));
    }

    @PostMapping("/open-apps/{id}/keys")
    @RequirePermission("open:key:create")
    public Result<ApiKeyCreatedVo> createKey(@PathVariable String id, @RequestBody ApiKeyCreateReq req) {
        requireAdminPortal();
        return Result.ok(adminOpenService.createKey(id, req));
    }

    // ---------------- Webhook ----------------

    @GetMapping("/open-apps/{id}/webhook")
    @RequirePermission("open:webhook:view")
    public Result<WebhookVo> webhook(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminOpenService.getWebhook(id));
    }

    @PutMapping("/open-apps/{id}/webhook")
    @RequirePermission("open:webhook:edit")
    public Result<WebhookVo> saveWebhook(@PathVariable String id, @RequestBody WebhookSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminOpenService.saveWebhook(id, req));
    }

    // ---------------- 调用日志 ----------------

    @GetMapping("/open-call-logs")
    @RequirePermission("open:call:log:view")
    public Result<PageVo<OpenCallLogVo>> callLogs(
            @RequestParam(required = false) String apiKeyId,
            @RequestParam(required = false) String endpoint,
            @RequestParam(required = false) Integer statusCode,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminOpenService.listCallLogs(
                apiKeyId, endpoint, statusCode, startDate, endDate, page, pageSize));
    }

    /** 管理后台接口仅允许 ADMIN 端访问（AuthInterceptor 已统一拦截，此处二次校验）。 */
    private static void requireAdminPortal() {
        if (!"ADMIN".equals(AuthContext.require().getPortal())) {
            throw new BizException(ErrorCode.PORTAL_MISMATCH, "仅管理后台可访问");
        }
    }
}
