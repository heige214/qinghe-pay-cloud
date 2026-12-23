package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminChannelDtos.*;
import com.qinghe.paycloud.entity.Channel;
import com.qinghe.paycloud.entity.ChannelLog;
import com.qinghe.paycloud.entity.ChannelRouteRule;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.mapper.ChannelLogMapper;
import com.qinghe.paycloud.mapper.ChannelMapper;
import com.qinghe.paycloud.mapper.ChannelRouteRuleMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 渠道中心（03）：渠道配置、路由规则、渠道日志与真实指标查询。
 * 租户隔离由 TenantLineInnerInterceptor 注入；写操作按 D4 分层授权 + 幂等 + 强制审计。
 * 运行行为随 sys_role_permission 授权自动放开，本实现不私自改权限表。
 */
@Service
public class AdminChannelService {

    private static final Set<String> METHODS = Set.of(
            "JSAPI", "SCAN", "F2F", "MAIN_SCAN", "CARD", "TRANSFER", "BALANCE", "MINIAPP", "APP");
    /** 幂等键 → 首次执行结果快照（进程内；与既有 AdminTransferService 同口径） */
    private final Map<String, Object> idempotency = new ConcurrentHashMap<>();

    private final ChannelMapper channelMapper;
    private final ChannelRouteRuleMapper routeMapper;
    private final ChannelLogMapper logMapper;
    private final AuditService auditService;
    private final ChannelMetricsService metricsService;
    private final ChannelRouteDecisionService decisionService;

    public AdminChannelService(ChannelMapper channelMapper, ChannelRouteRuleMapper routeMapper,
                               ChannelLogMapper logMapper, AuditService auditService,
                               ChannelMetricsService metricsService,
                               ChannelRouteDecisionService decisionService) {
        this.channelMapper = channelMapper;
        this.routeMapper = routeMapper;
        this.logMapper = logMapper;
        this.auditService = auditService;
        this.metricsService = metricsService;
        this.decisionService = decisionService;
    }

    /** 渠道列表：keyword（编码/名称）+ status 筛选，分页。 */
    public PageVo<ChannelVo> listChannels(ChannelQuery q) {
        ChannelQuery query = q == null ? new ChannelQuery(null, null, 1, 20) : q;
        LambdaQueryWrapper<Channel> w = new LambdaQueryWrapper<>();
        String kw = blankToNull(query.keyword());
        if (kw != null) {
            w.and(x -> x.like(Channel::getCode, kw).or().like(Channel::getName, kw));
        }
        if (validStatus(query.status())) {
            w.eq(Channel::getStatus, query.status().trim().toUpperCase());
        }
        w.orderByDesc(Channel::getIsDefault).orderByAsc(Channel::getId);
        List<Channel> all = channelMapper.selectList(w);
        List<Channel> rows = page(all, query.page(), query.pageSize());
        return new PageVo<>(rows.stream().map(this::toVo).toList(), all.size());
    }

