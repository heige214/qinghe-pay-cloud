package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 结算明细：对应 settlement_items 表。金额均分；无交易笔数列。 */
@Data
@TableName("settlement_items")
public class SettlementItem {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("batch_id")
    private String batchId;
    @TableField("account_id")
    private String accountId;
    @TableField("store_id")
    private String storeId;
    @TableField("due_amount")
    private Long dueAmount;
    @TableField("fee_amount")
    private Long feeAmount;
    @TableField("split_amount")
    private Long splitAmount;
    private String status;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
