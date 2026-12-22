package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 企业租户：系统级表，TenantConfig 已忽略，供定时任务遍历启用租户。 */
@Data
@TableName("sys_tenant")
public class SysTenant {
    @TableId(type = com.baomidou.mybatisplus.annotation.IdType.INPUT)
    private String id;
    private String name;
    private Integer status;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
