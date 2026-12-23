package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 渠道分钟级真实指标（channel_metrics_minute）：跨实例持久化，唯一键 tenant+channel+minute。 */
@Data
@TableName("channel_metrics_minute")
public class ChannelMetricsMinute {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("channel_id")
    private String channelId;
    @TableField("minute_at")
    private LocalDateTime minuteAt;
    @TableField("req_count")
    private int reqCount;
    @TableField("success_count")
    private int successCount;
    @TableField("fail_count")
    private int failCount;
    @TableField("avg_response_ms")
    private int avgResponseMs;
    @TableField("failover_count")
    private int failoverCount;
}
