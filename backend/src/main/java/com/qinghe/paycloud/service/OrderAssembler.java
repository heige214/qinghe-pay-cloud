package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.StoreDtos.OrderItemVo;
import com.qinghe.paycloud.dto.StoreDtos.OrderVo;
import com.qinghe.paycloud.entity.Member;
import com.qinghe.paycloud.entity.OrderItem;
import com.qinghe.paycloud.entity.StoreOrder;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.mapper.MemberMapper;
import com.qinghe.paycloud.mapper.OrderItemMapper;
import com.qinghe.paycloud.mapper.StoreStaffMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 把 store_order + order_item + 会员名/收银员名 组装成前端使用的 OrderVo。
 */
@Component
public class OrderAssembler {

    private final OrderItemMapper orderItemMapper;
    private final MemberMapper memberMapper;
    private final StoreStaffMapper staffMapper;

    public OrderAssembler(OrderItemMapper orderItemMapper, MemberMapper memberMapper, StoreStaffMapper staffMapper) {
        this.orderItemMapper = orderItemMapper;
        this.memberMapper = memberMapper;
        this.staffMapper = staffMapper;
    }

    public List<OrderVo> toVos(List<StoreOrder> orders) {
        if (orders == null || orders.isEmpty()) {
            return List.of();
        }
        List<String> orderIds = orders.stream().map(StoreOrder::getId).toList();
        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .in(OrderItem::getOrderId, orderIds));
        Map<String, List<OrderItemVo>> itemMap = new HashMap<>();
        for (OrderItem item : items) {
            itemMap.computeIfAbsent(item.getOrderId(), k -> new ArrayList<>())
                    .add(new OrderItemVo(item.getProductName(), item.getPrice(), item.getQty()));
        }

        Set<String> memberIds = new HashSet<>();
        Set<String> staffIds = new HashSet<>();
        for (StoreOrder o : orders) {
            if (o.getMemberId() != null && !o.getMemberId().isBlank()) {
                memberIds.add(o.getMemberId());
            }
            if (o.getCashierId() != null) {
                staffIds.add(o.getCashierId());
            }
            if (o.getRefundBy() != null) {
                staffIds.add(o.getRefundBy());
            }
        }
        Map<String, String> memberNames = new HashMap<>();
        if (!memberIds.isEmpty()) {
            for (Member m : memberMapper.selectBatchIds(memberIds)) {
                memberNames.put(m.getId(), m.getName());
            }
        }
        Map<String, String> staffNames = new HashMap<>();
        if (!staffIds.isEmpty()) {
            for (StoreStaff s : staffMapper.selectBatchIds(staffIds)) {
                staffNames.put(s.getId(), s.getName());
            }
        }

        List<OrderVo> result = new ArrayList<>(orders.size());
        for (StoreOrder o : orders) {
            result.add(new OrderVo(
                    o.getId(), o.getOrderNo(),
                    itemMap.getOrDefault(o.getId(), List.of()),
                    o.getSubtotal(), o.getDiscount(), o.getAmount(),
                    switch (o.getPayMethod() == null ? "" : o.getPayMethod()) {
                        case "SCAN" -> "scan"; case "CARD" -> "card"; case "BALANCE" -> "balance";
                        case "ALIPAY_QR" -> "alipay_qr";
                        default -> o.getPayMethod();
                    },
                    o.getMemberId(),
                    o.getMemberId() == null ? null : memberNames.get(o.getMemberId()),
                    switch (o.getStatus() == null ? "" : o.getStatus()) {
                        case "SUCCESS" -> "paid"; case "REFUNDED" -> "refunded";
                        case "PENDING" -> "pending"; case "CLOSED" -> "closed";
                        default -> o.getStatus();
                    },
                    o.getCashierId(),
                    staffNames.getOrDefault(o.getCashierId(), "未知"),
                    TimeUtil.fmt(o.getCreatedAt()),
                    TimeUtil.fmt(o.getRefundAt()),
                    o.getRefundBy() == null ? null : staffNames.getOrDefault(o.getRefundBy(), o.getRefundBy()),
                    o.getTradeNo(), o.getChannelId()
            ));
        }
        return result;
    }

    public OrderVo toVo(StoreOrder order) {
        List<OrderVo> list = toVos(List.of(order));
        return list.isEmpty() ? null : list.get(0);
    }
}
