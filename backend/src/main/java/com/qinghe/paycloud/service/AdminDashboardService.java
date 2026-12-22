package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminDashboardDtos.AdminDashboardVo;
import com.qinghe.paycloud.dto.AdminDashboardDtos.KpiVo;
import com.qinghe.paycloud.dto.AdminDashboardDtos.TodoVo;
import com.qinghe.paycloud.dto.AdminDashboardDtos.UserVo;
import com.qinghe.paycloud.entity.Device;
import com.qinghe.paycloud.entity.Member;
import com.qinghe.paycloud.entity.Product;
import com.qinghe.paycloud.entity.Refund;
import com.qinghe.paycloud.entity.Store;
import com.qinghe.paycloud.entity.StoreOrder;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.entity.TransferRequest;
import com.qinghe.paycloud.mapper.DeviceMapper;
import com.qinghe.paycloud.mapper.MemberMapper;
import com.qinghe.paycloud.mapper.ProductMapper;
import com.qinghe.paycloud.mapper.RefundMapper;
import com.qinghe.paycloud.mapper.StoreMapper;
import com.qinghe.paycloud.mapper.StoreOrderMapper;
import com.qinghe.paycloud.mapper.TransferRequestMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理后台 · 01 工作台概览：只读聚合查询。
 * 租户隔离由 TenantConfig 在 SQL 层注入 tenant_id；管理员 storeId 可空，不按门店写死。
 */
@Service
public class AdminDashboardService {

    private final StoreOrderMapper orderMapper;
    private final RefundMapper refundMapper;
    private final StoreMapper storeMapper;
    private final ProductMapper productMapper;
    private final MemberMapper memberMapper;
    private final DeviceMapper deviceMapper;
    private final TransferRequestMapper transferRequestMapper;

    public AdminDashboardService(StoreOrderMapper orderMapper, RefundMapper refundMapper,
                                 StoreMapper storeMapper, ProductMapper productMapper,
                                 MemberMapper memberMapper, DeviceMapper deviceMapper,
                                 TransferRequestMapper transferRequestMapper) {
        this.orderMapper = orderMapper;
        this.refundMapper = refundMapper;
        this.storeMapper = storeMapper;
        this.productMapper = productMapper;
        this.memberMapper = memberMapper;
        this.deviceMapper = deviceMapper;
        this.transferRequestMapper = transferRequestMapper;
    }

    public AdminDashboardVo overview() {
        StoreStaff user = AuthContext.require();
        LocalDate today = LocalDate.now();
        LocalDateTime dayStart = today.atStartOfDay();
        LocalDateTime dayEnd = dayStart.plusDays(1);

        // 今日订单/实收：与门店端班次日结口径一致，只统计当日已支付成功（SUCCESS）订单
        List<StoreOrder> todayOrders = orderMapper.selectList(new LambdaQueryWrapper<StoreOrder>()
                .ge(StoreOrder::getCreatedAt, dayStart)
                .lt(StoreOrder::getCreatedAt, dayEnd));
        long todayOrderCount = 0;
        long todayPaidAmount = 0;
        for (StoreOrder order : todayOrders) {
            if ("SUCCESS".equals(order.getStatus())) {
                todayOrderCount++;
                todayPaidAmount += order.getAmount() == null ? 0 : order.getAmount();
            }
        }

        // 今日退款：当日 refunds 记录数及金额合计（单位分）
        List<Refund> todayRefunds = refundMapper.selectList(new LambdaQueryWrapper<Refund>()
                .ge(Refund::getCreatedAt, dayStart)
                .lt(Refund::getCreatedAt, dayEnd));
        long todayRefundCount = todayRefunds.size();
        long todayRefundAmount = todayRefunds.stream()
                .mapToLong(r -> r.getAmount() == null ? 0 : r.getAmount())
                .sum();

        long storeCount = count(storeMapper.selectCount(new LambdaQueryWrapper<Store>()));
        long productCount = count(productMapper.selectCount(new LambdaQueryWrapper<Product>()));
        // 会员数只统计有效会员（status=1），后续软注销的 status=0 不计入
        long memberCount = count(memberMapper.selectCount(new LambdaQueryWrapper<Member>()
                .eq(Member::getStatus, 1)));
        long terminalCount = count(deviceMapper.selectCount(new LambdaQueryWrapper<Device>()));

        KpiVo kpi = new KpiVo(todayOrderCount, todayPaidAmount, todayRefundCount, todayRefundAmount,
                storeCount, productCount, memberCount, terminalCount);

        // 待办：转账审批接入 06 真实 PENDING 计数（租户由拦截器注入）；退款复核/风险预警仍占位
        long pendingTransfer = count(transferRequestMapper.selectCount(new LambdaQueryWrapper<TransferRequest>()
                .eq(TransferRequest::getStatus, "PENDING")));
        TodoVo todo = new TodoVo(pendingTransfer, 0, 0);

        Store store = user.getStoreId() == null || user.getStoreId().isBlank()
                ? null
                : storeMapper.selectById(user.getStoreId());
        List<String> roles = user.getRoleCodes() == null ? List.of() : user.getRoleCodes();
        UserVo userVo = new UserVo(
                user.getId(), user.getUsername(), user.getName(), user.getPhone(),
                user.getPortal(), roles, user.getTenantId(), user.getStoreId(),
                store == null ? null : store.getName(),
                TimeUtil.fmt(user.getLastLoginAt())
        );

        LocalDateTime now = LocalDateTime.now();
        return new AdminDashboardVo(TimeUtil.fmtDate(today), TimeUtil.fmt(now), userVo, kpi, todo);
    }

    private static long count(Long value) {
        return value == null ? 0 : value;
    }
}
