package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.StoreDtos.ConfirmShiftReq;
import com.qinghe.paycloud.dto.StoreDtos.CurrentShiftVo;
import com.qinghe.paycloud.dto.StoreDtos.DailyMethodVo;
import com.qinghe.paycloud.dto.StoreDtos.DailySummaryVo;
import com.qinghe.paycloud.dto.StoreDtos.OrderVo;
import com.qinghe.paycloud.dto.StoreDtos.ShiftInfoVo;
import com.qinghe.paycloud.dto.StoreDtos.ShiftRecordVo;
import com.qinghe.paycloud.dto.StoreDtos.ShiftSummaryVo;
import com.qinghe.paycloud.entity.Refund;
import com.qinghe.paycloud.entity.Shift;
import com.qinghe.paycloud.entity.StoreOrder;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.mapper.RefundMapper;
import com.qinghe.paycloud.mapper.ShiftMapper;
import com.qinghe.paycloud.mapper.StoreOrderMapper;
import com.qinghe.paycloud.mapper.StoreStaffMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Service
public class ShiftService {

    private final ShiftMapper shiftMapper;
    private final StoreOrderMapper orderMapper;
    private final StoreStaffMapper staffMapper;
    private final RefundMapper refundMapper;
    private final OrderAssembler assembler;
    private final AuditService auditService;

    public ShiftService(ShiftMapper shiftMapper, StoreOrderMapper orderMapper,
                        StoreStaffMapper staffMapper, RefundMapper refundMapper,
                        OrderAssembler assembler, AuditService auditService) {
        this.shiftMapper = shiftMapper;
        this.orderMapper = orderMapper;
        this.staffMapper = staffMapper;
        this.refundMapper = refundMapper;
        this.assembler = assembler;
        this.auditService = auditService;
    }

    /** 当前班次 + 当班实时汇总 + 当班订单明细 */
    public CurrentShiftVo current() {
        StoreStaff staff = AuthContext.require();
        boolean manager = isManager(staff);
        Shift active = findActiveShift(staff.getStoreId());
        if (active == null) {
            return new CurrentShiftVo(null, new ShiftSummaryVo(0, 0, 0), List.of());
        }
        StoreStaff cashier = staffMapper.selectById(active.getCashierId());
        String cashierName = cashier == null ? "未知" : cashier.getName();
        LambdaQueryWrapper<StoreOrder> oq = new LambdaQueryWrapper<StoreOrder>()
                .eq(StoreOrder::getShiftId, active.getId());
        applyBusinessDay(oq, active);
        if (!manager) oq.eq(StoreOrder::getCashierId, staff.getId()); // 店员只看自己收银的订单
        oq.orderByDesc(StoreOrder::getCreatedAt).orderByDesc(StoreOrder::getId);
        List<StoreOrder> orders = orderMapper.selectList(oq);
        ShiftStats stats = stats(orders);
        List<OrderVo> vos = assembler.toVos(orders);
        ShiftInfoVo info = new ShiftInfoVo(active.getId(), active.getCashierId(), cashierName,
                TimeUtil.fmt(active.getStartedAt()), orders.size());
        return new CurrentShiftVo(info, new ShiftSummaryVo(orders.size(), stats.received(), stats.refund()), vos);
    }

    /** 交班记录（历史已关闭班次，按发班快照展示） */
    public List<ShiftRecordVo> history() {
        StoreStaff staff = AuthContext.require();
        LambdaQueryWrapper<Shift> sq = new LambdaQueryWrapper<Shift>()
                .eq(Shift::getStoreId, staff.getStoreId())
                .eq(Shift::getStatus, "CLOSED");
        if (!isManager(staff)) sq.eq(Shift::getCashierId, staff.getId()); // 店员只看自己当班的交班记录
        sq.orderByDesc(Shift::getConfirmedAt).orderByDesc(Shift::getStartedAt);
        List<Shift> shifts = shiftMapper.selectList(sq);
        if (shifts.isEmpty()) {
            return List.of();
        }
        Map<String, String> names = new HashMap<>();
        for (StoreStaff s : staffMapper.selectList(new LambdaQueryWrapper<StoreStaff>()
                .eq(StoreStaff::getStoreId, staff.getStoreId()))) {
            names.put(s.getId(), s.getName());
        }
        List<ShiftRecordVo> result = new ArrayList<>();
        for (Shift sh : shifts) {
            result.add(new ShiftRecordVo(
                    sh.getId(),
                    sh.getStartedAt() == null ? "" : TimeUtil.fmtDate(sh.getStartedAt().toLocalDate()),
                    names.getOrDefault(sh.getCashierId(), "未知"),
                    sh.getOrderCount() == null ? 0 : sh.getOrderCount(),
                    sh.getReceivedAmount() == null ? 0 : sh.getReceivedAmount(),
                    sh.getRefundAmount() == null ? 0 : sh.getRefundAmount(),
                    sh.getCountedAmount() == null ? 0 : sh.getCountedAmount(),
                    sh.getDifferenceAmount() == null ? 0 : sh.getDifferenceAmount(),
                    names.getOrDefault(sh.getConfirmedBy(), sh.getConfirmedBy() == null ? "" : sh.getConfirmedBy()),
                    TimeUtil.fmt(sh.getConfirmedAt())
            ));
        }
        return result;
    }

