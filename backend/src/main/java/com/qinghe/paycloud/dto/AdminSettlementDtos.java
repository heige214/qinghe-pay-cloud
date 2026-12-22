package com.qinghe.paycloud.dto;

import java.util.List;

/**
 * 05 清结算模块 DTO 聚合（全部 record，集中在此，禁止建 settlement/dto 子包）。
 * 金额一律分；库值 status 内部流转，DTO 增 statusLabel 供展示（状态映射化）。
 */
public final class AdminSettlementDtos {

    private AdminSettlementDtos() {}

    // ---- 规则（F6/F7/F8）----

    /** 规则字典项（四类主体周期，兼容旧前端展示；新前端用 RuleItemVo） */
    public record SubjectRuleVo(String subjectType, String subjectName, String cycle,
                                String execTime, boolean manualTrigger) {}

    /** 结算规则列表项（可配置化，任务卡 §14，全部落库字段） */
    public record RuleItemVo(String id, String name, String subjectType, String subjectName,
                             String scopeType, String scopeId, String cycle, String cutoffTime,
                             String triggerMode, String triggerExpr, Long minAmount, Integer status,
                             String updatedAt, String updatedBy, boolean canEdit) {}

    /** 结算规则聚合响应：items 为可维护规则列表；subjects 保留兼容旧字典展示 */
    public record RuleVo(String id, String cycle, String cutoffTime, Long minAmount,
                         Integer status, List<SubjectRuleVo> subjects, List<RuleItemVo> items) {}

    /** 规则配置请求（兼容旧：仅需 cycle/cutoffTime/minAmount/status） */
    public record RuleEditReq(String cycle, String cutoffTime, Long minAmount, Integer status) {}

    /** 规则新建/编辑全字段请求（任务卡 §14） */
    public record RuleSaveReq(String id, String name, String subjectType, String scopeType, String scopeId,
                              String cycle, String cutoffTime, String triggerMode, String triggerExpr,
                              Long minAmount, Integer status) {}

    /** 规则启停请求 */
    public record RuleToggleReq(String id, Integer status) {}

    // ---- 结算批次（F1/F2/F3/F4/F5）----

    /** 批次项（周期/主体/笔数/到账时间为派生字段） */
    public record BatchVo(String id, String batchNo, String subject, String cycle,
                          Integer itemCount, Long totalAmount, Long totalFee,
                          String status, String statusLabel, String arrivedAt, String createdAt) {}

    /** 批次明细项 */
    public record ItemVo(String id, String batchId, String accountId, String storeId,
                         String accountName, String storeName, Long dueAmount,
                         Long feeAmount, Long splitAmount, String status, String createdAt) {}

    /** 生成批次请求（周期/主体可选，字典派生） */
    public record BatchCreateReq(String subjectType, String periodStart, String periodEnd, Long minAmount) {}

    /** 对账请求 */
    public record ReconcileReq(String statDate, String channelId) {}

    // ---- 对账（F9/F10/F11）----

    public record ReconBatchVo(String id, String statDate, String channelId, String channelName,
                               Long platformAmount, Long channelAmount, Integer diffCount,
                               String status, String createdAt) {}

    /** 差异项（count 为同渠道同类型聚合笔数） */
    public record DiffVo(String id, String batchId, String channelId, String channelName,
                         String orderNo, String diffType, String diffTypeLabel,
                         Long platformAmount, Long channelAmount, Long diffAmount,
                         String handleStatus, String handledBy, String remark, Integer count, String createdAt) {}

    /** 核销请求（id 放 body：契约为 PUT /reconciliation-diffs 自由 object，冻结段落只追加不改） */
    public record DiffHandleReq(String id, String handleStatus, String remark) {}

    // ---- 导出 / 指标（F12/F13）----

    public record ExportReq(String type, String batchId, String diffType, String status, String period) {}

    public record ExportTaskVo(String taskId, String type, String status, String downloadUrl, String createdAt) {}

    public record OverviewVo(Long todaySettledAmount, Long inTransitAmount,
                             double reconcileCompletionRate, long diffCount) {}

    public record PageVo<T>(List<T> list, long total) {}
}
