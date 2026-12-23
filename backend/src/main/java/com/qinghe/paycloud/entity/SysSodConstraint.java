package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 职责分离互斥约束：对应 sys_sod_constraint（全局配置表，支持 % 通配符）。 */
@Data
@TableName("sys_sod_constraint")
public class SysSodConstraint {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("permission_a")
    private String permissionA;
    @TableField("permission_b")
    private String permissionB;
    @TableField("scope_note")
    private String scopeNote;
}
