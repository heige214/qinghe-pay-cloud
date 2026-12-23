package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 渠道事件日志（channel_logs）。 */
@Data
@TableName("channel_logs")
public class ChannelLog {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("channel_id")
    private String channelId;
    private String level;
    private String content;
    @TableField("event_type")
    private String eventType;
    @TableField("response_ms")
    private Integer responseMs;
    @TableField("trace_id")
    private String traceId;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
