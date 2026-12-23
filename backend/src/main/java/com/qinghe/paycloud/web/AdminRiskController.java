package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.dto.AdminRiskDtos.PageVo;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskAlertAckReq;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskAlertVo;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskListSaveReq;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskListVo;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskRuleSaveReq;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskRuleStatusReq;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskRuleVo;
import com.qinghe.paycloud.service.AdminRiskService;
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

/** 管理后台 · 10 风控预警（规则 / 预警事件 / 黑白名单）。 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminRiskController {

    private final AdminRiskService adminRiskService;

    public AdminRiskController(AdminRiskService adminRiskService) {
        this.adminRiskService = adminRiskService;
    }

    // ---------------- 风控规则 ----------------

    @GetMapping("/risk-rules")
    @RequirePermission("risk:rule:edit")
    public Result<PageVo<RiskRuleVo>> rules(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String alertLevel,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminRiskService.listRules(keyword, status, alertLevel, page, pageSize));
    }

    @PostMapping("/risk-rules")
    @RequirePermission("risk:rule:edit")
    public Result<RiskRuleVo> createRule(@RequestBody RiskRuleSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminRiskService.createRule(req));
    }

    @PutMapping("/risk-rules/{id}")
    @RequirePermission("risk:rule:edit")
    public Result<RiskRuleVo> updateRule(@PathVariable String id, @RequestBody RiskRuleSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminRiskService.updateRule(id, req));
    }

    @PatchMapping("/risk-rules/{id}/status")
    @RequirePermission("risk:rule:edit")
    public Result<RiskRuleVo> updateRuleStatus(@PathVariable String id, @RequestBody RiskRuleStatusReq req) {
        requireAdminPortal();
        return Result.ok(adminRiskService.updateRuleStatus(id, req));
    }

    @DeleteMapping("/risk-rules/{id}")
    @RequirePermission("risk:rule:edit")
    public Result<Void> deleteRule(@PathVariable String id) {
        requireAdminPortal();
        adminRiskService.deleteRule(id);
        return Result.ok();
    }

    // ---------------- 风控预警 ----------------

    @GetMapping("/risk-alerts")
    @RequirePermission("risk:event:view")
    public Result<PageVo<RiskAlertVo>> alerts(
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String handleStatus,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminRiskService.listAlerts(
                level, handleStatus, startDate, endDate, keyword, page, pageSize));
    }

    @GetMapping("/risk-alerts/{id}")
    @RequirePermission("risk:event:view")
    public Result<RiskAlertVo> alertDetail(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminRiskService.alertDetail(id));
    }

    @PostMapping("/risk-alerts/{id}/ack")
    @RequirePermission("risk:alert:ack")
    public Result<RiskAlertVo> ackAlert(@PathVariable String id,
                                        @RequestBody(required = false) RiskAlertAckReq req) {
        requireAdminPortal();
        return Result.ok(adminRiskService.ackAlert(id, req));
    }

    @PostMapping("/risk-alerts/{id}/freeze")
    @RequirePermission("risk:account:freeze")
    public Result<RiskAlertVo> freezeAlert(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminRiskService.freezeAlert(id));
    }

    // ---------------- 黑白名单 ----------------

    @GetMapping("/risk-lists")
    @RequirePermission("risk:list:view")
    public Result<PageVo<RiskListVo>> lists(
            @RequestParam(required = false) String listType,
            @RequestParam(required = false) String objectType,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminRiskService.listLists(listType, objectType, keyword, page, pageSize));
    }

    @PostMapping("/risk-lists")
    @RequirePermission("risk:list:edit")
    public Result<RiskListVo> createList(@RequestBody RiskListSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminRiskService.createList(req));
    }

    @PutMapping("/risk-lists/{id}")
    @RequirePermission("risk:list:edit")
    public Result<RiskListVo> updateList(@PathVariable String id, @RequestBody RiskListSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminRiskService.updateList(id, req));
    }

    @DeleteMapping("/risk-lists/{id}")
    @RequirePermission("risk:list:edit")
    public Result<Void> deleteList(@PathVariable String id) {
        requireAdminPortal();
        adminRiskService.deleteList(id);
        return Result.ok();
    }

    /** 管理后台接口仅允许 ADMIN 端访问（AuthInterceptor 已统一拦截，此处二次校验）。 */
    private static void requireAdminPortal() {
        if (!"ADMIN".equals(AuthContext.require().getPortal())) {
            throw new BizException(ErrorCode.PORTAL_MISMATCH, "仅管理后台可访问");
        }
    }
}
