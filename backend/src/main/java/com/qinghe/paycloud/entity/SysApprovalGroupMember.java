package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 审批组成员：对应 sys_approval_group_member（系统级关联表，TenantConfig.IGNORE，按 group 归属校验租户）。 */
@Data
@TableName("sys_approval_group_member")
public class SysApprovalGroupMember {
    @TableId(type = IdType.INPUT)
    @TableField("group_id")
    private String groupId;
    @TableField("user_id")
    private String userId;
}
