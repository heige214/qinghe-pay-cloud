package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.common.TraceContext;
import com.qinghe.paycloud.config.AlipayProperties;
import com.qinghe.paycloud.dto.StoreDtos.AlipayQrVo;
import com.qinghe.paycloud.dto.StoreDtos.CreateOrderReq;
import com.qinghe.paycloud.dto.StoreDtos.OrderItemReq;
import com.qinghe.paycloud.dto.StoreDtos.OrderVo;
import com.qinghe.paycloud.dto.StoreDtos.RefundReq;
import com.qinghe.paycloud.entity.Channel;
import com.qinghe.paycloud.entity.ChannelLog;
import com.qinghe.paycloud.entity.Member;
import com.qinghe.paycloud.entity.MemberLog;
import com.qinghe.paycloud.entity.OrderEvent;
import com.qinghe.paycloud.entity.OrderItem;
import com.qinghe.paycloud.entity.Payment;
import com.qinghe.paycloud.entity.Product;
import com.qinghe.paycloud.entity.ProductStore;
import com.qinghe.paycloud.entity.Refund;
import com.qinghe.paycloud.entity.Shift;
import com.qinghe.paycloud.entity.Store;
import com.qinghe.paycloud.entity.StoreOrder;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.gateway.AlipayGateway;
import com.qinghe.paycloud.gateway.AlipaySandboxGateway;
import com.qinghe.paycloud.mapper.ChannelLogMapper;
import com.qinghe.paycloud.mapper.ChannelMapper;
import com.qinghe.paycloud.mapper.MemberLogMapper;
import com.qinghe.paycloud.mapper.OrderEventMapper;
import com.qinghe.paycloud.mapper.RefundMapper;
import com.qinghe.paycloud.mapper.MemberMapper;
import com.qinghe.paycloud.mapper.OrderItemMapper;
import com.qinghe.paycloud.mapper.PaymentMapper;
import com.qinghe.paycloud.mapper.ProductMapper;
import com.qinghe.paycloud.mapper.ProductStoreMapper;
import com.qinghe.paycloud.mapper.ShiftMapper;
import com.qinghe.paycloud.mapper.StoreMapper;
import com.qinghe.paycloud.mapper.StoreOrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final StoreOrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final ProductMapper productMapper;
    private final ProductStoreMapper productStoreMapper;
    private final MemberMapper memberMapper;
    private final MemberLogMapper memberLogMapper;
    private final StoreMapper storeMapper;
    private final ShiftMapper shiftMapper;
    private final OrderAssembler assembler;
    private final AuditService auditService;
    private final PaymentMapper paymentMapper;
    private final AlipayGateway alipayGateway;
    private final AlipayProperties alipayProperties;
    private final TransactionTemplate txTemplate;
    private final ChannelRouteDecisionService routeDecisionService;
    private final ChannelMetricsService channelMetricsService;
    private final JdbcTemplate jdbcTemplate;
    private final ChannelLogMapper channelLogMapper;
    private final AdminAccountService accountService;
    private final ChannelMapper channelMapper;
    private final RefundMapper refundMapper;
    private final OrderEventMapper orderEventMapper;

    public OrderService(StoreOrderMapper orderMapper, OrderItemMapper orderItemMapper,
                        ProductMapper productMapper, ProductStoreMapper productStoreMapper, MemberMapper memberMapper,
                        MemberLogMapper memberLogMapper, StoreMapper storeMapper,
                        ShiftMapper shiftMapper, OrderAssembler assembler, AuditService auditService,
                        PaymentMapper paymentMapper, AlipayGateway alipayGateway, AlipayProperties alipayProperties,
                        TransactionTemplate txTemplate, ChannelRouteDecisionService routeDecisionService,
                        ChannelMetricsService channelMetricsService, JdbcTemplate jdbcTemplate,
                        ChannelLogMapper channelLogMapper, AdminAccountService accountService,
                        ChannelMapper channelMapper, RefundMapper refundMapper, OrderEventMapper orderEventMapper) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.productMapper = productMapper; this.productStoreMapper = productStoreMapper;
        this.memberMapper = memberMapper;
        this.memberLogMapper = memberLogMapper;
        this.storeMapper = storeMapper;
        this.shiftMapper = shiftMapper;
        this.assembler = assembler;
        this.auditService = auditService;
        this.paymentMapper = paymentMapper;
        this.alipayGateway = alipayGateway;
        this.alipayProperties = alipayProperties;
        this.txTemplate = txTemplate;
        this.routeDecisionService = routeDecisionService;
        this.channelMetricsService = channelMetricsService;
        this.jdbcTemplate = jdbcTemplate;
        this.channelLogMapper = channelLogMapper;
        this.accountService = accountService;
        this.channelMapper = channelMapper;
        this.refundMapper = refundMapper;
        this.orderEventMapper = orderEventMapper;
    }

    /** 本店流水：仅店长可查看 */
    public List<OrderVo> listOrders() {
        StoreStaff staff = AuthContext.require();
        AuditService.requireManager(staff, "仅店长可查看本店流水");
        List<StoreOrder> orders = orderMapper.selectList(new LambdaQueryWrapper<StoreOrder>()
                .eq(StoreOrder::getStoreId, staff.getStoreId())
                .orderByDesc(StoreOrder::getCreatedAt)
                .orderByDesc(StoreOrder::getId));
        return assembler.toVos(orders);
    }

    /** 收银下单：必须当班收银员、已开班、未售罄、商品/金额全部由服务端计算 */
    @Transactional
    public OrderVo createOrder(CreateOrderReq req) {
        StoreStaff staff = AuthContext.require();
        OrderDraft d = buildDraft(req, staff);
        if ("alipay_qr".equals(d.method())) {
            throw new BizException(10001, "支付宝扫码请调用预下单接口");
        }
        if ("balance".equals(d.method()) && (d.member() == null || d.member().getBalance() < d.amount())) {
            throw new BizException(d.member() == null ? 30015 : 30016,
                    d.member() == null ? "会员储值支付需先识别会员" : "会员储值余额不足");
        }

        // 03 渠道中心记账式路由决策：命中已启用渠道时落 channel_id 与订单快照；
        // 无匹配渠道保持原有记账行为，不阻断收银台下单；所有决策仅对新订单生效。
        ChannelRouteDecisionService.RouteDecision decision = routeDecisionService.decideLedger(
                staff.getTenantId(), d.amount(), d.method(), "POS");
        String channelId = decision == null ? null : decision.primaryChannelId();
        StoreOrder order = newOrder(d, staff, "SUCCESS", channelId);
        orderMapper.insert(order);
        insertItems(d, staff, order.getId());
        insertPayment(d, staff, order.getId(), "SUCCESS", channelId);
        if (decision != null) {
            routeDecisionService.recordDecision(order.getId(), staff.getTenantId(), decision);
            channelMetricsService.record(staff.getTenantId(), channelId, true, 0, false);
        } else {
            // 明确离线/未归因口径：不伪造渠道，但必须留下路由事件，避免订单详情与渠道统计口径不清
            routeDecisionService.recordOffline(order.getId(), staff.getTenantId(), d.method());
        }

        if ("balance".equals(d.method()) && d.member() != null) {
            long balanceAfter = d.member().getBalance() - d.amount();
            d.member().setBalance(balanceAfter);
            memberMapper.updateById(d.member());
            MemberLog log = new MemberLog();
            log.setId(TimeUtil.newId("ml"));
            log.setStoreId(staff.getStoreId());
            log.setMemberId(d.member().getId());
            log.setType("CONSUME");
            log.setAmount(d.amount());
            log.setBalanceAfter(balanceAfter);
            log.setOrderId(order.getId());
            log.setNote("消费 · " + d.orderNo());
            log.setCreatedBy(staff.getId());
            log.setOperatorId(staff.getId());
            log.setIdempotencyKey(TimeUtil.newId("idem"));
            log.setCreatedAt(d.now());
            memberLogMapper.insert(log);
        }
        // 订单落库提交后统一触发 04 分账（与支付宝回调共用 execute 幂等入口）；
        // 分账失败不回滚已收款订单，后台 splitStatus 由 split_records 实际状态派生为待分账/失败。
        Runnable splitTask = () -> {
            try {
                accountService.execute(order.getId());
            } catch (Exception e) {
                log.warn("收款成功后触发分账失败 orderId={} traceId={} err={}",
                        order.getId(), TraceContext.current(), e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { splitTask.run(); }
            });
        } else {
            splitTask.run();
        }
        return assembler.toVo(order);
    }

    /** 支付宝当面付预下单：网关调用放在事务外，短事务落 PENDING 订单与流水，避免外部接口拉长事务导致死锁 */
    public AlipayQrVo createAlipayQrOrder(CreateOrderReq req) {
        StoreStaff staff = AuthContext.require();
        OrderDraft d = buildDraft(req, staff);
        if (!"alipay_qr".equals(d.method())) {
            throw new BizException(10001, "仅支付宝扫码支持预下单");
        }
        // 03 渠道中心真实决策：按已启用规则与通道顺序选择已接入真实网关的通道，并记录订单快照
        String channelId = alipayProperties.getChannelId();
        ChannelRouteDecisionService.RouteDecision decision =
                routeDecisionService.decideForLive(staff.getTenantId(), d.amount(), d.method(), "POS");
        if (!channelId.equals(decision.primaryChannelId())) {
            routeDecisionService.recordFailover(staff.getTenantId(), decision.primaryChannelId(),
                    "当前收银台仅接入支付宝当面付网关");
            throw new BizException(10001, "路由决策通道 " + decision.primaryChannelId()
                    + " 无对应真实支付网关，当前仅支持支付宝当面付");
        }
        String subject = "青禾支付云 · " + d.orderNo();
        long started = System.nanoTime();
        String qrCode;
        try {
            qrCode = alipayGateway.createQrCode(d.orderNo(), d.amount(), subject);
        } catch (BizException e) {
            String subCode = e instanceof AlipaySandboxGateway.AliBizException ali ? ali.subCode() : "";
            recordPreorderFail(staff.getTenantId(), subCode, e.getMessage(),
                    Math.max(0, (System.nanoTime() - started) / 1_000_000));
            throw e;
        }
        StoreOrder order = txTemplate.execute(status -> {
            StoreOrder created = newOrder(d, staff, "PENDING", channelId);
            orderMapper.insert(created);
            insertItems(d, staff, created.getId());
            insertPayment(d, staff, created.getId(), "PENDING", channelId);
            routeDecisionService.recordDecision(created.getId(), staff.getTenantId(), decision);
            return created;
        });
        return new AlipayQrVo(assembler.toVo(order), qrCode, alipayProperties.getQrExpireSeconds());
    }

    private StoreOrder newOrder(OrderDraft d, StoreStaff staff, String status, String channelId) {
        StoreOrder order = new StoreOrder();
        order.setId(TimeUtil.newId("o"));
        order.setTenantId(staff.getTenantId());
        order.setStoreId(staff.getStoreId());
        order.setOrderNo(d.orderNo());
        order.setChannelId(channelId);
        order.setShiftId(d.activeShift().getId());
        order.setMemberId(d.member() == null ? null : d.member().getId());
        order.setSubtotal(d.subtotal());
        order.setDiscount(d.discount());
        order.setReceivableAmount(d.subtotal() - d.discount());
        long feeRate = 0;
        if (channelId != null && !channelId.isBlank()) {
            Channel ch = channelMapper.selectById(channelId);
            if (ch != null && ch.getFeeRate() != null) feeRate = ch.getFeeRate();
        }
        order.setFeeAmount(Math.round(d.amount() * (double) feeRate / 10000.0));
        order.setAmount(d.amount());
        order.setPayMethod(d.dbMethod());
        order.setStatus(status);
        order.setCashierId(staff.getId());
        order.setCreatedAt(d.now());
        return order;
    }

    private void insertItems(OrderDraft d, StoreStaff staff, String orderId) {
        for (int i = 0; i < d.products().size(); i++) {
            Product p = d.products().get(i);
            int qty = d.qtys().get(i);
            OrderItem item = new OrderItem();
            item.setId(TimeUtil.newId("oi"));
            item.setOrderId(orderId);
            item.setProductId(p.getId());
            item.setProductName(p.getName());
            item.setPrice(p.getPrice());
            item.setQty(qty);
            item.setAmount(p.getPrice() * qty);
            if (item.getTenantId() == null) item.setTenantId(staff.getTenantId());
            orderItemMapper.insert(item);
        }
    }

    private void insertPayment(OrderDraft d, StoreStaff staff, String orderId, String status, String channelId) {
        Payment payment = new Payment();
        payment.setId(TimeUtil.newId("pay"));
        payment.setTenantId(staff.getTenantId());
        payment.setOrderId(orderId);
        payment.setPayMethod(d.dbMethod());
        payment.setAmount(d.amount());
        payment.setStatus(status);
        payment.setChannelId(channelId);
        payment.setIdempotencyKey("PAY_" + d.orderNo());
        payment.setPaidAt("SUCCESS".equals(status) ? d.now() : null);
        payment.setCreatedAt(d.now());
        paymentMapper.insert(payment);
    }

    /** 数据库行锁原子递增订单序号，彻底消除 selectCount+1 并发碰撞 out_trade_no 的风险 */
    private String nextOrderNo(String tenantId, LocalDateTime now) {
        String compactDate = TimeUtil.compactDate(now.toLocalDate());
        jdbcTemplate.update("INSERT INTO order_no_seq (tenant_id, stat_date, next_val) VALUES (?, ?, 1) "
                + "ON DUPLICATE KEY UPDATE next_val = next_val + 1", tenantId, compactDate);
        Long seq = jdbcTemplate.queryForObject(
                "SELECT next_val FROM order_no_seq WHERE tenant_id = ? AND stat_date = ?",
                Long.class, tenantId, compactDate);
        return "QH" + compactDate + String.format("%04d", seq == null ? 1L : seq);
    }

    /** 预下单失败结构化埋点：sub_code + 耗时 + traceId 写入 channel_logs，便于运维定位 */
    private void recordPreorderFail(String tenantId, String subCode, String message, long elapsedMs) {
        try {
            ChannelLog cl = new ChannelLog();
            cl.setId(TimeUtil.newId("cl"));
            cl.setTenantId(tenantId);
            cl.setChannelId(alipayProperties.getChannelId());
            cl.setLevel("WARN");
            cl.setEventType("CHANNEL_PREORDER_FAIL");
            cl.setResponseMs((int) Math.min(elapsedMs, Integer.MAX_VALUE));
            cl.setTraceId(TraceContext.current());
            String content = "sub_code=" + (subCode == null || subCode.isBlank() ? "-" : subCode)
                    + " traceId=" + TraceContext.current() + " msg=" + (message == null ? "" : message);
            cl.setContent(content.length() > 500 ? content.substring(0, 500) : content);
            cl.setCreatedAt(LocalDateTime.now());
            channelLogMapper.insert(cl);
        } catch (Exception e) {
            log.warn("渠道预下单失败日志写入异常 traceId={} err={}", TraceContext.current(), e.getMessage());
        }
    }

    /** 订单校验与服务端计价，被普通下单与支付宝预下单共用 */
    private OrderDraft buildDraft(CreateOrderReq req, StoreStaff staff) {
        if (req == null || req.items() == null || req.items().isEmpty()) {
            throw new BizException(10001, "请先选择商品");
        }
        String method = req.method() == null ? "" : req.method().trim();
        String dbMethod = switch (method) {
            case "scan" -> "SCAN"; case "card" -> "CARD";
            case "balance" -> "BALANCE"; case "alipay_qr" -> "ALIPAY_QR";
            default -> throw new BizException(10001, "支付方式不正确");
        };

        Shift activeShift = shiftMapper.selectOne(new LambdaQueryWrapper<Shift>()
                .eq(Shift::getStoreId, staff.getStoreId())
                .eq(Shift::getStatus, "OPEN")
                .orderByDesc(Shift::getStartedAt)
                .last("limit 1"));
        if (activeShift == null) {
            throw new BizException(30010, "当前未开班，请店长先指定当班收银员");
        }
        // 班次按自然日隔离：跨日未交班次必须禁止继续收款，避免当日订单混入历史班次汇总
        if (activeShift.getStartedAt() != null
                && activeShift.getStartedAt().toLocalDate().isBefore(LocalDate.now())) {
            throw new BizException(30040, "存在跨日未交班班次（" + TimeUtil.fmt(activeShift.getStartedAt())
                    + " 开班），请先由当班收银员确认交班，或由店长在「本店店员」重新指定当班收银员后再收款");
        }
        if (!activeShift.getCashierId().equals(staff.getId())) {
            throw new BizException(30011, "当前登录人不是当班收银员，暂不可开单");
        }

        Store store = storeMapper.selectById(staff.getStoreId());
        if (store != null && LocalDate.now().equals(store.getSoldOutDate())) {
            throw new BizException(30012, "本店今日已标记售罄，暂不可开单");
        }

        LocalDateTime now = LocalDateTime.now();
        String orderNo = nextOrderNo(staff.getTenantId(), now);

        long subtotal = 0;
        List<Product> products = new ArrayList<>();
        List<Integer> qtys = new ArrayList<>();
        for (OrderItemReq itemReq : req.items()) {
            if (itemReq == null || itemReq.productId() == null || itemReq.productId().isBlank()) {
                throw new BizException(10001, "商品信息不完整");
            }
            int qty = itemReq.qty() == null ? 0 : itemReq.qty();
            if (qty <= 0) {
                throw new BizException(10001, "商品数量必须大于 0");
            }
            Product product = productMapper.selectById(itemReq.productId());
            Long linked = productStoreMapper.selectCount(new LambdaQueryWrapper<ProductStore>()
                    .eq(ProductStore::getProductId, itemReq.productId())
                    .eq(ProductStore::getStoreId, staff.getStoreId()));
            if (product == null || linked == null || linked == 0
                    || !"ON".equals(product.getStatus())) {
                throw new BizException(30013, "商品不存在或已下架");
            }
            products.add(product);
            qtys.add(qty);
            subtotal += product.getPrice() * qty;
        }

        Member member = null;
        if (req.memberId() != null && !req.memberId().isBlank()) {
            member = memberMapper.selectById(req.memberId());
            if (member == null || !staff.getStoreId().equals(member.getStoreId())) {
                throw new BizException(30004, "会员不存在");
            }
        }
        long discount = member == null
                ? 0
                : Math.round(subtotal * (1 - MemberService.discountRate(member.getLevel())));
        long amount = subtotal - discount;
        return new OrderDraft(method, dbMethod, activeShift, orderNo, subtotal, discount, amount,
                member, products, qtys, now);
    }

    private record OrderDraft(String method, String dbMethod, Shift activeShift, String orderNo,
                              long subtotal, long discount, long amount, Member member,
                              List<Product> products, List<Integer> qtys, LocalDateTime now) {
    }

    /** 退款：仅店长；支付宝扫码原路退款，储值退回余额，并统一写退款单、事件与分账负向冲销 */
    @Transactional
    public OrderVo refund(String orderId, RefundReq req) {
        StoreStaff staff = AuthContext.require();
        AuditService.requireManager(staff, "仅店长可操作退款");
        StoreOrder order = orderMapper.selectById(orderId);
        if (order == null || !staff.getStoreId().equals(order.getStoreId())) {
            throw new BizException(30018, "订单不存在");
        }
        if (!"SUCCESS".equals(order.getStatus())) {
            throw new BizException(30017, "该订单已退款");
        }
        LocalDateTime now = LocalDateTime.now();
        String reason = req != null && req.reason() != null && !req.reason().isBlank() ? req.reason().trim() : "店长退款";
        long amount = order.getAmount() == null ? 0L : order.getAmount();
        // R7：单笔 >500 元退款须由具备 refund:approve 的财务人员在管理后台复核，门店端明确引导不保留死路
        if (amount > 50000L && !staff.hasPermission("refund:approve")) {
            throw new BizException(ErrorCode.FORBIDDEN,
                    "单笔退款超过 500 元需后台财务复核，请由财务总监/CFO 在管理后台交易中心发起退款（当前账号缺少 refund:approve 权限）");
        }
        // 支付宝扫码原路退款优先执行；out_request_no 由单号+金额构成，网关重复调用幂等
        String alipayRefundId = null;
        if ("ALIPAY_QR".equals(order.getPayMethod())) {
            alipayRefundId = alipayGateway.refund(order.getOrderNo(), order.getTradeNo(), amount, reason);
        }
        order.setStatus("REFUNDED");
        order.setRefundAt(now);
        order.setRefundBy(staff.getId());
        order.setRefundReason(reason);
        orderMapper.updateById(order);

        if ("BALANCE".equals(order.getPayMethod()) && order.getMemberId() != null) {
            Member member = memberMapper.selectById(order.getMemberId());
            if (member != null) {
                long balanceAfter = member.getBalance() + amount;
                member.setBalance(balanceAfter);
                memberMapper.updateById(member);
                MemberLog log = new MemberLog();
                log.setId(TimeUtil.newId("ml"));
                log.setStoreId(staff.getStoreId());
                log.setMemberId(member.getId());
                log.setType("REFUND_REVERSE");
                log.setAmount(amount);
                log.setBalanceAfter(balanceAfter);
                log.setOrderId(order.getId());
                log.setNote("退款 · " + order.getOrderNo());
                log.setCreatedBy(staff.getId());
                log.setOperatorId(staff.getId());
                log.setIdempotencyKey(TimeUtil.newId("idem"));
                log.setCreatedAt(now);
                memberLogMapper.insert(log);
            }
        }
        paymentMapper.selectList(new LambdaQueryWrapper<Payment>()
                        .eq(Payment::getOrderId, order.getId()))
                .forEach(p -> {
                    if ("SUCCESS".equals(p.getStatus())) {
                        p.setStatus("REFUNDED");
                        paymentMapper.updateById(p);
                    }
                });

        Refund refund = new Refund();
        refund.setId(TimeUtil.newId("RF"));
        refund.setTenantId(order.getTenantId());
        refund.setOrderId(order.getId());
        refund.setStoreId(order.getStoreId());
        refund.setAmount(amount);
        refund.setReason(alipayRefundId == null ? reason : reason + "（支付宝退款单 " + alipayRefundId + "）");
        refund.setStatus("SUCCESS");
        refund.setOperatorId(staff.getId());
        refund.setCreatedAt(now);
        refundMapper.insert(refund);

        OrderEvent event = new OrderEvent();
        event.setId(TimeUtil.newId("ev"));
        event.setTenantId(order.getTenantId());
        event.setOrderId(order.getId());
        event.setEventType("REFUND");
        event.setStatusCode("REFUNDED");
        event.setDescription("退款 " + amount + " 分，退款单 " + refund.getId() + "，操作人 " + staff.getId()
                + (alipayRefundId == null ? "" : "，支付宝退款单 " + alipayRefundId));
        event.setCreatedAt(now);
        orderEventMapper.insert(event);

        // 统一冲销分账记录与收益账户负向流水
        accountService.reverse(order.getId());
        auditService.record("REFUND", "order", order.getId(),
                Map.of("orderNo", order.getOrderNo(), "amount", amount, "refundId", refund.getId(),
                        "alipayRefundId", alipayRefundId == null ? "" : alipayRefundId));
        return assembler.toVo(order);
    }
}
