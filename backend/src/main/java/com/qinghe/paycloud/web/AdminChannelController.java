package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.dto.AdminChannelDtos.*;
import com.qinghe.paycloud.service.AdminChannelService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 渠道中心（03·后台只读）。全部新增，不改他人模块。
 * portal=ADMIN 由 AuthInterceptor 对 /api/v1/admin/** 统一强制（门店 token 返回 20003）。
 * 权限点：channel:view / channel:route:view / channel:log:view。
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminChannelController {

    private final AdminChannelService service;

    public AdminChannelController(AdminChannelService service) {
        this.service = service;
    }

    /** 渠道列表 */
    @GetMapping("/channels")
    @RequirePermission("channel:view")
    public Result<PageVo<ChannelVo>> channels(ChannelQuery query) {
        return Result.ok(service.listChannels(query));
    }

    /** 渠道详情（基本信息 + 关联路由概要） */
    @GetMapping("/channels/{id}")
    @RequirePermission("channel:view")
    public Result<ChannelDetailVo> detail(@PathVariable String id) {
        return Result.ok(service.detail(id));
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

    /** 渠道日志 */
    @GetMapping("/channel-logs")
    @RequirePermission("channel:log:view")
    public Result<PageVo<ChannelLogVo>> logs(ChannelLogQuery query) {
        return Result.ok(service.logs(query));
    }
}
