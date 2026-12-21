package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 结算批次：对应 settlement_batches 表。status=PENDING/CONFIRMED/PAID；无 cycle/主体/笔数/到账时间列（派生）。 */
@Data
@TableName("settlement_batches")
public class SettlementBatch {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("batch_no")
    private String batchNo;
    @TableField("period_start")
    private LocalDate periodStart;
    @TableField("period_end")
    private LocalDate periodEnd;
    @TableField("total_amount")
    private Long totalAmount;
    @TableField("total_fee")
    private Long totalFee;
    private String status;
    @TableField("confirmed_by")
    private String confirmedBy;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
