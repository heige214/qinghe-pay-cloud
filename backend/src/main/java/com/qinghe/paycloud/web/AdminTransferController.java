package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.dto.AdminTransferDtos.*;
import com.qinghe.paycloud.service.AdminTransferService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.qinghe.paycloud.dto.AdminTransferDtos.*;

/** 06 转账付款（管理后台）。路径与 openapi v1.3.4 一致，类级 /api/v1，无 /admin 前缀。 */
@RestController
@RequestMapping("/api/v1")
public class AdminTransferController {

    private final AdminTransferService service;

    public AdminTransferController(AdminTransferService service) { this.service = service; }

    // ---- F1/F2/F3 发起 ----
    @PostMapping("/transfers")
    @RequirePermission("transfer:initiate")
    public Result<TransferDetailVo> create(@RequestBody TransferCreateReq req,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.create(req, idemKey));
    }

    @PostMapping("/transfers/batch")
    @RequirePermission("transfer:initiate")
    public Result<TransferBatchResultVo> batch(@RequestBody TransferBatchReq req,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.batch(req, idemKey));
    }

    @GetMapping("/transfer/dicts")
    @RequirePermission("transfer:initiate")
    public Result<TransferDictsVo> dicts() {
        return Result.ok(service.dicts());
    }

    // ---- F4/F5/F6/F7/F8 审批（F8 配置查询复用已有 /approval-flow-steps、/org/approval-groups）----
    @GetMapping("/transfers/pending")
    @RequirePermission("transfer:approve")
    public Result<List<TransferDetailVo>> pending() {
        return Result.ok(service.pending());
    }

    @PostMapping("/transfers/{id}/approve")
    @RequirePermission("transfer:approve")
    public Result<TransferDetailVo> approve(@PathVariable String id, @RequestBody(required = false) ApproveReq req,
                                            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.approve(id, req, idemKey));
    }

    @PostMapping("/transfers/{id}/reject")
    @RequirePermission("transfer:approve")
    public Result<TransferDetailVo> reject(@PathVariable String id, @RequestBody RejectReq req,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.reject(id, req, idemKey));
    }

    @GetMapping("/transfer-approvals")
    @RequirePermission("transfer:approval:view")
    public Result<PageVo<ApprovalVo>> approvals(@RequestParam(required = false) String request_id,
                                                @RequestParam(required = false) String result,
                                                @RequestParam(defaultValue = "1") Integer page,
                                                @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(service.approvals(request_id, result, page, pageSize));
    }

    // ---- F9/F10/F11 执行与回执 ----
    @PostMapping("/transfers/{id}/pay")
    @RequirePermission("transfer:approve")
    public Result<TransferDetailVo> pay(@PathVariable String id,
                                        @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.pay(id, idemKey));
    }

    @GetMapping("/transfers/{id}/receipt")
    @RequirePermission("transfer:view")
    public Result<TransferReceiptVo> receipt(@PathVariable String id) {
        return Result.ok(service.receipt(id));
    }

    @PostMapping("/transfers/{id}/retry")
    @RequirePermission("transfer:approve")
    public Result<TransferDetailVo> retry(@PathVariable String id,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.retry(id, idemKey));
    }

    // ---- F12/F13 列表、指标、导出 ----
    @GetMapping("/transfers")
    @RequirePermission("transfer:view")
    public Result<PageVo<TransferDetailVo>> list(@RequestParam(required = false) String status,
                                                 @RequestParam(defaultValue = "1") Integer page,
                                                 @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(service.list(status, page, pageSize));
    }

    @GetMapping("/transfer/overview")
    @RequirePermission("transfer:view")
    public Result<TransferOverviewVo> overview() {
        return Result.ok(service.overview());
    }

    @PostMapping("/transfers/export")
    @RequirePermission("transfer:view")
    public Result<ExportTaskVo> export(@RequestBody(required = false) TransferExportReq req) {
        return Result.ok(service.export(req));
    }

    /** F13 导出任务轮询（落 export_tasks 表）。 */
    @GetMapping("/export-tasks/{taskId}")
    @RequirePermission("transfer:view")
    public Result<ExportTaskVo> exportStatus(@PathVariable String taskId) {
        return Result.ok(service.exportStatus(taskId));
    }

    /** F13 下载导出 CSV（UTF-8 BOM，前端 Blob 下载）。 */
    @GetMapping(value = "/export-tasks/{taskId}/download", produces = "text/csv;charset=UTF-8")
    @RequirePermission("transfer:view")
    public String exportDownload(@PathVariable String taskId) {
        return service.exportDownload(taskId);
    }
}
