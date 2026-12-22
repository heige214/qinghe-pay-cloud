package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.dto.AdminSettlementDtos.*;
import com.qinghe.paycloud.service.AdminSettlementService;
import org.springframework.web.bind.annotation.*;

/**
 * 05 清结算中心（管理后台）。全部新增，不改他人模块。
 * 路径口径：契约 openapi.yaml 第二套（/settlement-rules|batches|items + /reconciliation-* + /settlement/exports|overview），
 * 无 /admin 前缀；类级 /api/v1 + 方法级契约路径，使契约/实现/前端一致。
 * 功能权限由 PermissionInterceptor 按 @RequirePermission 校验（20002）；端隔离由 AuthInterceptor 白名单保证 STORE token 返 20003。
 */
@RestController
@RequestMapping("/api/v1")
public class AdminSettlementController {

    private final AdminSettlementService service;

    public AdminSettlementController(AdminSettlementService service) {
        this.service = service;
    }

    // ---- F6/F7 结算规则 ----

    @GetMapping("/settlement-rules")
    @RequirePermission("settle:rule:view")
    public Result<RuleVo> rule() {
        return Result.ok(service.rule());
    }

    @PutMapping("/settlement-rules")
    @RequirePermission("settle:rule:edit")
    public Result<RuleVo> editRule(@RequestBody RuleEditReq req) {
        return Result.ok(service.editRule(req));
    }

    /** 新建/编辑规则（任务卡 §14，全字段）。 */
    @PostMapping("/settlement-rules")
    @RequirePermission("settle:rule:edit")
    public Result<RuleItemVo> saveRule(@RequestBody RuleSaveReq req) {
        return Result.ok(service.saveRule(req));
    }

    /** 启停规则。 */
    @PatchMapping("/settlement-rules/{id}/status")
    @RequirePermission("settle:rule:edit")
    public Result<RuleItemVo> toggleRule(@PathVariable String id, @RequestBody RuleToggleReq req) {
        return Result.ok(service.toggleRule(new RuleToggleReq(id, req == null ? null : req.status())));
    }

    /** 删除规则。 */
    @DeleteMapping("/settlement-rules/{id}")
    @RequirePermission("settle:rule:edit")
    public Result<Void> deleteRule(@PathVariable String id) {
        service.deleteRule(id);
        return Result.ok();
    }

    @PostMapping("/settlement-rules/{id}/trigger")
    @RequirePermission("settle:batch:run")
    public Result<BatchVo> triggerRule(@PathVariable String id) {
        return Result.ok(service.triggerRuleById(id));
    }

    // ---- F1/F2/F3/F4/F5 结算批次 ----

    @GetMapping("/settlement-batches")
    @RequirePermission("settle:batch:view")
    public Result<PageVo<BatchVo>> batches(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String period_end,
            @RequestParam(required = false) String cycle,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(service.batches(status, period_end, cycle, page, pageSize));
    }

    @PostMapping("/settlement-batches")
    @RequirePermission("settle:batch:run")
    public Result<BatchVo> generateBatch(@RequestBody BatchCreateReq req) {
        return Result.ok(service.generateBatch(req));
    }

    @PostMapping("/settlement-batches/{id}/arrive")
    @RequirePermission("settle:run")
    public Result<BatchVo> arrive(@PathVariable String id) {
        return Result.ok(service.arrive(id));
    }

    @GetMapping("/settlement-items")
    @RequirePermission("settle:item:view")
    public Result<PageVo<ItemVo>> items(
            @RequestParam(required = false) String batch_id,
            @RequestParam(required = false) String store_id,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(service.items(batch_id, store_id, page, pageSize));
    }

    /** 兼容别名：第一套契约 /settlements/{id}/confirm，语义同到账，指向第二套确认逻辑（前端已按此封装）。 */
    @PostMapping("/settlements/{id}/confirm")
    @RequirePermission("settle:run")
    public Result<BatchVo> confirm(@PathVariable String id) {
        return Result.ok(service.arrive(id));
    }

    // ---- F9/F10/F11 对账 ----

    @PostMapping("/reconciliation-batches")
    @RequirePermission("reconcile:batch:create")
    public Result<ReconBatchVo> reconcile(@RequestBody ReconcileReq req) {
        return Result.ok(service.reconcile(req));
    }

    @GetMapping("/reconciliation-batches")
    @RequirePermission("reconcile:batch:view")
    public Result<PageVo<ReconBatchVo>> reconBatches(
            @RequestParam(required = false) String stat_date,
            @RequestParam(required = false) String channel_id,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(service.reconBatches(stat_date, channel_id, page, pageSize));
    }

    @GetMapping("/reconciliation-diffs")
    @RequirePermission("reconcile:diff:view")
    public Result<PageVo<DiffVo>> diffs(
            @RequestParam(required = false) String batch_id,
            @RequestParam(required = false) String diff_type,
            @RequestParam(required = false) String handle_status,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(service.diffs(batch_id, diff_type, handle_status, page, pageSize));
    }

    @PutMapping("/reconciliation-diffs")
    @RequirePermission("reconcile:diff:handle")
    public Result<DiffVo> handleDiff(@RequestBody DiffHandleReq req) {
        return Result.ok(service.handleDiff(req.id(), req));
    }

    // ---- F12/F13 导出与指标 ----

    @PostMapping("/settlement/exports")
    @RequirePermission("report:export")
    public Result<ExportTaskVo> createExport(@RequestBody ExportReq req) {
        return Result.ok(service.createExport(req));
    }

    @GetMapping("/settlement/exports/{taskId}")
    @RequirePermission("report:export")
    public Result<ExportTaskVo> exportStatus(@PathVariable String taskId) {
        return Result.ok(service.exportStatus(taskId));
    }

    /** 下载导出 CSV（前端 Blob 下载，UTF-8 BOM）。 */
    @GetMapping(value = "/settlement/exports/{taskId}/download", produces = "text/csv;charset=UTF-8")
    @RequirePermission("report:export")
    public String exportDownload(@PathVariable String taskId,
                                 @RequestParam(required = false) String type) {
        return service.exportCsv(taskId, type);
    }

    @GetMapping("/settlement/overview")
    @RequirePermission("settle:report")
    public Result<OverviewVo> overview() {
        return Result.ok(service.overview());
    }
}
