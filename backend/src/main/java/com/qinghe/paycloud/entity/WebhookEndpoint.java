package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 开放平台 Webhook 端点：对应 webhook_endpoints（每应用最多一个；signing_secret 仅首次生成时返回一次）。 */
@Data
@TableName("webhook_endpoints")
public class WebhookEndpoint {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("app_id")
    private String appId;
    private String url;
    @TableField("signing_secret")
    private String signingSecret;
    @TableField("subscribed_events")
    private String subscribedEvents;
    private Integer status;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
