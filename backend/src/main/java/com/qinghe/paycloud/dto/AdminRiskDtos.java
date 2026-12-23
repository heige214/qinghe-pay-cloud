package com.qinghe.paycloud.dto;

import java.util.List;

/**
 * 管理后台 · 10 风控预警 DTO（规则 / 预警 / 黑白名单）。
 * 时间字符串统一 yyyy-MM-dd HH:mm:ss；列表统一返回 {list,total,page,pageSize}。
 */
public final class AdminRiskDtos {

    private AdminRiskDtos() {
    }

    /** 通用分页返回 */
    public record PageVo<T>(List<T> list, long total, int page, int pageSize) {
    }

    // ---------------- 风控规则 ----------------

    /** 规则列表项 / 详情 */
    public record RiskRuleVo(
            String id,
            String name,
            String scenario,
            String conditionThreshold,
            String alertLevel,
            int status,
            String createdAt
    ) {
    }

    /** 规则新增 / 编辑请求体 */
    public record RiskRuleSaveReq(
            String name,
            String scenario,
            String conditionThreshold,
            String alertLevel,
            Integer status
    ) {
    }

    /** 规则启停请求体 */
    public record RiskRuleStatusReq(Integer status) {
    }

    // ---------------- 风控预警 ----------------

    /** 预警列表项 / 详情（带规则名、处理人姓名） */
    public record RiskAlertVo(
            String id,
            String ruleId,
            String ruleName,
            String level,
            String targetType,
            String targetId,
            String orderId,
            String handleStatus,
            String handledBy,
            String handledByName,
            String handledAt,
            String detail,
            String createdAt
    ) {
    }

    /** 预警确认处理请求体：handleStatus 默认 HANDLED，可传 IGNORED；remark 拼入 detail */
    public record RiskAlertAckReq(String handleStatus, String remark) {
    }

    // ---------------- 黑白名单 ----------------

    /** 黑白名单列表项 / 详情（带创建人姓名） */
    public record RiskListVo(
            String id,
            String listType,
            String objectType,
            String objectValue,
            String reason,
            String expireAt,
            String createdBy,
            String createdByName,
            String createdAt
    ) {
    }

    /** 黑白名单新增 / 编辑请求体 */
    public record RiskListSaveReq(
            String listType,
            String objectType,
            String objectValue,
            String reason,
            String expireAt
    ) {
    }
}
