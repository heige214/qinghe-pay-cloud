package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.LocalTime;

/** 结算规则：对应 settlement_rules 表。唯一键 (tenant_id) → 单租户仅一条；cycle=T0/T1；status 为 TINYINT。 */
@Data
@TableName("settlement_rules")
public class SettlementRule {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String cycle;
    @TableField("cutoff_time")
    private LocalTime cutoffTime;
    @TableField("min_amount")
    private Long minAmount;
    /** TINYINT：1=启用 0=停用 */
    private Integer status;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
