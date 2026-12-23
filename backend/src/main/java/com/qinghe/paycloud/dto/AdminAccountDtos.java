package com.qinghe.paycloud.dto;

import java.util.List;

/**
 * 04 账户与分账模块 DTO 聚合（全部 record，集中在此，禁止建 account/dto 子包）。
 * 金额一律按分；ratio 一律万分比整数（10000=100%）。
 */
public final class AdminAccountDtos {

    private AdminAccountDtos() {}

    // ---- 规则（F1/F2/F3/F4）----

    /** 收益方入参（前端滑块编排后传全量三方 ratio，后端只校验合计=10000，不做补齐） */
    public record ReceiverReq(String receiverType, String accountId, Integer ratio, String name) {}

    /** 创建/更新规则请求（F15：bizType=ALL或pay_method，subjectScope=ALL/TENANT:id/STORE:id） */
    public record SplitRuleCreateReq(String name, List<ReceiverReq> receivers,
                                     String status, String effectiveAt,
                                     String bizType, String subjectScope) {}

    /** 规则列表项 */
    public record RuleVo(String id, String name, String status, String effectiveAt,
                         boolean enabled, int itemCount, String bizType, String subjectScope) {}

    /** 规则明细项 */
    public record RuleItemVo(String id, String receiverType, String ratio,
                             String accountId, String accountName, Integer priority) {}

    /** 规则详情（含 items） */
    public record RuleDetailVo(String id, String name, String status, String effectiveAt,
                               String createdBy, String createdAt, List<RuleItemVo> items,
                               String bizType, String subjectScope) {}

    /** 试算入参（x-no-side-effect，不落库） */
    public record PreviewReq(Long amount, List<ReceiverReq> receivers) {}

    /** 试算明细 */
    public record PreviewDetailVo(String receiverType, String name, Integer ratio, Long amount) {}

    /** 试算结果：remainder=未分配（分） */
    public record PreviewVo(Long amount, List<PreviewDetailVo> details, Long remainder) {}

    /** 规则启停请求 */
    public record StatusReq(String status, String effectiveAt) {}

    // ---- 账户（F5/F6/F7/F12）----

    /** 新增账户请求 */
    public record AccountCreateReq(String name, String type, String parentId, String ownerId) {}

    /** 账户列表/树节点项 */
    public record AccountVo(String id, String name, String type, String ownerId, String parentId,
                            Long balance, String status) {}

    /** 账户树节点（含 children） */
    public record AccountNodeVo(String id, String name, String type, String ownerId, String parentId,
                                Long balance, String status, List<AccountNodeVo> children) {}

    /** 账户流水项 */
    public record LedgerVo(String id, String accountId, String direction, Long amount,
                           Long balanceAfter, String bizType, String bizNo, String createdAt) {}

    /** 顶部指标（金额分） */
    public record OverviewVo(Long mainBalance, long subAccountCount,
                             long todaySplitAmount, long pendingCount,
                             long retryingCount, long manualReviewCount) {}

    // ---- 分账记录（F8/F9/F10/F11）----

    /** 分账记录项 */
    public record RecordVo(String id, String orderId, String receiverAccountId, String accountName,
                           Integer ratio, Long amount, String status,
                           String ruleSnapshot, String failReason, Integer retryCount, String createdAt) {}

    /** 执行分账请求 */
    public record ExecuteReq(String orderId, Long amount) {}

    /** 通用分页 */
    public record PageVo<T>(List<T> list, long total) {}
}
