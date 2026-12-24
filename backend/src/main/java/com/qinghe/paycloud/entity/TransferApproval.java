package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 转账审批记录：每级一条，唯一键 (tenant_id, request_id, level)。 */
@Data
@TableName("transfer_approvals")
public class TransferApproval {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("request_id")
    private String requestId;
    private Integer level;
    @TableField("approve_role")
    private String approveRole;
    @TableField("approver_id")
    private String approverId;
    private String result;
    private String opinion;
    /** 审批通过/驳回真实处理时间（历史空值按 createdAt 兼容展示） */
    @TableField("decided_at")
    private LocalDateTime decidedAt;
    @TableField("updated_at")
    private LocalDateTime updatedAt;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