    /** 日结明细：按天汇总各支付方式的已支付订单笔数/金额（退款单列） */
    public List<DailySummaryVo> dailySummary() {
        StoreStaff staff = AuthContext.require();
        LambdaQueryWrapper<StoreOrder> dq = new LambdaQueryWrapper<StoreOrder>()
                .eq(StoreOrder::getStoreId, staff.getStoreId());
        if (!isManager(staff)) dq.eq(StoreOrder::getCashierId, staff.getId()); // 店员日结只统计自己收银的订单
        dq.orderByDesc(StoreOrder::getCreatedAt);
        List<StoreOrder> orders = orderMapper.selectList(dq);
        Map<LocalDate, DayAcc> days = new TreeMap<>((a, b) -> b.compareTo(a));
        for (StoreOrder o : orders) {
            LocalDate date = o.getCreatedAt().toLocalDate();
            DayAcc acc = days.computeIfAbsent(date, k -> new DayAcc());
            if ("SUCCESS".equals(o.getStatus())) {
                acc.totalCount++;
                acc.totalAmount += o.getAmount();
                switch (o.getPayMethod()) {
                    case "SCAN" -> {
                        acc.scan.count++;
                        acc.scan.amount += o.getAmount();
                    }
                    case "CARD" -> {
                        acc.card.count++;
                        acc.card.amount += o.getAmount();
                    }
                    case "BALANCE" -> {
                        acc.balance.count++;
                        acc.balance.amount += o.getAmount();
                    }
                    case "ALIPAY_QR" -> {
                        acc.alipayQr.count++;
                        acc.alipayQr.amount += o.getAmount();
                    }
                    default -> {
                    }
                }
            } else if ("REFUNDED".equals(o.getStatus()) || "PARTIAL_REFUNDED".equals(o.getStatus())) {
                acc.refundCount++;
                acc.refundAmount += o.getAmount();
            }
        }
        List<DailySummaryVo> result = new ArrayList<>();
        for (Map.Entry<LocalDate, DayAcc> e : days.entrySet()) {
            DayAcc a = e.getValue();
            result.add(new DailySummaryVo(
                    TimeUtil.fmtDate(e.getKey()),
                    new DailyMethodVo(a.scan.count, a.scan.amount),
                    new DailyMethodVo(a.card.count, a.card.amount),
                    new DailyMethodVo(a.balance.count, a.balance.amount),
                    new DailyMethodVo(a.alipayQr.count, a.alipayQr.amount),
                    a.totalCount, a.totalAmount, a.refundCount, a.refundAmount
            ));
        }
        return result;
    }

    /** 确认交班：仅当班收银员本人；写快照、清空当班（不再自动开新班） */
    @Transactional
    public ShiftRecordVo confirm(String shiftId, ConfirmShiftReq req) {
        StoreStaff staff = AuthContext.require();
        Shift shift = shiftMapper.selectById(shiftId);
        if (shift == null || !staff.getStoreId().equals(shift.getStoreId())) {
            throw new BizException(30020, "当前没有进行中的班次");
        }
        if (!"OPEN".equals(shift.getStatus())) {
            throw new BizException(30020, "该班次已交班");
        }
        if (!staff.getId().equals(shift.getCashierId())) {
            throw new BizException(20003, "仅当班收银员本人可确认交班");
        }
        long counted = req.countedAmount();
        List<StoreOrder> orders = businessDayOrders(shift);
        ShiftStats stats = stats(orders);
        long received = stats.received();
        long refund = stats.refund();
        long net = received - refund;
        long difference = counted - net;
        LocalDateTime now = LocalDateTime.now();
        shift.setStatus("CLOSED");
        shift.setEndedAt(now);
        shift.setOrderCount(orders.size());
        shift.setReceivedAmount(received);
        shift.setRefundAmount(refund);
        shift.setCountedAmount(counted);
        shift.setDifferenceAmount(difference);
        shift.setConfirmedBy(staff.getId());
        shift.setConfirmedAt(now);
        shiftMapper.updateById(shift);
        auditService.record("SHIFT_CLOSE", "shift", shift.getId(),
                Map.of("counted", counted, "difference", difference, "orders", orders.size()));

        StoreStaff cashier = staffMapper.selectById(shift.getCashierId());
        return new ShiftRecordVo(
                shift.getId(),
                shift.getStartedAt() == null ? "" : TimeUtil.fmtDate(shift.getStartedAt().toLocalDate()),
                cashier == null ? "未知" : cashier.getName(),
                orders.size(), received, refund, counted, difference,
                staff.getName(), TimeUtil.fmt(now)
        );
    }

