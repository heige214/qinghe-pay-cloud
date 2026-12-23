package com.qinghe.paycloud.entity;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName("orders")
public class StoreOrder {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("store_id")
    private String storeId;
    @TableField("order_no")
    private String orderNo;
    @TableField("trade_no")
    private String tradeNo;
    @TableField("channel_id")
    private String channelId;
    @TableField("shift_id")
    private String shiftId;
    @TableField("member_id")
    private String memberId;
    @TableField("original_amount")
    private Long subtotal;
    @TableField("discount_amount")
    private Long discount;
    @TableField("receivable_amount")
    private Long receivableAmount;
    @TableField("fee_amount")
    private Long feeAmount;
    @TableField("paid_amount")
    private Long amount;
    @TableField("pay_method")
    private String payMethod;
    private String status;
    @TableField(exist = false)
    private LocalDateTime refundAt;
    @TableField(exist = false)
    private String refundBy;
    @TableField(exist = false)
    private String refundReason;
    @TableField("created_at")
    private java.time.LocalDateTime createdAt;
    @TableField("cashier_id")
    private String cashierId;
}
