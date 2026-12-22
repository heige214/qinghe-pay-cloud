package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 审批链配置头：status=DRAFT/PUBLISHED。 */
@Data
@TableName("approval_flows")
public class ApprovalFlow {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String name;
    private String status;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
