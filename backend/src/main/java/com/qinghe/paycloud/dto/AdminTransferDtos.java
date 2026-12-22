package com.qinghe.paycloud.dto;

import java.util.List;

/** 06 转账付款 DTO 聚合（record 风格，与 04/05 一致）。 */
public final class AdminTransferDtos {
    private AdminTransferDtos() {}

    /** 单笔发起（兼容契约旧字段 payee/reason） */
    public record TransferCreateReq(String payee, String reason, String payeeName, String payeeAccount,
                                    Long amount, String bizType, String fromAccountId, String purpose) {}

    /** 批量代发明细 */
    public record BatchItemReq(String payeeName, String payeeAccount, Long amount, String bizType, String purpose) {}
    public record TransferBatchReq(List<BatchItemReq> items, String fromAccountId, String scene) {}

    /** 审批通过/驳回 */
    public record ApproveReq(String comment) {}
    public record RejectReq(String reason, String remark) {}

    /** 导出请求 */
    public record TransferExportReq(String status) {}

    /** 分页 */
    public record PageVo<T>(List<T> list, long total) {}

    /** 单级审批记录 */
    public record ApprovalVo(String id, Integer level, String approveRole, String approverId,
                             String approverName, String result, String opinion, String createdAt) {}

    /** 转账单详情（六态派生） */
    public record TransferDetailVo(String id, String requestNo, String payeeName, String payeeAccount,
                                   String bizType, Long amount, String purpose, String fromAccountId,
                                   String fromAccountName, String creatorId, String creatorName,
                                   Integer currentLevel, Integer maxLevel, String status, String statusLabel,
                                   String execStatus, String execStatusLabel, String receiptNo,
                                   String createdAt, String paidAt, List<ApprovalVo> approvals) {}

    /** 批量结果 */
    public record TransferBatchResultVo(String batchNo, int total, int successCount, int failedCount,
                                        List<TransferDetailVo> requests, List<FailureVo> failures) {}
    public record FailureVo(String payeeName, String reason) {}

    /** 字典项 */
    public record DictItemVo(String code, String name) {}
    public record AccountDictVo(String id, String name, Long balance) {}
    public record TransferDictsVo(List<DictItemVo> bizTypes, List<AccountDictVo> accounts) {}

    /** 四格指标 */
    public record TransferOverviewVo(Long todayTransferAmount, long pendingMyApproval,
                                     Long inTransitAmount, double monthSuccessRate) {}

    /** 回执 */
    public record TransferReceiptVo(String receiptNo, String requestNo, String payeeName, String payeeAccount,
                                    String bizType, Long amount, String fromAccountName, String paidAt,
                                    String operatorName, String batchNo) {}

    /** 导出任务（落 export_tasks 表） */
    public record ExportTaskVo(String taskId, String fileName, String bizType, String status,
                               int rowCount, String downloadUrl, String createdAt) {}
}
