package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 通知模板：对应 notification_templates。channel ∈ SMS/EMAIL/WECOM，status 1 启用 / 0 停用。 */
@Data
@TableName("notification_templates")
public class NotificationTemplate {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String channel;
    @TableField("trigger_event")
    private String triggerEvent;
    private String content;
    private Integer status;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
