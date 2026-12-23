package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.dto.AdminChannelDtos.*;
import com.qinghe.paycloud.gateway.AlipaySandboxGateway;
import com.qinghe.paycloud.service.AdminChannelService;
import com.qinghe.paycloud.service.ChannelMetricsService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 渠道中心（03）。portal=ADMIN 由 AuthInterceptor 对 /api/v1/admin/** 统一强制（门店 token 返回 20003）。
 * 权限点：channel:view / channel:route:view / channel:route:edit / channel:log:view / channel:fee:edit。
 * 渠道写接口按 D4 分层：基础配置需 channel:route:edit，费率/商户号变更另需 channel:fee:edit，
 * 由 Service 强制校验；路由写接口直接要求 channel:route:edit。全部写操作幂等并强制审计。
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminChannelController {

    private final AdminChannelService service;
    private final AlipaySandboxGateway alipayGateway;
    private final AuditService auditService;

    public AdminChannelController(AdminChannelService service, AlipaySandboxGateway alipayGateway,
                                  AuditService auditService) {
        this.service = service;
        this.alipayGateway = alipayGateway;
        this.auditService = auditService;
    }

    /** 渠道列表 */
    @GetMapping("/channels")
    @RequirePermission("channel:view")
    public Result<PageVo<ChannelVo>> channels(ChannelQuery query) {
        return Result.ok(service.listChannels(query));
    }

    /** 渠道详情（基本信息 + 按权限返回关联路由概要） */
    @GetMapping("/channels/{id}")
    @RequirePermission("channel:view")
    public Result<ChannelDetailVo> detail(@PathVariable String id) {
        return Result.ok(service.detail(id));
    }

    /** 新增渠道 */
    @PostMapping("/channels")
    @RequirePermission("channel:view")
    public Result<ChannelVo> createChannel(@RequestBody ChannelWriteReq req,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.createChannel(req, idemKey));
    }

    /** 编辑渠道（费率/商户号变更需 channel:fee:edit） */
    @PutMapping("/channels/{id}")
    @RequirePermission("channel:view")
    public Result<ChannelVo> updateChannel(@PathVariable String id, @RequestBody ChannelWriteReq req,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.updateChannel(id, req, idemKey));
    }

    /** 启用 / 停用渠道 */
    @PostMapping("/channels/{id}/status")
    @RequirePermission("channel:view")
    public Result<ChannelVo> channelStatus(@PathVariable String id, @RequestBody StatusReq req,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.setStatus(id, req == null ? null : req.status(), idemKey));
    }

    /** 指定默认渠道 */
    @PostMapping("/channels/{id}/default")
    @RequirePermission("channel:view")
    public Result<ChannelVo> channelDefault(@PathVariable String id,
                                            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.setDefault(id, idemKey));
    }

    /** 某渠道的路由规则 */
    @GetMapping("/channels/{id}/routes")
    @RequirePermission("channel:route:view")
    public Result<List<RouteRuleVo>> routes(@PathVariable String id) {
        return Result.ok(service.routes(id));
    }

    /** 全部路由规则（含渠道名称） */
    @GetMapping("/route-rules")
    @RequirePermission("channel:route:view")
    public Result<List<RouteRuleVo>> routeRules() {
        return Result.ok(service.allRoutes());
    }

    /** 新增路由规则 */
    @PostMapping("/route-rules")
    @RequirePermission("channel:route:edit")
    public Result<RouteRuleVo> createRouteRule(@RequestBody RouteRuleWriteReq req,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.saveRouteRule(null, req, idemKey));
    }

    /** 编辑路由规则 */
    @PutMapping("/route-rules/{id}")
    @RequirePermission("channel:route:edit")
    public Result<RouteRuleVo> updateRouteRule(@PathVariable String id, @RequestBody RouteRuleWriteReq req,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.saveRouteRule(id, req, idemKey));
    }

    /** 启用 / 停用路由规则 */
    @PostMapping("/route-rules/{id}/status")
    @RequirePermission("channel:route:edit")
    public Result<RouteRuleVo> routeRuleStatus(@PathVariable String id, @RequestBody RuleStatusReq req,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return Result.ok(service.setRouteStatus(id, req == null ? null : req.status(), idemKey));
    }

    /** 路由预览：当前规则下命中条件与通道顺序（只读） */
    @GetMapping("/route-rules/preview")
    @RequirePermission("channel:route:view")
    public Result<RoutePreviewVo> previewRoute(RoutePreviewReq req) {
        return Result.ok(service.previewRoute(req));
    }

    /** 渠道指标：四格指标 + 每渠道真实 TPS / 成功率 / 趋势 / 告警状态 */
    @GetMapping("/channel-metrics")
    @RequirePermission("channel:view")
    public Result<ChannelMetricsService.OverviewVo> metrics() {
        return Result.ok(service.overview());
    }

    /** F04 支付宝网关连通性自检（不回显私钥、无资金动作、不计入渠道业务指标） */
    @GetMapping("/channels/alipay/self-check")
    @RequirePermission("channel:view")
    public Result<AlipaySandboxGateway.SelfCheckVo> alipaySelfCheck() {
        AlipaySandboxGateway.SelfCheckVo vo = alipayGateway.selfCheck();
        auditService.record("CHANNEL_SELF_CHECK", "channel", "CH_ALIPAY",
                Map.of("ready", vo.configReady(), "reachable", vo.gatewayReachable(),
                        "signatureVerified", vo.signatureVerified(), "responseMs", vo.responseMs(),
                        "traceId", vo.traceId() == null ? "" : vo.traceId()));
        return Result.ok(vo);
    }

    /** 渠道日志：默认近 24 小时，hours=0 查询全部 */
    @GetMapping("/channel-logs")
    @RequirePermission("channel:log:view")
    public Result<PageVo<ChannelLogVo>> logs(ChannelLogQuery query,
                                             @RequestParam(required = false, defaultValue = "24") Integer hours) {
        return Result.ok(service.logs(query, hours == null || hours == 0 ? null : hours));
    }

    public record StatusReq(String status) {}
    public record RuleStatusReq(Integer status) {}
}
