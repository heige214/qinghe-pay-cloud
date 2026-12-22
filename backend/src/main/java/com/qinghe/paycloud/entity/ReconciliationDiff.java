package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 对账差异：对应 reconciliation_diffs 表。diff_type=LONG/SHORT/FEE；order_no 为订单号（非 order_id）。 */
@Data
@TableName("reconciliation_diffs")
public class ReconciliationDiff {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("batch_id")
    private String batchId;
    @TableField("order_no")
    private String orderNo;
    @TableField("diff_type")
    private String diffType;
    @TableField("platform_amount")
    private Long platformAmount;
    @TableField("channel_amount")
    private Long channelAmount;
    @TableField("handle_status")
    private String handleStatus;
    @TableField("handled_by")
    private String handledBy;
    private String remark;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