    /** 店长重新指定当班时，跨日未交班次按“原开班自然日”快照自动归档，不纳入后续跨日订单 */
    @Transactional
    public void closeStaleAsManager(Shift shift, String operatorId) {
        if (shift == null || !"OPEN".equals(shift.getStatus()) || shift.getStartedAt() == null
                || !shift.getStartedAt().toLocalDate().isBefore(LocalDate.now())) {
            return;
        }
        List<StoreOrder> orders = businessDayOrders(shift);
        ShiftStats stats = stats(orders);
        long net = stats.received() - stats.refund();
        LocalDateTime now = LocalDateTime.now();
        shift.setStatus("CLOSED");
        shift.setEndedAt(now);
        shift.setOrderCount(orders.size());
        shift.setReceivedAmount(stats.received());
        shift.setRefundAmount(stats.refund());
        shift.setCountedAmount(net);
        shift.setDifferenceAmount(0L);
        shift.setConfirmedBy(operatorId);
        shift.setConfirmedAt(now);
        shiftMapper.updateById(shift);
        auditService.record("SHIFT_FORCE_CLOSE_STALE", "shift", shift.getId(), Map.of(
                "cashierId", shift.getCashierId(),
                "businessDate", shift.getStartedAt().toLocalDate().toString(),
                "orders", orders.size(), "received", stats.received(), "refund", stats.refund(),
                "net", net, "operatorId", operatorId == null ? "" : operatorId,
                "note", "店长重新指定当班，跨日未交班次按原自然日归档"));
    }

    /** 班次按自然日隔离：仅统计开班自然日内的本班订单，历史跨日订单不混入。 */
    private List<StoreOrder> businessDayOrders(Shift shift) {
        LambdaQueryWrapper<StoreOrder> w = new LambdaQueryWrapper<StoreOrder>()
                .eq(StoreOrder::getShiftId, shift.getId());
        applyBusinessDay(w, shift);
        w.orderByAsc(StoreOrder::getCreatedAt).orderByAsc(StoreOrder::getId);
        return orderMapper.selectList(w);
    }

    private static void applyBusinessDay(LambdaQueryWrapper<StoreOrder> w, Shift shift) {
        if (shift.getStartedAt() == null) return;
        LocalDate day = shift.getStartedAt().toLocalDate();
        w.ge(StoreOrder::getCreatedAt, day.atStartOfDay())
                .lt(StoreOrder::getCreatedAt, day.plusDays(1).atStartOfDay());
    }

    /** 实收=本班成功/部分退款/已退款订单原实付合计；退款=对应退款单实际成功金额合计 */
    private ShiftStats stats(List<StoreOrder> orders) {
        if (orders.isEmpty()) return new ShiftStats(0L, 0L);
        List<String> ids = orders.stream().map(StoreOrder::getId).toList();
        Map<String, Long> refundByOrder = refundMapper.selectList(new LambdaQueryWrapper<Refund>()
                        .in(Refund::getOrderId, ids)
                        .in(Refund::getStatus, "DONE", "SUCCESS"))
                .stream().collect(Collectors.groupingBy(Refund::getOrderId,
                        Collectors.summingLong(r -> r.getAmount() == null ? 0L : r.getAmount())));
        long received = 0L, refund = 0L;
        for (StoreOrder o : orders) {
            String st = o.getStatus() == null ? "" : o.getStatus();
            if (!"SUCCESS".equals(st) && !"PARTIAL_REFUNDED".equals(st) && !"REFUNDED".equals(st)) continue;
            long amount = o.getAmount() == null ? 0L : o.getAmount();
            received += amount;
            long rf = refundByOrder.getOrDefault(o.getId(), 0L);
            if ("REFUNDED".equals(st) && rf < amount) rf = amount; // 历史数据兜底：状态已全额退款
            refund += Math.min(amount, Math.max(0L, rf));
        }
        return new ShiftStats(received, refund);
    }

    private record ShiftStats(long received, long refund) {
    }

    /** 店长判定（角色表真源，与 RBAC 一致） */
    private boolean isManager(StoreStaff staff) {
        return staff.getRoleCodes() != null && staff.getRoleCodes().contains("STORE_MANAGER");
    }

    public Shift findActiveShift(String storeId) {
        return shiftMapper.selectOne(new LambdaQueryWrapper<Shift>()
                .eq(Shift::getStoreId, storeId)
                .eq(Shift::getStatus, "OPEN")
                .orderByDesc(Shift::getStartedAt)
                .last("limit 1"));
    }

    private static final class Stat {
        int count;
        long amount;
    }

    private static final class DayAcc {
        final Stat scan = new Stat();
        final Stat card = new Stat();
        final Stat balance = new Stat();
        final Stat alipayQr = new Stat();
        int totalCount;
        long totalAmount;
        int refundCount;
        long refundAmount;
    }
}
