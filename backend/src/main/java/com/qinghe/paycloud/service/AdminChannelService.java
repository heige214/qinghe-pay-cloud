package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminChannelDtos.*;
import com.qinghe.paycloud.entity.Channel;
import com.qinghe.paycloud.entity.ChannelLog;
import com.qinghe.paycloud.entity.ChannelRouteRule;
import com.qinghe.paycloud.mapper.ChannelLogMapper;
import com.qinghe.paycloud.mapper.ChannelMapper;
import com.qinghe.paycloud.mapper.ChannelRouteRuleMapper;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/** 渠道中心（03）只读业务：渠道/路由规则/渠道日志查询。租户隔离由 TenantLineInnerInterceptor 注入。 */
@Service
public class AdminChannelService {

    private final ChannelMapper channelMapper;
    private final ChannelRouteRuleMapper routeMapper;
    private final ChannelLogMapper logMapper;

    public AdminChannelService(ChannelMapper channelMapper, ChannelRouteRuleMapper routeMapper,
                               ChannelLogMapper logMapper) {
        this.channelMapper = channelMapper;
        this.routeMapper = routeMapper;
        this.logMapper = logMapper;
    }

    /** 渠道列表：keyword（编码/名称）+ status 筛选，分页。 */
    public PageVo<ChannelVo> listChannels(ChannelQuery q) {
        ChannelQuery query = q == null ? new ChannelQuery(null, null, 1, 20) : q;
        LambdaQueryWrapper<Channel> w = new LambdaQueryWrapper<>();
        String kw = blankToNull(query.keyword());
        if (kw != null) {
            w.and(x -> x.like(Channel::getCode, kw).or().like(Channel::getName, kw));
        }
        // 非法 status 视为不筛选（不报错）
        if (validStatus(query.status())) {
            w.eq(Channel::getStatus, query.status().trim().toUpperCase());
        }
        w.orderByDesc(Channel::getIsDefault).orderByAsc(Channel::getId);
        List<Channel> all = channelMapper.selectList(w);
        List<Channel> rows = page(all, query.page(), query.pageSize());
        return new PageVo<>(rows.stream().map(this::toVo).toList(), all.size());
    }

    /** 渠道详情：基本信息 + 关联路由规则概要。不存在的 id 返回业务错误（非 500）。 */
    public ChannelDetailVo detail(String id) {
        if (id == null || id.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "渠道ID不能为空");
        Channel c = channelMapper.selectById(id);
        if (c == null) throw new BizException(ErrorCode.NOT_FOUND, "渠道不存在");
        List<RouteRuleBriefVo> routes = routeMapper.selectList(new LambdaQueryWrapper<ChannelRouteRule>()
                        .eq(ChannelRouteRule::getChannelId, id)
                        .orderByAsc(ChannelRouteRule::getPriority))
                .stream()
                .map(r -> new RouteRuleBriefVo(r.getId(), r.getName(), r.getTriggerCondition(),
                        r.getPriority(), r.getStatus()))
                .toList();
        return new ChannelDetailVo(toVo(c), routes);
    }

    /** 某渠道的路由规则列表。 */
    public List<RouteRuleVo> routes(String id) {
        if (id == null || id.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "渠道ID不能为空");
        Map<String, String> names = channelNames();
        return routeMapper.selectList(new LambdaQueryWrapper<ChannelRouteRule>()
                        .eq(ChannelRouteRule::getChannelId, id)
                        .orderByAsc(ChannelRouteRule::getPriority))
                .stream().map(r -> toRouteVo(r, names.get(r.getChannelId()))).toList();
    }

    /** 全部路由规则列表（含渠道名称）。 */
    public List<RouteRuleVo> allRoutes() {
        Map<String, String> names = channelNames();
        return routeMapper.selectList(new LambdaQueryWrapper<ChannelRouteRule>()
                        .orderByAsc(ChannelRouteRule::getPriority))
                .stream().map(r -> toRouteVo(r, names.get(r.getChannelId()))).toList();
    }

    /** 渠道日志：channelId + level 筛选，分页，含渠道名称。 */
    public PageVo<ChannelLogVo> logs(ChannelLogQuery q) {
        ChannelLogQuery query = q == null ? new ChannelLogQuery(null, null, 1, 20) : q;
        LambdaQueryWrapper<ChannelLog> w = new LambdaQueryWrapper<>();
        if (notBlank(query.channelId())) w.eq(ChannelLog::getChannelId, query.channelId());
        if (notBlank(query.level())) w.eq(ChannelLog::getLevel, query.level().trim().toUpperCase());
        w.orderByDesc(ChannelLog::getCreatedAt);
        List<ChannelLog> all = logMapper.selectList(w);
        List<ChannelLog> rows = page(all, query.page(), query.pageSize());
        Map<String, String> names = channelNames();
        List<ChannelLogVo> list = rows.stream()
                .map(l -> new ChannelLogVo(l.getId(), l.getChannelId(),
                        names.get(l.getChannelId()), l.getLevel(), l.getContent(),
                        TimeUtil.fmt(l.getCreatedAt())))
                .toList();
        return new PageVo<>(list, all.size());
    }

    // ---- 内部工具 ----

    private ChannelVo toVo(Channel c) {
        return new ChannelVo(c.getId(), c.getCode(), c.getName(), maskMerchantNo(c.getMerchantNo()),
                c.getFeeRate(), c.getSupportedMethods(), c.getStatus(),
                c.getIsDefault() != null && c.getIsDefault() == 1, TimeUtil.fmt(c.getCreatedAt()));
    }

    private RouteRuleVo toRouteVo(ChannelRouteRule r, String channelName) {
        return new RouteRuleVo(r.getId(), r.getName(), r.getTriggerCondition(), r.getChannelId(),
                channelName, r.getPriority(), r.getStatus(), TimeUtil.fmt(r.getCreatedAt()));
    }

    /** 渠道名称映射：一次查询构建 map，供多条路由复用，避免逐条全表扫描（N+1）。 */
    private Map<String, String> channelNames() {
        return channelMapper.selectList(null).stream()
                .collect(Collectors.toMap(Channel::getId, c -> c.getName() == null ? c.getCode() : c.getName(),
                        (a, b) -> a));
    }

    /** 商户号脱敏：保留前4后4（长度不足 9 则原样返回），避免完整商户号外泄。 */
    private static String maskMerchantNo(String no) {
        if (no == null || no.length() <= 8) return no;
        return no.substring(0, 4) + "****" + no.substring(no.length() - 4);
    }

    private static boolean validStatus(String s) {
        if (!notBlank(s)) return false;
        String v = s.trim().toUpperCase();
        return "ENABLED".equals(v) || "DISABLED".equals(v);
    }

    /** 内存分页（项目未注册 MyBatis-Plus 分页插件）。 */
    private static <T> List<T> page(List<T> all, Integer page, Integer pageSize) {
        long p = page == null || page < 1 ? 1 : page;
        long size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        int from = (int) Math.min((p - 1) * size, all.size());
        int to = (int) Math.min(from + size, all.size());
        return all.subList(from, to);
    }

    private static boolean notBlank(String s) { return s != null && !s.isBlank(); }
    private static String blankToNull(String s) { return notBlank(s) ? s : null; }
}