    /** 渠道详情：基本信息 + 关联路由规则概要（仅持 channel:route:view 时返回路由）。 */
    public ChannelDetailVo detail(String id) {
        if (id == null || id.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "渠道ID不能为空");
        Channel c = channelMapper.selectById(id);
        if (c == null) throw new BizException(ErrorCode.NOT_FOUND, "渠道不存在");
        StoreStaff current = AuthContext.get();
        List<RouteRuleBriefVo> routes = current != null && current.hasPermission("channel:route:view")
                ? routeMapper.selectList(new LambdaQueryWrapper<ChannelRouteRule>()
                        .eq(ChannelRouteRule::getChannelId, id)
                        .orderByAsc(ChannelRouteRule::getPriority))
                        .stream()
                        .map(r -> new RouteRuleBriefVo(r.getId(), r.getName(), r.getTriggerCondition(),
                                r.getPriority(), r.getStatus()))
                        .toList()
                : List.of();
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

    /** 渠道日志：默认近 24 小时；hours=null/0 或 all=true 时查询全部历史。 */
    public PageVo<ChannelLogVo> logs(ChannelLogQuery q) {
        return logs(q, 24);
    }

    public PageVo<ChannelLogVo> logs(ChannelLogQuery q, Integer hours) {
        ChannelLogQuery query = q == null ? new ChannelLogQuery(null, null, 1, 20) : q;
        LambdaQueryWrapper<ChannelLog> w = new LambdaQueryWrapper<>();
        if (notBlank(query.channelId())) w.eq(ChannelLog::getChannelId, query.channelId());
        if (notBlank(query.level())) w.eq(ChannelLog::getLevel, query.level().trim().toUpperCase());
        if (hours != null && hours > 0) w.ge(ChannelLog::getCreatedAt, LocalDateTime.now().minusHours(hours));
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

    /** 真实网关埋点指标汇总（四格指标 + 每渠道 TPS / 成功率 / 趋势 / 告警状态）。 */
    public ChannelMetricsService.OverviewVo overview() {
        return metricsService.overview(channelMapper.selectList(null));
    }

    /** 管理端路由预览：按当前规则与配置计算命中规则与通道顺序（只读，不写订单）。 */
    public RoutePreviewVo previewRoute(RoutePreviewReq req) {
        ChannelRouteDecisionService.RouteDecision d = decisionService.decide(
                tenant(), req == null || req.amountFen() == null ? 0 : req.amountFen(),
                req == null ? null : req.payMethod(), req == null ? null : req.terminal());
        return new RoutePreviewVo(d.ruleId(), d.ruleName(), d.primaryChannelId(), d.sequence(), d.condition());
    }

    // ==================== 渠道配置写操作 ====================

    /** 新增渠道：基础配置需 channel:route:edit；设置费率或商户号另需 channel:fee:edit。 */
    @Transactional
    public synchronized ChannelVo createChannel(ChannelWriteReq req, String idemKey) {
        requireConfigPermission();
        validateChannelWrite(req);
        StoreStaff current = AuthContext.require();
        Object cached = replay(current.getTenantId(), idemKey);
        if (cached != null) return (ChannelVo) cached;

        LambdaQueryWrapper<Channel> dup = new LambdaQueryWrapper<Channel>()
                .eq(Channel::getCode, req.code().trim().toUpperCase());
        if (channelMapper.selectCount(dup) > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "渠道编码已存在：" + req.code());
        }
        Channel c = new Channel();
        c.setId(TimeUtil.newId("CH"));
        c.setTenantId(current.getTenantId());
        c.setCode(req.code().trim().toUpperCase());
        c.setName(req.name().trim());
        c.setMerchantNo(blankToNull(req.merchantNo()));
        c.setFeeRate(req.feeRate() == null ? 0 : req.feeRate());
        c.setSupportedMethods(normalizeMethods(req.supportedMethods()));
        c.setStatus(req.status() == null ? "ENABLED" : req.status().trim().toUpperCase());
        c.setIsDefault(Boolean.TRUE.equals(req.isDefault()) ? 1 : 0);
        c.setCreatedAt(LocalDateTime.now());
        if (c.getIsDefault() == 1) clearDefault();
        channelMapper.insert(c);
        auditService.record("CHANNEL_CREATE", "CHANNEL", c.getId(),
                detail("code", c.getCode(), "name", c.getName(), "feeRate", c.getFeeRate(),
                        "merchantNo", maskMerchantNo(c.getMerchantNo()),
                        "status", c.getStatus(), "isDefault", c.getIsDefault()));
        ChannelVo vo = toVo(c);
        remember(current.getTenantId(), idemKey, vo);
        return vo;
    }

    /** 编辑渠道：基础字段需 channel:route:edit；费率/商户号变更另需 channel:fee:edit 并审计前后值。 */
    @Transactional
    public synchronized ChannelVo updateChannel(String id, ChannelWriteReq req, String idemKey) {
        requireConfigPermission();
        validateChannelWrite(req);
        StoreStaff current = AuthContext.require();
        Object cached = replay(current.getTenantId(), idemKey);
        if (cached != null) return (ChannelVo) cached;

        Channel c = channelMapper.selectById(id);
        if (c == null) throw new BizException(ErrorCode.NOT_FOUND, "渠道不存在");
        if (!Objects.equals(c.getCode(), req.code().trim().toUpperCase())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "渠道编码不可修改");
        }
        String newMerchant = blankToNull(req.merchantNo());
        int newFee = req.feeRate() == null ? 0 : req.feeRate();
        // 留空表示不修改商户号：不得把内存实体置 null，否则回显与审计快照与库内真实值不一致
        boolean merchantChanged = newMerchant != null && !Objects.equals(c.getMerchantNo(), newMerchant);
        if (!Objects.equals(c.getFeeRate(), newFee) || merchantChanged) {
            requireFeePermission();
        }
        Map<String, Object> before = detail("merchantNo", maskMerchantNo(c.getMerchantNo()),
                "feeRate", c.getFeeRate(), "status", c.getStatus(),
                "supportedMethods", c.getSupportedMethods(), "isDefault", c.getIsDefault());
        c.setName(req.name().trim());
        if (newMerchant != null) c.setMerchantNo(newMerchant);
        c.setFeeRate(newFee);
        c.setSupportedMethods(normalizeMethods(req.supportedMethods()));
        c.setStatus(req.status() == null ? c.getStatus() : req.status().trim().toUpperCase());
        if (Boolean.TRUE.equals(req.isDefault())) clearDefault();
        c.setIsDefault(Boolean.TRUE.equals(req.isDefault()) ? 1 : 0);
        channelMapper.updateById(c);
        auditService.record("CHANNEL_UPDATE", "CHANNEL", id, detail(
                "before", before,
                "after", detail("merchantNo", maskMerchantNo(c.getMerchantNo()),
                        "feeRate", c.getFeeRate(), "status", c.getStatus(),
                        "supportedMethods", c.getSupportedMethods(), "isDefault", c.getIsDefault())));
        ChannelVo vo = toVo(c);
        remember(current.getTenantId(), idemKey, vo);
        return vo;
    }

