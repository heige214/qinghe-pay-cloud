package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 风控黑白名单：对应 risk_lists 表。list_type ∈ BLACK/WHITE，object_type ∈ MEMBER/USER/PHONE/DEVICE。 */
@Data
@TableName("risk_lists")
public class RiskList {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("list_type")
    private String listType;
    @TableField("object_type")
    private String objectType;
    @TableField("object_value")
    private String objectValue;
    private String reason;
    @TableField("expire_at")
    private LocalDateTime expireAt;
    @TableField("created_by")
    private String createdBy;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
