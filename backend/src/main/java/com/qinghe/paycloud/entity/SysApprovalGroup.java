package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 金额分级审批组（系统级表，TenantConfig.IGNORE，查询须手动带 tenant_id）。 */
@Data
@TableName("sys_approval_group")
public class SysApprovalGroup {
    @TableId(type = IdType.INPUT)
    private String id;
    private String tenantId;
    private Integer level;
    private String name;
    /** 触发该级的最小金额（分） */
    private Long amountMin;
}