    /** 启用/停用渠道；不影响已创建订单。 */
    @Transactional
    public synchronized ChannelVo setStatus(String id, String status, String idemKey) {
        requireConfigPermission();
        if (!validStatus(status)) throw new BizException(ErrorCode.BAD_REQUEST, "渠道状态仅支持 ENABLED / DISABLED");
        StoreStaff current = AuthContext.require();
        Object cached = replay(current.getTenantId(), idemKey);
        if (cached != null) return (ChannelVo) cached;

        Channel c = channelMapper.selectById(id);
        if (c == null) throw new BizException(ErrorCode.NOT_FOUND, "渠道不存在");
        String before = c.getStatus();
        String target = status.trim().toUpperCase();
        c.setStatus(target);
        channelMapper.updateById(c);
        auditService.record("CHANNEL_STATUS", "CHANNEL", id, Map.of("before", before, "after", target));
        ChannelVo vo = toVo(c);
        remember(current.getTenantId(), idemKey, vo);
        return vo;
    }

    /** 指定默认渠道：同一租户仅一个默认。 */
    @Transactional
    public synchronized ChannelVo setDefault(String id, String idemKey) {
        requireConfigPermission();
        StoreStaff current = AuthContext.require();
        Object cached = replay(current.getTenantId(), idemKey);
        if (cached != null) return (ChannelVo) cached;

        Channel c = channelMapper.selectById(id);
        if (c == null) throw new BizException(ErrorCode.NOT_FOUND, "渠道不存在");
        if (!"ENABLED".equals(c.getStatus())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "已停用渠道不可设为默认");
        }
        clearDefault();
        c.setIsDefault(1);
        channelMapper.updateById(c);
        auditService.record("CHANNEL_DEFAULT", "CHANNEL", id, Map.of("name", c.getName()));
        ChannelVo vo = toVo(c);
        remember(current.getTenantId(), idemKey, vo);
        return vo;
    }

    // ==================== 路由规则写操作 ====================

    /** 新增/编辑路由规则：channel:route:edit（敏感操作，强制审计）。 */
    @Transactional
    public synchronized RouteRuleVo saveRouteRule(String id, RouteRuleWriteReq req, String idemKey) {
        StoreStaff current = AuthContext.require();
        if (!current.hasPermission("channel:route:edit")) {
            throw new BizException(ErrorCode.NO_PERMISSION, "无功能权限：channel:route:edit");
        }
        validateRouteWrite(req);
        Object cached = replay(current.getTenantId(), idemKey);
        if (cached != null) return (RouteRuleVo) cached;

        ChannelRouteRule r;
        String action;
        if (id == null || id.isBlank()) {
            r = new ChannelRouteRule();
            r.setId(TimeUtil.newId("RR"));
            r.setTenantId(current.getTenantId());
            r.setCreatedAt(LocalDateTime.now());
            action = "ROUTE_RULE_CREATE";
        } else {
            r = routeMapper.selectById(id);
            if (r == null) throw new BizException(ErrorCode.NOT_FOUND, "路由规则不存在");
            action = "ROUTE_RULE_UPDATE";
        }
        r.setName(req.name().trim());
        r.setTriggerCondition(blankToNull(req.triggerCondition()));
        r.setChannelId(req.channelId());
        r.setPriority(req.priority() == null ? 10 : req.priority());
        r.setStatus(req.status() == null ? 1 : req.status());
        if (id == null || id.isBlank()) routeMapper.insert(r); else routeMapper.updateById(r);
        auditService.record(action, "ROUTE_RULE", r.getId(),
                detail("name", r.getName(), "when", r.getTriggerCondition() == null ? "" : r.getTriggerCondition(),
                        "channelId", r.getChannelId(), "priority", r.getPriority(), "status", r.getStatus()));
        RouteRuleVo vo = toRouteVo(r, channelNames().get(r.getChannelId()));
        remember(current.getTenantId(), idemKey, vo);
        return vo;
    }

    /** 启用/停用路由规则。 */
    @Transactional
    public synchronized RouteRuleVo setRouteStatus(String id, Integer status, String idemKey) {
        StoreStaff current = AuthContext.require();
        if (!current.hasPermission("channel:route:edit")) {
            throw new BizException(ErrorCode.NO_PERMISSION, "无功能权限：channel:route:edit");
        }
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "规则状态仅支持 1（生效）/ 0（停用）");
        }
        Object cached = replay(current.getTenantId(), idemKey);
        if (cached != null) return (RouteRuleVo) cached;

        ChannelRouteRule r = routeMapper.selectById(id);
        if (r == null) throw new BizException(ErrorCode.NOT_FOUND, "路由规则不存在");
        Integer before = r.getStatus();
        r.setStatus(status);
        routeMapper.updateById(r);
        auditService.record("ROUTE_RULE_STATUS", "ROUTE_RULE", id, Map.of("before", before, "after", status));
        RouteRuleVo vo = toRouteVo(r, channelNames().get(r.getChannelId()));
        remember(current.getTenantId(), idemKey, vo);
        return vo;
    }

    // ---- 内部工具 ----

    private void requireConfigPermission() {
        StoreStaff current = AuthContext.require();
        if (!current.hasPermission("channel:route:edit")) {
            throw new BizException(ErrorCode.NO_PERMISSION, "无渠道配置权限：channel:route:edit");
        }
    }

    private void requireFeePermission() {
        StoreStaff current = AuthContext.require();
        if (!current.hasPermission("channel:fee:edit")) {
            throw new BizException(ErrorCode.NO_PERMISSION, "资金参数需独立授权：channel:fee:edit");
        }
    }

    private void validateChannelWrite(ChannelWriteReq req) {
        if (req == null) throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        if (req.code() == null || !req.code().trim().matches("^[A-Za-z0-9_]{2,32}$")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "渠道编码须为 2-32 位字母、数字或下划线");
        }
        if (req.name() == null || req.name().isBlank() || req.name().trim().length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "渠道名称必填且不超过 64 字");
        }
        if (req.feeRate() != null && (req.feeRate() < 0 || req.feeRate() > 10000)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "费率须为 0-10000 的万分比整数");
        }
        if (req.status() != null && !validStatus(req.status())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "渠道状态仅支持 ENABLED / DISABLED");
        }
        if (req.supportedMethods() == null || req.supportedMethods().isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请至少选择一种支持方式");
        }
        for (String m : req.supportedMethods()) {
            if (m == null || !METHODS.contains(m.trim().toUpperCase())) {
                throw new BizException(ErrorCode.BAD_REQUEST, "不支持的支付方式：" + m);
            }
        }
        if (req.merchantNo() != null && req.merchantNo().trim().length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "商户号不能超过 64 位");
        }
    }

    private void validateRouteWrite(RouteRuleWriteReq req) {
        if (req == null || req.name() == null || req.name().isBlank() || req.name().trim().length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "规则名称必填且不超过 64 字");
        }
        if (req.channelId() != null && !req.channelId().isBlank()) {
            Channel c = channelMapper.selectById(req.channelId());
            if (c == null) throw new BizException(ErrorCode.BAD_REQUEST, "目标渠道不存在");
            if (!"ENABLED".equals(c.getStatus())) throw new BizException(ErrorCode.BAD_REQUEST, "目标渠道已停用");
        }
        if (req.priority() != null && req.priority() < 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "优先级不能为负数");
        }
        if (req.status() != null && req.status() != 0 && req.status() != 1) {
            throw new BizException(ErrorCode.BAD_REQUEST, "规则状态仅支持 1（生效）/ 0（停用）");
        }
        ChannelRouteDecisionService.validateCondition(req.triggerCondition());
    }

    private void clearDefault() {
        for (Channel c : channelMapper.selectList(new LambdaQueryWrapper<Channel>().eq(Channel::getIsDefault, 1))) {
            c.setIsDefault(0);
            channelMapper.updateById(c);
        }
    }

    private Object replay(String tenant, String idemKey) {
        if (idemKey == null || idemKey.isBlank()) return null;
        return idempotency.get(tenant + "|" + idemKey.trim());
    }

    private void remember(String tenant, String idemKey, Object result) {
        if (idemKey != null && !idemKey.isBlank()) {
            idempotency.putIfAbsent(tenant + "|" + idemKey.trim(), result);
        }
    }

    private String tenant() {
        StoreStaff current = AuthContext.get();
        return current == null || current.getTenantId() == null ? "T001" : current.getTenantId();
    }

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

    /** 商户号脱敏：任何非空值均隐藏中间部分；长度 ≤8 保留首尾各 1 位，不原样返回。 */
    /** 审计明细构造：Map.of 不接受 null，商户号/条件等可空字段统一用可空 Map 承载，避免 NPE 伪装成 50000。 */
    private static Map<String, Object> detail(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static String maskMerchantNo(String no) {
        if (no == null || no.isEmpty()) return no;
        if (no.length() <= 1) return "*";
        if (no.length() <= 8) return no.substring(0, 1) + "****" + no.substring(no.length() - 1);
        return no.substring(0, 4) + "****" + no.substring(no.length() - 4);
    }

    private static boolean validStatus(String s) {
        if (!notBlank(s)) return false;
        String v = s.trim().toUpperCase();
        return "ENABLED".equals(v) || "DISABLED".equals(v);
    }

    /** 内存分页（项目未注册 MyBatis-Plus 分页插件；DDL/DML 授权后可与分页插件一并优化）。 */
    private static <T> List<T> page(List<T> all, Integer page, Integer pageSize) {
        long p = page == null || page < 1 ? 1 : page;
        long size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        int from = (int) Math.min((p - 1) * size, all.size());
        int to = (int) Math.min(from + size, all.size());
        return all.subList(from, to);
    }

    private static String normalizeMethods(List<String> methods) {
        return methods.stream().map(m -> m.trim().toUpperCase(Locale.ROOT)).collect(Collectors.joining(","));
    }

    private static boolean notBlank(String s) { return s != null && !s.isBlank(); }
    private static String blankToNull(String s) { return notBlank(s) ? s.trim() : null; }
}
