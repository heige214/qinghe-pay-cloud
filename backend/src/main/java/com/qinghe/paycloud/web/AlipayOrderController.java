package com.qinghe.paycloud.web;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.service.AlipayPayService;
import com.qinghe.paycloud.dto.StoreDtos.AlipayQrVo;
import com.qinghe.paycloud.dto.StoreDtos.CreateOrderReq;
import com.qinghe.paycloud.dto.StoreDtos.OrderVo;
import com.qinghe.paycloud.entity.StoreOrder;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.mapper.StoreOrderMapper;
import com.qinghe.paycloud.service.OrderAssembler;
import com.qinghe.paycloud.service.OrderService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 支付宝当面付：预下单与订单状态轮询（门店端） */
@RestController
@RequestMapping("/api/v1/orders")
public class AlipayOrderController {

    private final OrderService orderService;
    private final StoreOrderMapper orderMapper;
    private final OrderAssembler assembler;
    private final AlipayPayService alipayPayService;

    public AlipayOrderController(OrderService orderService, StoreOrderMapper orderMapper,
                                 OrderAssembler assembler, AlipayPayService alipayPayService) {
        this.orderService = orderService;
        this.orderMapper = orderMapper;
        this.assembler = assembler;
        this.alipayPayService = alipayPayService;
    }

    @PostMapping("/alipay-qr")
    @RequirePermission("cashier:order:create")
    public Result<AlipayQrVo> createQr(@RequestBody CreateOrderReq req) {
        return Result.ok(orderService.createAlipayQrOrder(req));
    }

    @GetMapping("/{id}/status")
    @RequirePermission("cashier:order:create")
    public Result<OrderVo> status(@PathVariable String id) {
        StoreStaff staff = AuthContext.require();
        StoreOrder order = orderMapper.selectOne(new LambdaQueryWrapper<StoreOrder>()
                .eq(StoreOrder::getId, id)
                .eq(StoreOrder::getStoreId, staff.getStoreId())
                .last("limit 1"));
        if (order == null) throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        return Result.ok(assembler.toVo(order));
    }

    /** 取消支付宝扫码支付：关闭支付宝侧未支付交易并落本地 CLOSED */
    @PostMapping("/{id}/alipay-close")
    @RequirePermission("cashier:order:create")
    public Result<Boolean> closeQr(@PathVariable String id) {
        StoreStaff staff = AuthContext.require();
        StoreOrder order = orderMapper.selectOne(new LambdaQueryWrapper<StoreOrder>()
                .eq(StoreOrder::getId, id)
                .eq(StoreOrder::getStoreId, staff.getStoreId())
                .last("limit 1"));
        if (order == null) throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        if (!alipayPayService.closeOrder(id)) {
            return Result.error(ErrorCode.SERVER_ERROR, "支付宝关单失败，请稍后重试或等待自动关单");
        }
        return Result.ok(true);
    }

    /** F16：关单失败后核对支付宝真实状态，确认未支付才安全关闭本地单（已支付则入账） */
    @PostMapping("/{id}/alipay-close-reconcile")
    @RequirePermission("cashier:order:create")
    public Result<AlipayPayService.ReconcileResult> reconcileCloseQr(@PathVariable String id) {
        StoreStaff staff = AuthContext.require();
        StoreOrder order = orderMapper.selectOne(new LambdaQueryWrapper<StoreOrder>()
                .eq(StoreOrder::getId, id)
                .eq(StoreOrder::getStoreId, staff.getStoreId())
                .last("limit 1"));
        if (order == null) throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        return Result.ok(alipayPayService.reconcileAndClose(id));
    }
}
