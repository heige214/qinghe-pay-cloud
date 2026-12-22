package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 对账批次：对应 reconciliation_batches 表。stat_date=对账日；channel_id 关联 03 渠道中心。 */
@Data
@TableName("reconciliation_batches")
public class ReconciliationBatch {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("stat_date")
    private LocalDate statDate;
    @TableField("channel_id")
    private String channelId;
    @TableField("platform_amount")
    private Long platformAmount;
    @TableField("channel_amount")
    private Long channelAmount;
    @TableField("diff_count")
    private Integer diffCount;
    private String status;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
