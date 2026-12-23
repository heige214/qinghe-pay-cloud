package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 开放平台 API 密钥：对应 api_keys。key_prefix 可识别前缀 + key_hash 哈希，明文只返回一次。 */
@Data
@TableName("api_keys")
public class ApiKey {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("app_id")
    private String appId;
    private String name;
    @TableField("key_prefix")
    private String keyPrefix;
    @TableField("key_hash")
    private String keyHash;
    private Integer status;
    @TableField("last_used_at")
    private LocalDateTime lastUsedAt;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
