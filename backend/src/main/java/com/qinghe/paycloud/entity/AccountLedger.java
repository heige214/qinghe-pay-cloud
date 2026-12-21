package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 账户流水：对应 account_ledger 表。余额变动必须写流水，balance_after 为逐笔快照。 */
@Data
@TableName("account_ledger")
public class AccountLedger {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("account_id")
    private String accountId;
    /** IN / OUT */
    private String direction;
    /** 单位分 */
    private Long amount;
    @TableField("balance_after")
    private Long balanceAfter;
    /** SPLIT / REFUND_REVERSE / SETTLEMENT / TRANSFER */
    @TableField("biz_type")
    private String bizType;
    @TableField("biz_no")
    private String bizNo;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
