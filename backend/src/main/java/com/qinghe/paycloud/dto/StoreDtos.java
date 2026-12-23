package com.qinghe.paycloud.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 门店终端所有接口的请求/响应 DTO（字段名与前端 types/store.ts 对齐，时间统一 yyyy-MM-dd HH:mm:ss）。
 */
public final class StoreDtos {

    private StoreDtos() {
    }

    // ---------------- 商品 ----------------
    public record ProductVo(String id, String name, long price, String color) {
    }

    public record ProductListVo(boolean soldOut, List<ProductVo> products) {
    }

    public record SoldOutVo(boolean soldOut) {
    }

    public record ProductCreateReq(
            @NotBlank(message = "请填写商品名称") @Size(max = 64, message = "商品名称不能超过 64 个字") String name,
            @NotNull(message = "请填写商品单价") @Min(value = 1, message = "单价必须大于 0") Long price,
            String color
    ) {
    }

    // ---------------- 订单 ----------------
    public record OrderItemVo(String name, long price, int qty) {
    }

    public record OrderVo(
            String id, String orderNo, List<OrderItemVo> items,
            long subtotal, long discount, long amount,
            String method, String memberId, String memberName,
            String status, String cashierId, String cashierName,
            String createdAt, String refundAt, String refundBy,
            String tradeNo, String channelId
    ) {
    }

    public record OrderItemReq(String productId, Integer qty) {
    }

    public record CreateOrderReq(List<OrderItemReq> items, String method, String memberId) {
    }

    /** 支付宝当面付预下单结果：订单为 PENDING，需扫码支付后由异步通知确认 */
    public record AlipayQrVo(OrderVo order, String qrCode, long expireSeconds) {
    }

    public record RefundReq(String reason) {
    }

    // ---------------- 会员 ----------------
    public record MemberVo(String id, String name, String phone, String level, long balance, String createdAt) {
    }

    public record MemberLogVo(String id, String memberId, String type, long amount, String note, String createdAt) {
    }

    public record MemberCreateReq(
            @NotBlank(message = "请填写姓名") @Size(max = 32, message = "姓名不能超过 32 个字") String name,
            @NotBlank(message = "请填写手机号") @Pattern(regexp = "^1[3-9]\\d{9}$", message = "请输入正确的 11 位手机号") String phone,
            String level
    ) {
    }

    public record RechargeReq(@NotNull(message = "请输入充值金额") @Min(value = 1, message = "充值金额需大于 0") Long amount) {
    }

    public record LevelReq(@NotBlank(message = "请选择会员等级") String level) {
    }

    // ---------------- 店员 ----------------
    public record StaffVo(
            String id, String name, String phone,
            String level, String status, boolean onDuty,
            String shift, String createdAt
    ) {
    }

    public record StaffStatusReq(Boolean active) {
    }

    // ---------------- 设备 ----------------
    public record DeviceVo(String id, String name, String type, String code, boolean online, String lastActive) {
    }

    public record DeviceCreateReq(
            @NotBlank(message = "请填写设备名称") @Size(max = 64, message = "设备名称不能超过 64 个字") String name,
            @NotBlank(message = "请选择设备类型") String type,
            @NotBlank(message = "请填写设备编号") @Size(max = 32, message = "设备编号不能超过 32 个字") String code
    ) {
    }

    // ---------------- 交接班 ----------------
    public record ShiftInfoVo(String id, String cashierId, String cashierName, String startedAt, int orderCount) {
    }

    public record ShiftSummaryVo(int orders, long received, long refund) {
    }

    public record CurrentShiftVo(ShiftInfoVo shift, ShiftSummaryVo summary, List<OrderVo> orders) {
    }

    public record ShiftRecordVo(
            String id, String date, String cashierName,
            int orders, long received, long refund,
            long counted, long difference,
            String confirmedBy, String confirmedAt
    ) {
    }

    public record ConfirmShiftReq(@NotNull(message = "请输入实点金额") @Min(value = 0, message = "实点金额不能为负数") Long countedAmount) {
    }

    public record DailyMethodVo(long count, long amount) {
    }

    public record DailySummaryVo(
            String date,
            DailyMethodVo scan, DailyMethodVo card, DailyMethodVo balance, DailyMethodVo alipayQr,
            int totalCount, long totalAmount,
            int refundCount, long refundAmount
    ) {
    }
}
