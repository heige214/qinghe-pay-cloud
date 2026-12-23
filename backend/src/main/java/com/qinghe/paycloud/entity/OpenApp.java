package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 开放平台应用：对应 open_apps。app_secret_hash 仅存 SHA-256 哈希，明文不落库。 */
@Data
@TableName("open_apps")
public class OpenApp {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String name;
    @TableField("app_key")
    private String appKey;
    @TableField("app_secret_hash")
    private String appSecretHash;
    private Integer status;
    @TableField("last_used_at")
    private LocalDateTime lastUsedAt;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
