package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 分账规则明细：对应 split_rule_items 表。ratio 万分比整数（10000=100%），fixed_amount 本模块固定 0。 */
@Data
@TableName("split_rule_items")
public class SplitRuleItem {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("rule_id")
    private String ruleId;
    /** PLATFORM / HQ / STORE */
    @TableField("receiver_type")
    private String receiverType;
    /** 万分比整数，10000=100% */
    private Integer ratio;
    @TableField("fixed_amount")
    private Long fixedAmount;
    @TableField("account_id")
    private String accountId;
    private Integer priority;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
