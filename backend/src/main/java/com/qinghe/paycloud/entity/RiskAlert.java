package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 风控预警：对应 risk_alerts 表。handle_status ∈ PENDING/HANDLED/IGNORED。 */
@Data
@TableName("risk_alerts")
public class RiskAlert {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("rule_id")
    private String ruleId;
    private String level;
    @TableField("target_type")
    private String targetType;
    @TableField("target_id")
    private String targetId;
    @TableField("order_id")
    private String orderId;
    @TableField("handle_status")
    private String handleStatus;
    @TableField("handled_by")
    private String handledBy;
    @TableField("handled_at")
    private LocalDateTime handledAt;
    private String detail;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
