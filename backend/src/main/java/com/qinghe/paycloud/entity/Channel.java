package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 支付渠道（channels）：fee_rate 为万分比整数（38 = 0.38%）。 */
@Data
@TableName("channels")
public class Channel {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String code;
    private String name;
    @TableField("merchant_no")
    private String merchantNo;
    @TableField("fee_rate")
    private Integer feeRate;
    @TableField("supported_methods")
    private String supportedMethods;
    private String status;
    @TableField("is_default")
    private Integer isDefault;
    @TableField("created_at")
    private LocalDateTime createdAt;
    @TableField("secret_ref")
    private String secretRef;
    @TableField("key_expires_at")
    private LocalDateTime keyExpiresAt;
    @TableField("latency_threshold_ms")
    private Integer latencyThresholdMs;
    @TableField("alert_status")
    private String alertStatus;
    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
