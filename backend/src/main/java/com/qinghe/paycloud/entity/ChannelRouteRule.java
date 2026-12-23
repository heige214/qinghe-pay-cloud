package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 渠道路由规则（channel_route_rules）：status 1 启用 / 0 停用。 */
@Data
@TableName("channel_route_rules")
public class ChannelRouteRule {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String name;
    @TableField("trigger_condition")
    private String triggerCondition;
    @TableField("channel_id")
    private String channelId;
    private Integer priority;
    private Integer status;
    private String conditions;
    @TableField("channel_sequence")
    private String channelSequence;
    @TableField("effective_from")
    private LocalDateTime effectiveFrom;
    private Integer version;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
