package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.dto.AdminAccountDtos.*;
import com.qinghe.paycloud.service.AdminAccountService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 04 账户与分账（管理后台）。全部新增，不改他人模块。
 * 路径口径：契约 openapi.yaml 已有端点无 /admin 前缀（P1-1），故类级 /api/v1 + 方法级契约路径，
 * 使契约/实现/前端三者一致。功能权限由 PermissionInterceptor 按 @RequirePermission 校验（20002）。
 */
@RestController
@RequestMapping("/api/v1")
public class AdminAccountController {

    private final AdminAccountService service;

    public AdminAccountController(AdminAccountService service) {
        this.service = service;
    }

    // ---- F1/F2/F3/F4 规则 ----

    @GetMapping("/split-rules")
    @RequirePermission("split:rule:view")
    public Result<List<RuleVo>> rules() {
        return Result.ok(service.listRules());
    }

    @GetMapping("/split-rules/{id}")
    @RequirePermission("split:rule:view")
    public Result<RuleDetailVo> ruleDetail(@PathVariable String id) {
        return Result.ok(service.ruleDetail(id));
    }

    @PostMapping("/split-rules")
    @RequirePermission("split:rule:edit")
    public Result<RuleVo> createRule(@RequestBody SplitRuleCreateReq req) {
        return Result.ok(service.createRule(req));
    }

    @PutMapping("/split-rules/{id}")
    @RequirePermission("split:rule:edit")
    public Result<RuleVo> updateRule(@PathVariable String id, @RequestBody SplitRuleCreateReq req) {
        return Result.ok(service.updateRule(id, req));
    }

    @PostMapping("/split-rules/preview")
    @RequirePermission("split:rule:view")
    public Result<PreviewVo> preview(@RequestBody PreviewReq req) {
        return Result.ok(service.preview(req));
    }

    @PostMapping("/split-rules/{id}/status")
    @RequirePermission("split:rule:edit")
    public Result<RuleVo> changeStatus(@PathVariable String id, @RequestBody StatusReq req) {
        return Result.ok(service.changeStatus(id, req));
    }

    // ---- F5/F6/F7 账户 ----

    @GetMapping("/accounts")
    @RequirePermission("account:view")
    public Result<PageVo<AccountVo>> accounts(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String ownerId,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(service.listAccounts(type, ownerId, page, pageSize));
    }

    @GetMapping("/accounts/tree")
    @RequirePermission("account:view")
    public Result<List<AccountNodeVo>> accountTree() {
        return Result.ok(service.accountTree());
    }

    @PostMapping("/accounts")
    @RequirePermission("account:edit")
    public Result<AccountVo> createAccount(@RequestBody AccountCreateReq req) {
        return Result.ok(service.createAccount(req));
    }

    @GetMapping("/accounts/{id}/ledger")
    @RequirePermission("account:ledger:view")
    public Result<PageVo<LedgerVo>> ledger(
            @PathVariable String id,
            @RequestParam(required = false) String bizType,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(service.accountLedger(id, bizType, page, pageSize));
    }

    // ---- F8/F9/F10/F11 分账记录 ----

    @GetMapping("/split-records")
    @RequirePermission("split:record:view")
    public Result<PageVo<RecordVo>> records(
            @RequestParam(required = false) String order_id,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(service.listRecords(order_id, status, page, pageSize));
    }

    @PostMapping("/split-records/execute")
    @RequirePermission("split:rule:edit")
    public Result<List<RecordVo>> execute(@RequestBody ExecuteReq req) {
        // 分账金额由服务端按订单实付/已退款净额计算，忽略前端传入的 amount（防任意金额入账）
        return Result.ok(service.execute(req == null ? null : req.orderId()));
    }

    @PostMapping("/split-records/{id}/retry")
    @RequirePermission("split:compensation:operate")
    public Result<RecordVo> retry(@PathVariable String id) {
        return Result.ok(service.retry(id));
    }

    @PostMapping("/split-records/{id}/compensate")
    @RequirePermission("split:compensation:operate")
    public Result<RecordVo> compensate(@PathVariable String id) {
        return Result.ok(service.compensate(id));
    }

    // ---- F12 指标 ----

    @GetMapping("/account/overview")
    @RequirePermission("account:view")
    public Result<OverviewVo> overview() {
        return Result.ok(service.overview());
    }
}
