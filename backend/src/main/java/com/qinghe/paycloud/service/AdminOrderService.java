package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminOrderDtos.*;
import com.qinghe.paycloud.entity.*;
import com.qinghe.paycloud.gateway.AlipayGateway;
import com.qinghe.paycloud.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 交易中心（后台）业务：订单/退款/事件/分账的只读查询 + 退款发起。
 * 全部新增逻辑，只读复用现有 Mapper，不改门店端 OrderService/OrderAssembler。
 */
@Service
public class AdminOrderService {

    private final StoreOrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final MemberMapper memberMapper;
    private final StoreStaffMapper staffMapper;
    private final StoreMapper storeMapper;
    private final PaymentMapper paymentMapper;
    private final RefundMapper refundMapper;
    private final OrderEventMapper eventMapper;
    private final SplitRecordMapper splitMapper;
    private final MemberLogMapper memberLogMapper;
    private final AuditService auditService;
    private final AlipayGateway alipayGateway;
    private final AdminAccountService accountService;

    /** 单笔退款阈值：超过 500 元须走 refund:approve 复核（R7）。 */
    private static final long REFUND_APPROVE_THRESHOLD = 50000L;

    public AdminOrderService(StoreOrderMapper orderMapper, OrderItemMapper orderItemMapper,
                             MemberMapper memberMapper, StoreStaffMapper staffMapper, StoreMapper storeMapper,
                             PaymentMapper paymentMapper, RefundMapper refundMapper, OrderEventMapper eventMapper,
                             SplitRecordMapper splitMapper, MemberLogMapper memberLogMapper, AuditService auditService,
                             AlipayGateway alipayGateway, AdminAccountService accountService) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.memberMapper = memberMapper;
        this.staffMapper = staffMapper;
        this.storeMapper = storeMapper;
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
        this.eventMapper = eventMapper;
        this.splitMapper = splitMapper;
        this.memberLogMapper = memberLogMapper;
        this.auditService = auditService;
        this.alipayGateway = alipayGateway;
        this.accountService = accountService;
    }

    /** 订单列表（筛选 + 分页 + 概览统计）。租户由 TenantLineInnerInterceptor 强制注入。 */
    public OrderListVo listOrders(OrderQuery q) {
        StoreStaff current = AuthContext.require();
        OrderQuery query = q == null ? new OrderQuery(null, null, null, null, null, null, null, null, null, null, 1, 20) : q;

        LambdaQueryWrapper<StoreOrder> w = new LambdaQueryWrapper<>();
        String kw = blankToNull(query.keyword());
        if (kw != null) {
            w.and(x -> x.like(StoreOrder::getOrderNo, kw)
                    .or().like(StoreOrder::getId, kw));
        }
        if (notBlank(query.status())) {
            applyStatus(w, query.status());
        }
        if (notBlank(query.method())) {
            w.eq(StoreOrder::getPayMethod, query.method().toUpperCase());
        }
        if (notBlank(query.storeId())) {
            w.eq(StoreOrder::getStoreId, query.storeId());
        }
        LocalDateTime start = parseStart(query.startDate());
        LocalDateTime end = parseEnd(query.endDate());
        if (start != null) w.ge(StoreOrder::getCreatedAt, start);
        if (end != null) w.le(StoreOrder::getCreatedAt, end);
        if (query.minAmount() != null) w.ge(StoreOrder::getAmount, query.minAmount());
        if (query.maxAmount() != null) w.le(StoreOrder::getAmount, query.maxAmount());
        // 店长只能看本店（数据范围）
        if (isStoreManagerOnly(current)) {
            w.eq(StoreOrder::getStoreId, current.getStoreId());
        }
        w.orderByDesc(StoreOrder::getCreatedAt).orderByDesc(StoreOrder::getId);

        long page = query.page() == null || query.page() < 1 ? 1 : query.page();
        long size = query.pageSize() == null || query.pageSize() < 1 ? 20 : Math.min(query.pageSize(), 200);
        // 未注册 MyBatis-Plus 分页插件，这里用内存分页（不改公共 TenantConfig）
        List<StoreOrder> all = orderMapper.selectList(w);
        int from = (int) Math.min((page - 1) * size, all.size());
        int to = (int) Math.min(from + size, all.size());
        List<StoreOrder> rows = all.subList(from, to);
        Map<String, String> storeNames = mapNames(storeMapper, Store::getId, Store::getName,
                rows.stream().map(StoreOrder::getStoreId).filter(Objects::nonNull).collect(Collectors.toSet()));
        Set<String> memberIds = rows.stream().map(StoreOrder::getMemberId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, String> memberNames = mapNames(memberMapper, Member::getId, Member::getName, memberIds);
        Set<String> staffIds = rows.stream().map(StoreOrder::getCashierId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, String> staffNames = mapNames(staffMapper, StoreStaff::getId, StoreStaff::getName, staffIds);
        // 按订单汇总实际退款额：用于退款状态展示与概览金额（部分退款只算已退部分）
        Map<String, Long> refundByOrder = refundMapper.selectList(new LambdaQueryWrapper<Refund>())
                .stream().collect(Collectors.groupingBy(Refund::getOrderId,
                        Collectors.summingLong(r -> nvl(r.getAmount()))));
        Map<String, List<SplitRecord>> splitsByOrder = splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>())
                .stream().collect(Collectors.groupingBy(SplitRecord::getOrderId));

        List<OrderListItemVo> list = new ArrayList<>(rows.size());
        for (StoreOrder o : rows) {
            long refunded = refundByOrder.getOrDefault(o.getId(), 0L);
            list.add(new OrderListItemVo(
                    o.getId(), o.getOrderNo(), o.getTradeNo(),
                    storeNames.getOrDefault(o.getStoreId(), o.getStoreId()),
                    o.getChannelId(), payMethod(o.getPayMethod()),
                    nvl(o.getSubtotal()), nvl(o.getDiscount()), nvl(o.getAmount()), feeOf(o),
                    displayStatus(o.getStatus(), refunded, nvl(o.getAmount())),
                    splitStatus(o.getStatus(), refunded > 0, splitsByOrder.getOrDefault(o.getId(), List.of())),
                    o.getMemberId() == null ? null : memberNames.get(o.getMemberId()),
                    staffNames.getOrDefault(o.getCashierId(), null),
                    TimeUtil.fmt(o.getCreatedAt())
            ));
        }

        // 概览：对当前筛选条件下的全量做统计（不分页）；退款金额按 refunds 实际合计
        long totalCount = all.size();
        long totalAmount = all.stream().mapToLong(o -> nvl(o.getAmount())).sum();
        long refundCount = refundByOrder.keySet().stream().filter(all.stream()
                .map(StoreOrder::getId).collect(Collectors.toSet())::contains).count();
        long refundAmount = all.stream().mapToLong(o -> refundByOrder.getOrDefault(o.getId(), 0L)).sum();
        return new OrderListVo(list, totalCount, new OverviewVo(totalCount, totalAmount, refundCount, refundAmount));
    }

    /** 订单详情：基础信息 + 商品项 + 支付 + 分账 + 退款 + 事件。 */
    public OrderDetailVo detail(String id) {
        if (id == null || id.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "订单ID不能为空");
        StoreOrder o = orderMapper.selectById(id);
        if (o == null) throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        assertStoreScope(o.getStoreId());

        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getOrderId, id));
        List<AdminOrderItemVo> itemVos = items.stream()
                .map(i -> new AdminOrderItemVo(i.getProductName(), nvl(i.getPrice()), i.getQty() == null ? 0 : i.getQty(),
                        nvl(i.getAmount()))).toList();

        Payment payment = paymentMapper.selectOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getOrderId, id).last("limit 1"));
        PaymentVo paymentVo = payment == null ? null : new PaymentVo(
                payMethod(payment.getPayMethod()), nvl(payment.getAmount()), payment.getStatus(),
                payment.getChannelId(), TimeUtil.fmt(payment.getPaidAt()));

        List<SplitRecord> splits = splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                .eq(SplitRecord::getOrderId, id).orderByAsc(SplitRecord::getId));
        List<SplitVo> splitVos = splits.stream()
                .map(s -> new SplitVo(splitReceiver(s), s.getRatio(), nvl(s.getAmount()), s.getStatus())).toList();

        List<Refund> refunds = refundMapper.selectList(new LambdaQueryWrapper<Refund>()
                .eq(Refund::getOrderId, id).orderByDesc(Refund::getCreatedAt));
        Set<String> opIds = refunds.stream().map(Refund::getOperatorId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, String> opNames = mapNames(staffMapper, StoreStaff::getId, StoreStaff::getName, opIds);
        List<RefundVo> refundVos = refunds.stream()
                .map(r -> new RefundVo(r.getId(), nvl(r.getAmount()), r.getReason(), r.getStatus(),
                        opNames.get(r.getOperatorId()), TimeUtil.fmt(r.getCreatedAt()))).toList();

        String storeName = Optional.ofNullable(storeMapper.selectById(o.getStoreId()))
                .map(Store::getName).orElse(o.getStoreId());
        String memberName = o.getMemberId() == null ? null :
                Optional.ofNullable(memberMapper.selectById(o.getMemberId())).map(Member::getName).orElse(null);
        String cashierName = o.getCashierId() == null ? null :
                Optional.ofNullable(staffMapper.selectById(o.getCashierId())).map(StoreStaff::getName).orElse(null);

        long refundedAmount = refunds.stream().mapToLong(r -> nvl(r.getAmount())).sum();
        long refundableAmount = Math.max(0, nvl(o.getAmount()) - refundedAmount);
        return new OrderDetailVo(
                o.getId(), o.getOrderNo(), o.getTradeNo(), storeName, o.getChannelId(), payMethod(o.getPayMethod()),
                nvl(o.getSubtotal()), nvl(o.getDiscount()), receivable(o), feeOf(o), nvl(o.getAmount()),
                refundableAmount, refundedAmount,
                o.getStatus(), memberName, cashierName,
                TimeUtil.fmt(o.getCreatedAt()), TimeUtil.fmt(payment == null ? null : payment.getPaidAt()),
                itemVos, paymentVo, splitVos, refundVos, List.of()
        );
    }

    /** 订单事件/回调日志（单独接口，权限 order:event:view）。 */
    public List<EventVo> events(String id) {
        if (id == null || id.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "订单ID不能为空");
        StoreOrder o = orderMapper.selectById(id);
        if (o == null) throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        assertStoreScope(o.getStoreId());
        return eventMapper.selectList(new LambdaQueryWrapper<OrderEvent>()
                        .eq(OrderEvent::getOrderId, id).orderByAsc(OrderEvent::getCreatedAt))
                .stream().map(e -> new EventVo(e.getEventType(), e.getStatusCode(), e.getDescription(),
                        TimeUtil.fmt(e.getCreatedAt()))).toList();
    }

    /** 退款单分页列表。 */
    public RefundListVo listRefunds(RefundQuery q) {
        RefundQuery query = q == null ? new RefundQuery(1, 20, null, null) : q;
        LambdaQueryWrapper<Refund> w = new LambdaQueryWrapper<>();
        if (notBlank(query.status())) w.eq(Refund::getStatus, query.status());
        if (notBlank(query.keyword())) {
            w.and(x -> x.like(Refund::getId, query.keyword()).or().like(Refund::getOrderId, query.keyword()));
        }
        StoreStaff current = AuthContext.require();
        if (isStoreManagerOnly(current)) w.eq(Refund::getStoreId, current.getStoreId());
        w.orderByDesc(Refund::getCreatedAt);
        long page = query.page() == null || query.page() < 1 ? 1 : query.page();
        long size = query.pageSize() == null || query.pageSize() < 1 ? 20 : Math.min(query.pageSize(), 200);
        List<Refund> all = refundMapper.selectList(w);
        int from = (int) Math.min((page - 1) * size, all.size());
        int to = (int) Math.min(from + size, all.size());
        List<Refund> rows = all.subList(from, to);
        Set<String> opIds = rows.stream().map(Refund::getOperatorId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, String> opNames = mapNames(staffMapper, StoreStaff::getId, StoreStaff::getName, opIds);
        List<RefundVo> list = rows.stream()
                .map(r -> new RefundVo(r.getId(), nvl(r.getAmount()), r.getReason(), r.getStatus(),
                        opNames.get(r.getOperatorId()), TimeUtil.fmt(r.getCreatedAt()))).toList();
        return new RefundListVo(list, all.size());
    }

    /**
     * 发起退款（记账式）：在订单详情内触发。资金闭环与门店端一致。
     * 规则：仅 SUCCESS/PARTIAL_REFUNDED 可退；金额 ≤ 剩余可退余额；支持多次部分退款累计到全额；
     * R7：单笔 > 500 元须持 refund:approve 复核权限，否则拒绝；
     * 按原分账规则生成负向冲销记录；支付单置 REFUNDED；BALANCE 原路退回余额并写流水；
     * 写 REFUND 订单事件；退满置 REFUNDED、部分置 PARTIAL_REFUNDED；写审计 + 风控频次检查。
     * 并发：SELECT ... FOR UPDATE 锁订单行，避免并发请求同时通过余额校验造成超退。
     * 资金动作权限由 Controller @RequirePermission("refund:initiate") + 拦截器 portal 校验强制。
     */
    @Transactional
    public RefundResultVo refund(RefundReq req) {
        if (req == null || !notBlank(req.orderId())) throw new BizException(ErrorCode.BAD_REQUEST, "订单ID不能为空");
        StoreStaff current = AuthContext.require();

        // 行锁：锁住订单行后再算余额，避免并发超退（租户由拦截器注入）
        StoreOrder o = orderMapper.selectForUpdate(req.orderId());
        if (o == null) throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        assertStoreScope(o.getStoreId());
        String st = o.getStatus() == null ? "" : o.getStatus();
        if (!"SUCCESS".equals(st) && !"PARTIAL_REFUNDED".equals(st)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "仅支付成功或部分退款的订单可退款");
        }

        long paid = nvl(o.getAmount());
        long alreadyRefunded = refundMapper.selectList(new LambdaQueryWrapper<Refund>()
                        .eq(Refund::getOrderId, o.getId()))
                .stream().mapToLong(r -> nvl(r.getAmount())).sum();
        long remain = paid - alreadyRefunded;
        if (remain <= 0) throw new BizException(ErrorCode.BAD_REQUEST, "该订单已全额退款");
        long amount = req.amount() == null ? remain : req.amount();
        if (amount <= 0 || amount > remain) {
            throw new BizException(ErrorCode.BAD_REQUEST, "退款金额必须大于0且不超过剩余可退余额（" + remain + "分）");
        }
        // R7：单笔超过 500 元须复核权限（财务总监/CFO/超管持 refund:approve）
        if (amount > REFUND_APPROVE_THRESHOLD && !current.hasPermission("refund:approve")) {
            throw new BizException(ErrorCode.FORBIDDEN,
                    "单笔退款超过 500 元需由财务总监/CFO 复核操作（当前账号缺少 refund:approve 权限）");
        }

        LocalDateTime now = LocalDateTime.now();
        String reason = notBlank(req.reason()) ? req.reason().trim() : "后台发起退款";
        boolean full = alreadyRefunded + amount >= paid;
        String finalOrderStatus = full ? "REFUNDED" : "PARTIAL_REFUNDED";

        // 0. 支付宝扫码订单原路退款（out_request_no 幂等），失败则整体回滚，不留本地成功退款单
        String alipayRefundId = null;
        if ("ALIPAY_QR".equals(o.getPayMethod())) {
            alipayRefundId = alipayGateway.refund(o.getOrderNo(), o.getTradeNo(), amount, reason);
        }

        // 1. 退款单：状态统一 DONE（v1.3 schema 约定），记录复核人（超额退款由复核权限操作）
        Refund r = new Refund();
        r.setId(TimeUtil.newId("RF"));
        r.setTenantId(current.getTenantId());
        r.setOrderId(o.getId());
        r.setStoreId(o.getStoreId());
        r.setAmount(amount);
        r.setReason(reason);
        r.setStatus("DONE");
        r.setOperatorId(current.getId());
        if (amount > REFUND_APPROVE_THRESHOLD) r.setApproverId(current.getId());
        r.setCreatedAt(now);
        refundMapper.insert(r);

        // 2. 由 04 统一冲销：写负向 account_ledger 回冲账户余额 + 负向 REVERSED 分账记录（支持部分退款）
        accountService.reverse(o.getId(), amount, r.getId());

        // 3. 支付单置 REFUNDED（存在支付记录时）
        List<Payment> payments = paymentMapper.selectList(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getOrderId, o.getId()));
        for (Payment p : payments) {
            p.setStatus("REFUNDED");
            paymentMapper.updateById(p);
        }

        // 4. 储值支付原路退回余额 + 写 wallet 流水（与门店端 refund 一致）
        if ("BALANCE".equals(o.getPayMethod()) && o.getMemberId() != null) {
            Member member = memberMapper.selectById(o.getMemberId());
            if (member != null) {
                long balanceAfter = nvl(member.getBalance()) + amount;
                member.setBalance(balanceAfter);
                memberMapper.updateById(member);
                MemberLog log = new MemberLog();
                log.setId(TimeUtil.newId("ml"));
                log.setTenantId(current.getTenantId());
                log.setStoreId(o.getStoreId());
                log.setMemberId(member.getId());
                log.setType("REFUND_REVERSE");
                log.setAmount(amount);
                log.setBalanceAfter(balanceAfter);
                log.setOrderId(o.getId());
                log.setOperatorId(current.getId());
                log.setIdempotencyKey("REFUND:" + r.getId());
                log.setCreatedAt(now);
                memberLogMapper.insert(log);
            }
        }

        // 5. 订单状态：退满 REFUNDED，否则 PARTIAL_REFUNDED
        // 注：refund_at/refund_by/refund_reason 在 StoreOrder 为 exist=false（库表无这些列），
        // 退款操作人与时间改由 order_events 的 REFUND 事件承载，避免误导。
        StoreOrder upd = new StoreOrder();
        upd.setId(o.getId());
        upd.setStatus(finalOrderStatus);
        orderMapper.updateById(upd);

        // 6. 订单事件：REFUND 留痕（金额、退款单号、状态）
        OrderEvent ev = new OrderEvent();
        ev.setId(TimeUtil.newId("EV"));
        ev.setTenantId(current.getTenantId());
        ev.setOrderId(o.getId());
        ev.setEventType("REFUND");
        ev.setStatusCode(full ? "REFUNDED" : "PARTIAL_REFUNDED");
        ev.setDescription("退款 " + amount + " 分，退款单 " + r.getId() + "，操作人 " + current.getId()
                + (alipayRefundId == null ? "" : "，支付宝退款单 " + alipayRefundId));
        ev.setCreatedAt(now);
        eventMapper.insert(ev);

        // 7. 风控检查：近 1 小时该操作人退款次数 ≥5 视为频次异常，写事件留痕（只标记预警，不动资金）
        long recent = refundMapper.selectCount(new LambdaQueryWrapper<Refund>()
                .eq(Refund::getOperatorId, current.getId())
                .ge(Refund::getCreatedAt, now.minusHours(1)));
        if (recent >= 5) {
            OrderEvent alert = new OrderEvent();
            alert.setId(TimeUtil.newId("EV"));
            alert.setTenantId(current.getTenantId());
            alert.setOrderId(o.getId());
            alert.setEventType("REFUND_FREQUENCY_ALERT");
            alert.setStatusCode("WARN");
            alert.setDescription("操作人 " + current.getId() + " 近1小时退款 " + recent + " 笔，频次异常");
            alert.setCreatedAt(now);
            eventMapper.insert(alert);
        }

        auditService.record("refund:initiate", "order", o.getId(),
                Map.of("refundId", r.getId(), "amount", amount, "reason", reason == null ? "" : reason,
                        "operatorId", current.getId(), "afterStatus", finalOrderStatus));
        return new RefundResultVo(r.getId(), amount, r.getStatus(),
                full ? "全额退款成功" : "部分退款成功，剩余可退 " + (paid - alreadyRefunded - amount) + " 分");
    }

    /** 按筛选条件导出全量订单明细 CSV（不受分页限制），并写审计。权限由 Controller 复用 transaction:order:view 强制。 */
    public String exportOrdersCsv(OrderQuery q) {
        StoreStaff current = AuthContext.require();
        OrderQuery query = q == null ? new OrderQuery(null, null, null, null, null, null, null, null, null, null, 1, 20) : q;

        LambdaQueryWrapper<StoreOrder> w = new LambdaQueryWrapper<>();
        String kw = blankToNull(query.keyword());
        if (kw != null) w.and(x -> x.like(StoreOrder::getOrderNo, kw).or().like(StoreOrder::getId, kw));
        if (notBlank(query.status())) applyStatus(w, query.status());
        if (notBlank(query.method())) w.eq(StoreOrder::getPayMethod, query.method().toUpperCase());
        if (notBlank(query.storeId())) w.eq(StoreOrder::getStoreId, query.storeId());
        LocalDateTime start = parseStart(query.startDate());
        LocalDateTime end = parseEnd(query.endDate());
        if (start != null) w.ge(StoreOrder::getCreatedAt, start);
        if (end != null) w.le(StoreOrder::getCreatedAt, end);
        if (query.minAmount() != null) w.ge(StoreOrder::getAmount, query.minAmount());
        if (query.maxAmount() != null) w.le(StoreOrder::getAmount, query.maxAmount());
        if (isStoreManagerOnly(current)) w.eq(StoreOrder::getStoreId, current.getStoreId());
        w.orderByDesc(StoreOrder::getCreatedAt);

        List<StoreOrder> all = orderMapper.selectList(w);
        Map<String, Long> refundByOrder = refundMapper.selectList(new LambdaQueryWrapper<Refund>())
                .stream().collect(Collectors.groupingBy(Refund::getOrderId,
                        Collectors.summingLong(r -> nvl(r.getAmount()))));
        Map<String, List<SplitRecord>> splitsByOrder = splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>())
                .stream().collect(Collectors.groupingBy(SplitRecord::getOrderId));
        Map<String, String> storeNames = mapNames(storeMapper, Store::getId, Store::getName,
                all.stream().map(StoreOrder::getStoreId).filter(Objects::nonNull).collect(Collectors.toSet()));

        StringBuilder sb = new StringBuilder("\ufeff订单号,门店,支付方式,支付金额(分),手续费(分),状态,分账状态,创建时间\n");
        for (StoreOrder o : all) {
            long refunded = refundByOrder.getOrDefault(o.getId(), 0L);
            String[] cols = {
                    o.getOrderNo(), storeNames.getOrDefault(o.getStoreId(), o.getStoreId()),
                    payMethod(o.getPayMethod()), String.valueOf(nvl(o.getAmount())), String.valueOf(feeOf(o)),
                    displayStatus(o.getStatus(), refunded, nvl(o.getAmount())),
                    splitStatus(o.getStatus(), refunded > 0, splitsByOrder.getOrDefault(o.getId(), List.of())),
                    TimeUtil.fmt(o.getCreatedAt())
            };
            for (int i = 0; i < cols.length; i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(cols[i] == null ? "" : cols[i].replace("\"", "\"\"")).append('"');
            }
            sb.append('\n');
        }
        auditService.record("ORDER_EXPORT", "order", "list",
                Map.of("count", all.size(), "operatorId", current.getId()));
        return sb.toString();
    }

    // ---- 内部工具 ----

    private void applyStatus(LambdaQueryWrapper<StoreOrder> w, String status) {
        switch (status) {
            case "SUCCESS" -> w.eq(StoreOrder::getStatus, "SUCCESS");
            // 已退款页签涵盖全额与部分退款；历史数据订单状态可能仍为 SUCCESS 但有退款单，由 displayStatus 兜底展示
            case "REFUNDED" -> w.in(StoreOrder::getStatus, "REFUNDED", "PARTIAL_REFUNDED");
            case "PARTIAL_REFUNDED" -> w.eq(StoreOrder::getStatus, "PARTIAL_REFUNDED");
            case "FAILED", "ABNORMAL", "CLOSED", "PENDING" -> w.eq(StoreOrder::getStatus, status);
            case "PENDING_SPLIT" -> w.eq(StoreOrder::getStatus, "SUCCESS");
            default -> { }
        }
    }

    private void assertStoreScope(String storeId) {
        StoreStaff current = AuthContext.require();
        if (isStoreManagerOnly(current) && !Objects.equals(current.getStoreId(), storeId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权查看其他门店订单");
        }
    }

    /** 仅店长（STORE 端）限本店；后台角色看全租户。 */
    private boolean isStoreManagerOnly(StoreStaff current) {
        return current.getRoleCodes() != null && current.getRoleCodes().contains("STORE_MANAGER")
                && "STORE".equals(current.getPortal());
    }

    private String displayStatus(String status, long refunded, long paid) {
        if ("REFUNDED".equals(status) || "PARTIAL_REFUNDED".equals(status)) return status;
        // 历史数据：订单状态仍 SUCCESS 但有退款单时，按已退金额推导展示状态
        if (refunded > 0) return refunded >= paid ? "REFUNDED" : "PARTIAL_REFUNDED";
        return status == null ? "" : status;
    }

    /** 分账状态严格由 split_records 实际状态派生，禁止按是否退款伪造「已分账」；
     *  未支付关闭（CLOSED）/待支付（PENDING）订单不参与分账，无分账记录时返回 NOT_REQUIRED，不能显示待分账。 */
    private String splitStatus(String orderStatus, boolean refunded, List<SplitRecord> splits) {
        if (splits == null || splits.isEmpty()) {
            if ("CLOSED".equals(orderStatus) || "PENDING".equals(orderStatus)) return "NOT_REQUIRED";
            return refunded ? "REFUNDED" : "PENDING_SPLIT";
        }
        if (splits.stream().anyMatch(s -> "REVERSED".equals(s.getStatus()))) return "REVERSED";
        if (splits.stream().anyMatch(s -> "EXCEPTION_QUEUE".equals(s.getStatus()))) return "MANUAL_REVIEW";
        if (splits.stream().anyMatch(s -> "FAILED".equals(s.getStatus()))) return "SPLIT_FAILED";
        if (splits.stream().anyMatch(s -> "SUCCESS".equals(s.getStatus()))) return "SPLIT";
        return "PENDING_SPLIT";
    }

    private String payMethod(String m) {
        return switch (m == null ? "" : m) {
            case "SCAN" -> "scan"; case "CARD" -> "card"; case "BALANCE" -> "balance";
            case "ALIPAY_QR" -> "alipay_qr";
            default -> m;
        };
    }

    private long feeOf(StoreOrder o) {
        return nvl(o.getFeeAmount());
    }

    private long receivable(StoreOrder o) {
        return o.getReceivableAmount() == null
                ? nvl(o.getSubtotal()) - nvl(o.getDiscount()) : o.getReceivableAmount();
    }

    private String splitReceiver(SplitRecord s) {
        String snap = s.getRuleSnapshot();
        if (snap != null && !snap.isBlank()) return snap;
        return s.getReceiverAccountId() == null ? "收益方" : s.getReceiverAccountId();
    }

    private static long nvl(Long v) { return v == null ? 0L : v; }
    private static boolean notBlank(String s) { return s != null && !s.isBlank(); }
    private static String blankToNull(String s) { return notBlank(s) ? s : null; }

    private LocalDateTime parseStart(String s) {
        if (!notBlank(s)) return null;
        try { return LocalDateTime.parse(s.trim() + "T00:00:00"); }
        catch (Exception e) { throw new BizException(ErrorCode.BAD_REQUEST, "startDate 日期格式非法，应为 yyyy-MM-dd"); }
    }

    private LocalDateTime parseEnd(String s) {
        if (!notBlank(s)) return null;
        try { return LocalDateTime.parse(s.trim() + "T23:59:59"); }
        catch (Exception e) { throw new BizException(ErrorCode.BAD_REQUEST, "endDate 日期格式非法，应为 yyyy-MM-dd"); }
    }

    @SuppressWarnings("unchecked")
    private <T, K> Map<K, String> mapNames(com.baomidou.mybatisplus.core.mapper.BaseMapper<T> mapper,
                                            Function<T, K> keyFn, Function<T, String> nameFn, Set<K> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        Map<K, String> out = new HashMap<>();
        Collection<java.io.Serializable> serializableIds = (Collection<java.io.Serializable>) (Collection<?>) ids;
        for (T item : mapper.selectBatchIds(serializableIds)) {
            out.put(keyFn.apply(item), nameFn.apply(item));
        }
        return out;
    }
}
