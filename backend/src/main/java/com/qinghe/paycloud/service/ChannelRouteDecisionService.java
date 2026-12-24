package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.entity.Channel;
import com.qinghe.paycloud.entity.ChannelLog;
import com.qinghe.paycloud.entity.ChannelRouteRule;
import com.qinghe.paycloud.entity.OrderEvent;
import com.qinghe.paycloud.mapper.ChannelLogMapper;
import com.qinghe.paycloud.mapper.ChannelMapper;
import com.qinghe.paycloud.mapper.ChannelRouteRuleMapper;
import com.qinghe.paycloud.mapper.OrderEventMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 渠道中心（03）路由决策引擎：条件 → 有序通道列表。
 * 只读匹配已启用的 channel_route_rules，按 priority 升序取首个命中规则；
 * 通道顺序 = 命中规则目标渠道 + channel.fallback-sequence + 其余 ENABLED 渠道，
 * 且仅选择支持当前支付方式、状态 ENABLED 的真实配置渠道。
 *
 * D6 DDL 授权前不新增字段/表：规则命中与通道顺序快照写入既有 order_events，保证历史订单不受规则变更影响。
 */
@Service
public class ChannelRouteDecisionService {

    private static final Pattern ATOM = Pattern.compile(
            "^([a-zA-Z_]+)\\s*(>=|<=|!=|==|=|>|<|between)\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Set<String> FIELDS = Set.of("amount", "b2b", "method", "terminal", "hour", "fail_rate");
    private static final Set<String> NUMERIC_FIELDS = Set.of("amount", "hour", "fail_rate");
    private static final Map<String, Set<String>> METHOD_SUPPORT = Map.of(
            "alipay_qr", Set.of("F2F", "SCAN", "JSAPI"),
            "scan", Set.of("SCAN", "JSAPI"),
            "card", Set.of("CARD", "TRANSFER"),
            "balance", Set.of("BALANCE"));

    private final ChannelMapper channelMapper;
    private final ChannelRouteRuleMapper ruleMapper;
    private final ChannelLogMapper logMapper;
    private final OrderEventMapper orderEventMapper;
    private final ChannelMetricsService metrics;
    private final List<String> fallbackSequence;
    /** 已接入真实支付网关实现的渠道；其余渠道仅可记账式路由，不得伪造资金通道 */
    private final Set<String> liveGateways;

    public ChannelRouteDecisionService(ChannelMapper channelMapper, ChannelRouteRuleMapper ruleMapper,
                                       ChannelLogMapper logMapper, OrderEventMapper orderEventMapper,
                                       ChannelMetricsService metrics,
                                       @Value("${channel.fallback-sequence:CH_ALIPAY,CH_WECHAT}") String fallback,
                                       @Value("${channel.live-gateways:CH_ALIPAY}") String liveGateways) {
        this.channelMapper = channelMapper;
        this.ruleMapper = ruleMapper;
        this.logMapper = logMapper;
        this.orderEventMapper = orderEventMapper;
        this.metrics = metrics;
        this.fallbackSequence = Arrays.stream(fallback.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
        this.liveGateways = Arrays.stream(liveGateways.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }

    /** 保存规则前校验条件语法，拒绝未知字段与非法表达式。 */
    public static void validateCondition(String condition) {
        if (condition == null || condition.isBlank()) return;
        condition = protectBetween(condition);
        for (String gate : splitOr(condition)) {
            for (String atom : splitAnd(gate)) {
                Matcher m = ATOM.matcher(atom.trim());
                if (!m.matches()) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "路由条件格式不正确：" + atom);
                }
                String field = m.group(1).toLowerCase(Locale.ROOT);
                if (!FIELDS.contains(field)) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "不支持的路由条件字段：" + field);
                }
                String op = m.group(2).toLowerCase(Locale.ROOT);
                String val = m.group(3).trim();
                if (!NUMERIC_FIELDS.contains(field) && !Set.of("=", "==", "!=").contains(op)) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "字段 " + field + " 仅支持 = / != 比较：" + atom);
                }
                if ("between".equals(op)) {
                    if (!NUMERIC_FIELDS.contains(field) || !val.matches("\\s*-?\\d+(\\.\\d+)?\\s*~\\s*-?\\d+(\\.\\d+)?\\s*")) {
                        throw new BizException(ErrorCode.BAD_REQUEST, "between 条件须为「a and b」：" + atom);
                    }
                } else if (NUMERIC_FIELDS.contains(field) && !val.matches("-?\\d+(\\.\\d+)?")) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "路由条件数值不合法：" + atom);
                }
            }
        }
    }

    /** 按已配置渠道做通道决策（管理端预览与配置校验用）。 */
    public RouteDecision decide(String tenantId, long amountFen, String payMethod, String terminal) {
        return decide(tenantId, amountFen, payMethod, terminal, false);
    }

    /** 真实支付下单决策：仅选择已接入真实网关的通道，未开通通道自动切换并留痕。 */
    public RouteDecision decideForLive(String tenantId, long amountFen, String payMethod, String terminal) {
        return decide(tenantId, amountFen, payMethod, terminal, true);
    }

    /** 记账式收款下单决策：命中已启用渠道则返回决策；无可用通道时返回 null，不阻断既有收银台下单。 */
    public RouteDecision decideLedger(String tenantId, long amountFen, String payMethod, String terminal) {
        try {
            return decide(tenantId, amountFen, payMethod, terminal, false);
        } catch (BizException e) {
            return null;
        }
    }

    private RouteDecision decide(String tenantId, long amountFen, String payMethod, String terminal, boolean liveOnly) {
        Map<String, Channel> active = activeChannels(tenantId);
        LambdaQueryWrapper<ChannelRouteRule> q = new LambdaQueryWrapper<ChannelRouteRule>()
                .eq(ChannelRouteRule::getStatus, 1)
                .orderByAsc(ChannelRouteRule::getPriority)
                .orderByAsc(ChannelRouteRule::getId);
        if (tenantId != null && !tenantId.isBlank()) q.eq(ChannelRouteRule::getTenantId, tenantId);
        List<ChannelRouteRule> rules = ruleMapper.selectList(q);

        String method = payMethod == null ? "" : payMethod.toLowerCase(Locale.ROOT);
        Set<String> supported = METHOD_SUPPORT.getOrDefault(method, Set.of());
        ChannelRouteRule hit = null;
        for (ChannelRouteRule r : rules) {
            if (!matches(r.getTriggerCondition(), amountFen, payMethod, terminal, 0)) continue;
            // 命中规则目标渠道须已启用且支持当前支付方式；否则视为未命中，按后续顺序取可用渠道
            Channel target = r.getChannelId() == null ? null : active.get(r.getChannelId());
            if (target == null || !supports(target, supported)) continue;
            hit = r;
            break;
        }
        LinkedHashSet<String> sequence = new LinkedHashSet<>();
        if (hit != null && hit.getChannelId() != null && active.containsKey(hit.getChannelId())) {
            sequence.add(hit.getChannelId());
        }
        sequence.addAll(fallbackSequence);
        sequence.addAll(active.keySet());

        List<String> usable = new ArrayList<>();
        for (String id : sequence) {
            Channel c = active.get(id);
            if (c == null) continue;
            if (!supports(c, supported)) continue;
            if (liveOnly && !liveGateways.contains(id)) {
                recordFailover(tenantId, id, "真实支付网关未开通，按通道顺序切换");
                continue;
            }
            usable.add(id);
        }
        if (usable.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "当前无已启用且支持该支付方式的渠道，请先完成渠道配置");
        }
        return new RouteDecision(hit == null ? null : hit.getId(), hit == null ? "默认路由" : hit.getName(),
                usable.get(0), usable, hit == null ? "" : hit.getTriggerCondition());
    }

    /** 将决策结果写入 order_events，作为订单历史快照（与订单同事务）。 */
    public void recordDecision(String orderId, String tenantId, RouteDecision decision) {
        OrderEvent ev = new OrderEvent();
        ev.setId(TimeUtil.newId("oe"));
        ev.setTenantId(tenantId);
        ev.setOrderId(orderId);
        ev.setEventType("ROUTE_DECISION");
        ev.setStatusCode(decision.primaryChannelId());
        ev.setDescription("rule=" + decision.ruleName()
                + " | when=" + (decision.condition() == null ? "" : decision.condition())
                + " | then=" + String.join(">", decision.sequence()));
        ev.setCreatedAt(LocalDateTime.now());
        orderEventMapper.insert(ev);
    }

    /** 无可用渠道的记账式支付（离线/未归因）：明确写入路由事件，不伪造渠道、不参与渠道统计。 */
    public void recordOffline(String orderId, String tenantId, String payMethod) {
        OrderEvent ev = new OrderEvent();
        ev.setId(TimeUtil.newId("oe"));
        ev.setTenantId(tenantId);
        ev.setOrderId(orderId);
        ev.setEventType("ROUTE_DECISION");
        ev.setStatusCode("OFFLINE");
        ev.setDescription("rule=OFFLINE | method=" + (payMethod == null ? "" : payMethod)
                + " | 无可用记账渠道，按离线/未归因记录，不纳入渠道统计");
        ev.setCreatedAt(LocalDateTime.now());
        orderEventMapper.insert(ev);
    }

    private static boolean supports(Channel c, Set<String> supported) {
        String sm = c.getSupportedMethods();
        return sm == null || sm.isBlank() || supported.isEmpty()
                || Arrays.stream(sm.split(",")).map(String::trim).anyMatch(supported::contains);
    }

    /** 命中的通道无真实网关可用时记录结构化切换日志，禁止伪造成功。 */
    public void recordFailover(String tenantId, String channelId, String reason) {
        try {
            ChannelLog cl = new ChannelLog();
            cl.setId(TimeUtil.newId("cl"));
            cl.setTenantId(tenantId);
            cl.setChannelId(channelId);
            cl.setLevel("WARN");
            cl.setEventType("ROUTE_FAILOVER");
            cl.setContent("ROUTE_FAILOVER channel=" + channelId + " reason=" + reason);
            cl.setCreatedAt(LocalDateTime.now());
            logMapper.insert(cl);
            metrics.recordFailover(tenantId, channelId);
        } catch (Exception ignored) {
            // 日志失败不影响主业务异常返回
        }
    }

    private Map<String, Channel> activeChannels(String tenantId) {
        LambdaQueryWrapper<Channel> q = new LambdaQueryWrapper<Channel>().eq(Channel::getStatus, "ENABLED");
        if (tenantId != null && !tenantId.isBlank()) q.eq(Channel::getTenantId, tenantId);
        return channelMapper.selectList(q)
                .stream().collect(Collectors.toMap(Channel::getId, c -> c, (a, b) -> a));
    }

    private static boolean matches(String condition, long amountFen, String method, String terminal, double failRate) {
        if (condition == null || condition.isBlank()) return true;
        condition = protectBetween(condition);
        for (String gate : splitOr(condition)) {
            boolean all = true;
            for (String atom : splitAnd(gate)) {
                Matcher m = ATOM.matcher(atom.trim());
                if (!m.matches()) { all = false; break; }
                String field = m.group(1).toLowerCase(Locale.ROOT);
                String op = m.group(2).toLowerCase(Locale.ROOT);
                String val = m.group(3).trim();
                double actual = switch (field) {
                    case "amount" -> amountFen;
                    case "hour" -> LocalDateTime.now().getHour();
                    case "fail_rate" -> failRate;
                    case "b2b" -> 0;
                    default -> -1;
                };
                if (field.equals("method") || field.equals("terminal") || field.equals("b2b")) {
                    String cur = switch (field) {
                        case "method" -> method == null ? "" : method.toLowerCase(Locale.ROOT);
                        case "terminal" -> terminal == null ? "" : terminal.toUpperCase(Locale.ROOT);
                        default -> "false";
                    };
                    String expect = val.replace("\"", "").replace("'", "").trim();
                    if (field.equals("terminal")) expect = expect.toUpperCase(Locale.ROOT);
                    if (field.equals("b2b")) expect = expect.toLowerCase(Locale.ROOT);
                    boolean eq = cur.equals(expect);
                    if (op.equals("!=") ? eq : !eq) { all = false; break; }
                } else if ("between".equals(op)) {
                    String[] parts = val.split("~", 2);
                    double lo = Double.parseDouble(parts[0].trim());
                    double hi = Double.parseDouble(parts[1].trim());
                    if (actual < lo || actual > hi) { all = false; break; }
                } else {
                    double expect = Double.parseDouble(val);
                    boolean ok = switch (op) {
                        case ">" -> actual > expect;
                        case ">=" -> actual >= expect;
                        case "<" -> actual < expect;
                        case "<=" -> actual <= expect;
                        case "=", "==" -> Double.compare(actual, expect) == 0;
                        case "!=" -> Double.compare(actual, expect) != 0;
                        default -> false;
                    };
                    if (!ok) { all = false; break; }
                }
            }
            if (all) return true;
        }
        return false;
    }

    /** 先保护 between a and b 中的 and，避免被 AND 拆分器误切 */
    private static String protectBetween(String s) {
        return s.replaceAll("(?i)\\bbetween\\s+(\\d+)\\s+and\\s+(\\d+)\\b", "between $1~$2");
    }

    private static String[] splitOr(String s) { return s.split("(?i)\\s+OR\\s+"); }
    private static String[] splitAnd(String s) { return s.split("(?i)\\s+AND\\s+"); }

    public record RouteDecision(
            String ruleId, String ruleName, String primaryChannelId,
            List<String> sequence, String condition
    ) {}
}
