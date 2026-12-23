package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 权限点字典：对应 sys_permission（系统级表，TenantConfig.IGNORE）。 */
@Data
@TableName("sys_permission")
public class SysPermission {
    @TableId(type = IdType.INPUT)
    private String id;
    private String module;
    private String name;
    @TableField("is_fund")
    private Integer isFund;
    @TableField("is_sensitive")
    private Integer isSensitive;
    private String description;
}
