package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 账户档案：对应 accounts 表（树形，parent_id 构成层级）。balance 由 account_ledger 累加，禁止直接改。 */
@Data
@TableName("accounts")
public class Account {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String name;
    /** MAIN / PROFIT / PLATFORM_FEE / STORE_SUB / SUB_MERCHANT */
    private String type;
    @TableField("owner_id")
    private String ownerId;
    /** 余额，单位分，由 account_ledger 累加 */
    private Long balance;
    @TableField("parent_id")
    private String parentId;
    private String status;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
