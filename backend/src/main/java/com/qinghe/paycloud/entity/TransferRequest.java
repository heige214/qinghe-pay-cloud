package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 转账单主表：status=PENDING/APPROVED/REJECTED/PAID；金额单位分。 */
@Data
@TableName("transfer_requests")
public class TransferRequest {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("request_no")
    private String requestNo;
    @TableField("payee_name")
    private String payeeName;
    @TableField("payee_account")
    private String payeeAccount;
    @TableField("biz_type")
    private String bizType;
    private Long amount;
    private String purpose;
    @TableField("from_account_id")
    private String fromAccountId;
    @TableField("creator_id")
    private String creatorId;
    @TableField("current_level")
    private Integer currentLevel;
    @TableField("max_level")
    private Integer maxLevel;
    private String status;
    @TableField("receipt_no")
    private String receiptNo;
    /** 实际出账时间（PAID 时写入；历史空值按 createdAt 兼容展示） */
    @TableField("paid_at")
    private LocalDateTime paidAt;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
