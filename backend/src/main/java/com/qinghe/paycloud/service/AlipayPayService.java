package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.common.TraceContext;
import com.qinghe.paycloud.config.AlipayProperties;
import com.qinghe.paycloud.entity.ChannelLog;
import com.qinghe.paycloud.entity.OrderEvent;
import com.qinghe.paycloud.entity.Payment;
import com.qinghe.paycloud.entity.StoreOrder;
import com.qinghe.paycloud.gateway.AlipayGateway;
import com.qinghe.paycloud.mapper.ChannelLogMapper;
import com.qinghe.paycloud.mapper.OrderEventMapper;
import com.qinghe.paycloud.mapper.PaymentMapper;
import com.qinghe.paycloud.mapper.StoreOrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 支付宝当面付异步通知入账与主动查单补偿。
 * 资金纪律：RSA2 验签 + 四校验 + 幂等 + SELECT FOR UPDATE 行锁 + 事务 + 渠道/事件留痕。
 * 无登录上下文入口先全局定位订单租户，再绑定 AuthContext 执行带 tenant_id 的业务 SQL，隔离不被绕过。
 */
@Service
public class AlipayPayService {

    private static final Logger log = LoggerFactory.getLogger(AlipayPayService.class);

    private final StoreOrderMapper orderMapper;
    private final PaymentMapper paymentMapper;
    private final ChannelLogMapper channelLogMapper;
    private final OrderEventMapper orderEventMapper;
    private final AlipayGateway gateway;
    private final AlipayProperties props;
    private final AdminAccountService accountService;
    private final ObjectProvider<AlipayPayService> selfProvider;

    public AlipayPayService(StoreOrderMapper orderMapper, PaymentMapper paymentMapper,
                            ChannelLogMapper channelLogMapper, OrderEventMapper orderEventMapper,
                            AlipayGateway gateway, AlipayProperties props, AdminAccountService accountService,
                            ObjectProvider<AlipayPayService> selfProvider) {
        this.orderMapper = orderMapper;
        this.paymentMapper = paymentMapper;
        this.channelLogMapper = channelLogMapper;
        this.orderEventMapper = orderEventMapper;
        this.gateway = gateway;
        this.props = props;
        this.accountService = accountService;
        this.selfProvider = selfProvider;
    }

