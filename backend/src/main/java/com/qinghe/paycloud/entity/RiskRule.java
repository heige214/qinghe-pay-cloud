package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 风控规则：对应 risk_rules 表。alert_level ∈ WARN/ERROR/CRITICAL，status 1 启用 / 0 停用。 */
@Data
@TableName("risk_rules")
public class RiskRule {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String name;
    private String scenario;
    @TableField("condition_threshold")
    private String conditionThreshold;
    @TableField("alert_level")
    private String alertLevel;
    private Integer status;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
