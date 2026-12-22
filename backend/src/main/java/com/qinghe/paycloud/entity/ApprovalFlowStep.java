package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 审批链步骤：唯一键 (tenant_id, flow_id, level)。 */
@Data
@TableName("approval_flow_steps")
public class ApprovalFlowStep {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("flow_id")
    private String flowId;
    private Integer level;
    @TableField("approver_role")
    private String approverRole;
    @TableField("approver_scope")
    private String approverScope;
}
