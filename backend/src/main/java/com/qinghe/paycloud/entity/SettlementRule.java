package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 结算规则：对应 settlement_rules 表（可配置化，任务卡 §14）。
 * 唯一键 (tenant_id, subject_type, scope_key) → 每租户每主体每范围一条；
 * cycle=T0/T1/WEEKLY/MONTHLY；trigger_mode=AUTO/MANUAL；status 为 TINYINT。
 */
@Data
@TableName("settlement_rules")
public class SettlementRule {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String name;
    @TableField("subject_type")
    private String subjectType;
    @TableField("scope_type")
    private String scopeType;
    @TableField("scope_id")
    private String scopeId;
    private String cycle;
    @TableField("cutoff_time")
    private LocalTime cutoffTime;
    @TableField("trigger_mode")
    private String triggerMode;
    @TableField("trigger_expr")
    private String triggerExpr;
    @TableField("min_amount")
    private Long minAmount;
    /** TINYINT：1=启用 0=停用 */
    private Integer status;
    @TableField("created_at")
    private LocalDateTime createdAt;
    @TableField("updated_at")
    private LocalDateTime updatedAt;
    @TableField("updated_by")
    private String updatedBy;
}