    /** 处理支付宝异步通知，返回是否验签与校验通过（决定响应 success / failure） */
    public boolean handleNotify(Map<String, String> params) {
        if (!gateway.verifyNotify(params)) {
            channelLog("WARN", "ALIPAY_NOTIFY_VERIFY_FAIL", "sign=" + brief(params.get("sign")));
            return false;
        }
        String appId = params.get("app_id");
        String sellerId = params.get("seller_id");
        String outTradeNo = params.get("out_trade_no");
        String tradeNo = params.get("trade_no");
        String tradeStatus = params.get("trade_status");
        String totalAmount = params.get("total_amount");
        if (!props.getAppId().equals(appId) || !props.getSellerId().equals(sellerId)
                || outTradeNo == null || outTradeNo.isBlank() || totalAmount == null) {
            channelLog("WARN", "ALIPAY_NOTIFY_CHECK_FAIL",
                    "out_trade_no=" + brief(outTradeNo) + " app_id=" + brief(appId));
            return false;
        }
        StoreOrder probe = orderMapper.selectByOrderNoGlobal(outTradeNo);
        if (probe == null) {
            channelLog("WARN", "ALIPAY_NOTIFY_ORDER_NOT_FOUND", "out_trade_no=" + brief(outTradeNo));
            return false;
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(totalAmount);
        } catch (Exception e) {
            channelLog("WARN", "ALIPAY_NOTIFY_AMOUNT_INVALID", "out_trade_no=" + brief(outTradeNo));
            return false;
        }
        BigDecimal expected = BigDecimal.valueOf(probe.getAmount(), 2);
        if (amount.compareTo(expected) != 0) {
            channelLog("WARN", "ALIPAY_NOTIFY_AMOUNT_MISMATCH",
                    "out_trade_no=" + brief(outTradeNo) + " got=" + amount + " expected=" + expected);
            return false;
        }
        boolean paid = "TRADE_SUCCESS".equals(tradeStatus) || "TRADE_FINISHED".equals(tradeStatus);
        if (!paid) {
            channelLog("INFO", "ALIPAY_NOTIFY_" + brief(tradeStatus), "out_trade_no=" + brief(outTradeNo));
            return true;
        }
        final String tenantId = probe.getTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            channelLog("WARN", "ALIPAY_NOTIFY_TENANT_MISSING", "out_trade_no=" + brief(outTradeNo));
            return false;
        }
        AuthContext.runWithTenant(tenantId, () -> {
            // 经代理调用确保 @Transactional 生效；确认成功后在事务外触发 04 分账
            boolean newlyConfirmed = selfProvider.getObject().confirmSuccess(
                    probe.getId(), tradeNo, params.get("notify_id"), totalAmount, tradeStatus, "NOTIFY");
            if (newlyConfirmed) triggerSplit(probe.getId(), probe.getAmount());
        });
        return true;
    }

    /** 入账核心：行锁 + 幂等 + 事务；异步通知与主动查单共用 */
    @Transactional
    public boolean confirmSuccess(String orderId, String tradeNo, String notifyId,
                                  String totalAmount, String tradeStatus, String source) {
        StoreOrder locked = orderMapper.selectForUpdate(orderId);
        if (locked == null) return false;
        if ("SUCCESS".equals(locked.getStatus())) {
            channelLog(locked.getTenantId(), locked.getChannelId(), "INFO",
                    "ALIPAY_DUPLICATE_" + source, "order_no=" + brief(locked.getOrderNo()));
            return false;
        }
        if (!"PENDING".equals(locked.getStatus())) {
            channelLog(locked.getTenantId(), locked.getChannelId(), "WARN", "ALIPAY_STATUS_CONFLICT",
                    "order_no=" + brief(locked.getOrderNo()) + " status=" + locked.getStatus());
            return false;
        }
        if (totalAmount != null) {
            try {
                if (new BigDecimal(totalAmount).compareTo(BigDecimal.valueOf(locked.getAmount(), 2)) != 0) {
                    channelLog(locked.getTenantId(), locked.getChannelId(), "WARN",
                            "ALIPAY_AMOUNT_MISMATCH", "order_no=" + brief(locked.getOrderNo()));
                    return false;
                }
            } catch (Exception e) {
                return false;
            }
        }
        LocalDateTime now = LocalDateTime.now();
        locked.setStatus("SUCCESS");
        locked.setTradeNo(tradeNo);
        // 以预下单 ROUTE_DECISION 落库的渠道为准，仅旧单缺失时回退默认配置，避免覆盖路由快照
        if (locked.getChannelId() == null || locked.getChannelId().isBlank()) {
            locked.setChannelId(props.getChannelId());
        }
        orderMapper.updateById(locked);

        paymentMapper.selectList(new LambdaQueryWrapper<Payment>()
                        .eq(Payment::getOrderId, orderId))
                .forEach(p -> {
                    if ("PENDING".equals(p.getStatus())) {
                        p.setStatus("SUCCESS");
                        p.setPaidAt(now);
                        if (p.getChannelId() == null || p.getChannelId().isBlank()) {
                            p.setChannelId(locked.getChannelId());
                        }
                        paymentMapper.updateById(p);
                    }
                });

        OrderEvent event = new OrderEvent();
        event.setId(TimeUtil.newId("ev"));
        event.setTenantId(locked.getTenantId());
        event.setOrderId(orderId);
        event.setEventType("ALIPAY_" + source);
        event.setStatusCode(tradeStatus == null ? "TRADE_SUCCESS" : tradeStatus);
        event.setDescription("支付宝当面付入账 " + brief(locked.getOrderNo()) + " trade_no=" + brief(tradeNo));
        event.setCreatedAt(now);
        orderEventMapper.insert(event);

        channelLog(locked.getTenantId(), locked.getChannelId(), "INFO", "ALIPAY_PAID_" + source,
                "order_no=" + brief(locked.getOrderNo()) + " trade_no=" + brief(tradeNo)
                        + " notify_id=" + brief(notifyId) + " amount_fen=" + locked.getAmount()
                        + " traceId=" + TraceContext.current());
        return true;
    }

    /** 主动查单与超时关单补偿：扫描超过二维码有效期的 PENDING 订单（无登录上下文，按订单所属租户逐笔绑定） */
    @Scheduled(fixedDelayString = "${alipay.query-interval-ms:60000}")
    public void compensatePendingOrders() {
        LocalDateTime now = LocalDateTime.now();
        // F16：首次查单等待取「二维码有效期+10s」与「query-first-delay-seconds」较小值，缩短悬挂窗口
        long firstDelay = Math.max(1L, props.getQueryFirstDelaySeconds());
        LocalDateTime threshold = now.minusSeconds(Math.min(props.getQrExpireSeconds() + 10L, firstDelay));
        List<StoreOrder> pending = orderMapper.selectPendingAlipayGlobal(threshold);
        for (StoreOrder order : pending) {
            String tenantId = order.getTenantId();
            if (tenantId == null || tenantId.isBlank()) continue;
            AuthContext.runWithTenant(tenantId, () -> {
                try {
                    AlipayGateway.TradeResult result = gateway.queryTrade(order.getOrderNo());
                    if (result.isSuccess()) {
                        if (result.totalAmount() != null && !result.totalAmount().isBlank()) {
                            if (new BigDecimal(result.totalAmount())
                                    .compareTo(BigDecimal.valueOf(order.getAmount(), 2)) != 0) {
                                channelLog(order.getTenantId(), order.getChannelId(), "WARN",
                                        "ALIPAY_QUERY_AMOUNT_MISMATCH", "order_no=" + brief(order.getOrderNo()));
                                return;
                            }
                        }
                        boolean ok = selfProvider.getObject().confirmSuccess(order.getId(), result.tradeNo(), null,
                                result.totalAmount(), result.tradeStatus(), "QUERY");
                        if (ok) triggerSplit(order.getId(), order.getAmount());
                        return;
                    }
                    // 超过 3 分钟仍 PENDING 且支付宝侧未支付：主动关单，避免长时悬挂
                    if (order.getCreatedAt() != null && order.getCreatedAt().isBefore(now.minusMinutes(3))) {
                        closeOrder(order.getId());
                    }
                } catch (Exception e) {
                    String msg = e.getMessage() == null ? "" : e.getMessage();
                    if (msg.contains("交易不存在")) {
                        closeOrder(order.getId());
                    } else {
                        log.warn("支付宝查单补偿异常 orderNo={} err={}", order.getOrderNo(), msg);
                    }
                }
            });
        }
    }

    /**
     * 关闭未支付支付宝订单：先调用 alipay.trade.close，成功后再落本地 CLOSED。
     * 支付宝侧关闭失败时保持 PENDING，避免本地已关但用户仍能扫码付款造成资金悬挂。
     */
    public boolean closeOrder(String orderId) {
        StoreOrder order = orderMapper.selectById(orderId);
        if (order == null) return true;
        if (!"ALIPAY_QR".equals(order.getPayMethod())) return false;
        if ("CLOSED".equals(order.getStatus()) || "SUCCESS".equals(order.getStatus())) return true;
        if (!"PENDING".equals(order.getStatus())) return false;
        if (!gateway.closeTrade(order.getOrderNo())) {
            channelLog(order.getTenantId(), order.getChannelId(), "WARN",
                    "ALIPAY_CLOSE_FAIL", "order_no=" + brief(order.getOrderNo()));
            return false;
        }
        boolean ok = selfProvider.getObject().markClosed(orderId);
        channelLog(order.getTenantId(), order.getChannelId(), "INFO",
                "ALIPAY_CLOSED", "order_no=" + brief(order.getOrderNo()));
        return ok;
    }

    /** F16 显式核对结果：closed=本地已安全关闭，paid=查单发现已支付并已入账 */
    public record ReconcileResult(boolean closed, boolean paid, String status, String message) {}

    /**
     * F16 关单失败后的「核对并关闭本地单」：先主动查支付宝真实交易状态，
     * 确认未支付（或交易不存在）才落本地 CLOSED；已支付则入账；查单失败绝不盲关，防止用户仍能扫码付款。
     */
    public ReconcileResult reconcileAndClose(String orderId) {
        StoreOrder order = orderMapper.selectById(orderId);
        if (order == null) return new ReconcileResult(false, false, "NOT_FOUND", "订单不存在");
        if (!"ALIPAY_QR".equals(order.getPayMethod())) {
            return new ReconcileResult(false, false, order.getStatus(), "非支付宝扫码订单，无需核对关单");
        }
        if (!"PENDING".equals(order.getStatus())) {
            return new ReconcileResult(false, false, order.getStatus(), "订单当前状态无需关闭");
        }
        String tenantId = order.getTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            return new ReconcileResult(false, false, order.getStatus(), "订单缺少租户归属，无法核对支付宝交易");
        }
        ReconcileResult[] holder = new ReconcileResult[1];
        AuthContext.runWithTenant(tenantId, () -> holder[0] = doReconcileAndClose(order));
        return holder[0];
    }

    private ReconcileResult doReconcileAndClose(StoreOrder order) {
        try {
            AlipayGateway.TradeResult result = gateway.queryTrade(order.getOrderNo());
            if (result.isSuccess()) {
                if (result.totalAmount() != null && !result.totalAmount().isBlank()
                        && new BigDecimal(result.totalAmount())
                                .compareTo(BigDecimal.valueOf(order.getAmount(), 2)) != 0) {
                    return new ReconcileResult(false, false, "AMOUNT_MISMATCH", "支付宝侧金额与本地不一致，请人工核对");
                }
                boolean ok = selfProvider.getObject().confirmSuccess(order.getId(), result.tradeNo(), null,
                        result.totalAmount(), result.tradeStatus(), "QUERY");
                if (ok) triggerSplit(order.getId(), order.getAmount());
                return new ReconcileResult(false, ok, ok ? "SUCCESS" : order.getStatus(),
                        ok ? "支付宝侧已支付，已完成入账" : "支付入账未成功，请稍后重试");
            }
            if (gateway.closeTrade(order.getOrderNo()) && selfProvider.getObject().markClosed(order.getId())) {
                channelLog(order.getTenantId(), order.getChannelId(), "INFO", "ALIPAY_CLOSED",
                        "order_no=" + brief(order.getOrderNo()) + " source=RECONCILE");
                return new ReconcileResult(true, false, "CLOSED", "已核对支付宝未支付并关闭本地单");
            }
            return new ReconcileResult(false, false, order.getStatus(), "支付宝关单未成功，请重试或等待自动补偿");
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "" : e.getMessage();
            if (msg.contains("交易不存在") || msg.contains("ACQ.TRADE_NOT_EXIST")) {
                if (selfProvider.getObject().markClosed(order.getId())) {
                    channelLog(order.getTenantId(), order.getChannelId(), "INFO", "ALIPAY_CLOSED",
                            "order_no=" + brief(order.getOrderNo()) + " source=RECONCILE_NOT_EXIST");
                    return new ReconcileResult(true, false, "CLOSED", "支付宝交易不存在，已关闭本地单");
                }
            }
            channelLog(order.getTenantId(), order.getChannelId(), "WARN", "ALIPAY_CLOSE_FAIL",
                    "order_no=" + brief(order.getOrderNo()) + " reason=" + brief(msg));
            return new ReconcileResult(false, false, order.getStatus(),
                    "支付宝查单未成功，为避免重复支付暂不关闭本地单");
        }
    }

    /** 落本地关单状态与事件（须在事务内，由代理调用） */
    @Transactional
    public boolean markClosed(String orderId) {
        StoreOrder locked = orderMapper.selectForUpdate(orderId);
        if (locked == null || !"PENDING".equals(locked.getStatus())) return false;
        LocalDateTime now = LocalDateTime.now();
        locked.setStatus("CLOSED");
        orderMapper.updateById(locked);
        paymentMapper.selectList(new LambdaQueryWrapper<Payment>()
                        .eq(Payment::getOrderId, orderId))
                .forEach(p -> {
                    if ("PENDING".equals(p.getStatus())) {
                        p.setStatus("CLOSED");
                        paymentMapper.updateById(p);
                    }
                });
        OrderEvent event = new OrderEvent();
        event.setId(TimeUtil.newId("ev"));
        event.setTenantId(locked.getTenantId());
        event.setOrderId(orderId);
        event.setEventType("ALIPAY_CLOSE");
        event.setStatusCode("CLOSED");
        event.setDescription("支付宝未支付订单关闭 " + brief(locked.getOrderNo()));
        event.setCreatedAt(now);
        orderEventMapper.insert(event);
        return true;
    }

    /** 支付入账后尝试触发 04 分账；分账失败仅记日志，不影响已确认的支付结果 */
    private void triggerSplit(String orderId, long amountFen) {
        try {
            accountService.execute(orderId, amountFen);
        } catch (Exception e) {
            log.warn("支付宝入账后触发 04 分账失败 orderId={} err={}", orderId, e.getMessage());
            channelLog("WARN", "ALIPAY_SPLIT_TRIGGER_FAIL",
                    "order_id=" + brief(orderId) + " reason=" + brief(e.getMessage()));
        }
    }

    private void channelLog(String level, String event, String detail) {
        var ctx = AuthContext.get();
        channelLog(ctx == null ? null : ctx.getTenantId(), null, level, event, detail);
    }

    /** 优先使用订单上的租户与渠道；无租户时显式告警，不再静默跳过 */
    private void channelLog(String tenantId, String channelId, String level, String event, String detail) {
        try {
            if (tenantId == null || tenantId.isBlank()) {
                log.warn("渠道日志无法落库：缺少租户来源 event={} traceId={}", event, TraceContext.current());
                return;
            }
            ChannelLog cl = new ChannelLog();
            cl.setId(TimeUtil.newId("cl"));
            cl.setTenantId(tenantId);
            cl.setChannelId(channelId == null || channelId.isBlank() ? props.getChannelId() : channelId);
            cl.setLevel(level);
            cl.setEventType(event);
            cl.setTraceId(TraceContext.current());
            String content = event + " " + (detail == null ? "" : detail);
            cl.setContent(content.length() > 500 ? content.substring(0, 500) : content);
            cl.setCreatedAt(LocalDateTime.now());
            channelLogMapper.insert(cl);
        } catch (Exception e) {
            log.warn("渠道日志写入失败：{}", e.getMessage());
        }
    }

    private static String brief(String v) {
        if (v == null) return "";
        return v.length() > 64 ? v.substring(0, 64) : v;
    }
}
