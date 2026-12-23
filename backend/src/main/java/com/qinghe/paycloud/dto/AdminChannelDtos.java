package com.qinghe.paycloud.dto;

import java.util.List;

/** 渠道中心（03）DTO 聚合。费率 feeRate 为万分比整数，由前端换算百分比展示。 */
public final class AdminChannelDtos {

    private AdminChannelDtos() {}

    /** 渠道列表/详情基本信息 */
    public record ChannelVo(
            String id, String code, String name, String merchantNo,
            Integer feeRate, String supportedMethods, String status,
            boolean isDefault, String createdAt
    ) {
    }

    /** 路由规则概要（渠道详情内嵌） */
    public record RouteRuleBriefVo(
            String id, String name, String triggerCondition, Integer priority, Integer status
    ) {
    }

    /** 渠道详情：基本信息 + 关联路由规则概要 */
    public record ChannelDetailVo(
            ChannelVo channel, List<RouteRuleBriefVo> routes
    ) {
    }

    /** 路由规则（含渠道名称） */
    public record RouteRuleVo(
            String id, String name, String triggerCondition, String channelId, String channelName,
            Integer priority, Integer status, String createdAt
    ) {
    }

    /** 渠道日志（含渠道名称） */
    public record ChannelLogVo(
            String id, String channelId, String channelName, String level, String content, String createdAt
    ) {
    }

    /** 通用分页结果 */
    public record PageVo<T>(List<T> list, long total) {
    }

    /** 渠道查询参数 */
    public record ChannelQuery(String keyword, String status, Integer page, Integer pageSize) {
    }

    /** 渠道日志查询参数 */
    public record ChannelLogQuery(String channelId, String level, Integer page, Integer pageSize) {
    }

    /** 新增/编辑渠道请求；feeRate 为万分比整数，merchantNo 与费率变更需 channel:fee:edit */
    public record ChannelWriteReq(
            String code, String name, String merchantNo, List<String> supportedMethods,
            Integer feeRate, String status, Boolean isDefault
    ) {}

    /** 新增/编辑路由规则请求 */
    public record RouteRuleWriteReq(
            String name, String triggerCondition, String channelId, Integer priority, Integer status
    ) {}

    /** 管理端路由预览请求 */
    public record RoutePreviewReq(Long amountFen, String payMethod, String terminal) {}

    /** 管理端路由预览结果 */
    public record RoutePreviewVo(
            String ruleId, String ruleName, String primaryChannelId,
            List<String> sequence, String condition
    ) {}
}
