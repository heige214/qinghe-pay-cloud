package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 导出任务（export_tasks 表，06 转账导出落库；租户自动注入）。 */
@Data
@TableName("export_tasks")
public class ExportTask {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("file_name")
    private String fileName;
    @TableField("file_url")
    private String fileUrl;
    @TableField("biz_type")
    private String bizType;
    private String status;
    @TableField("row_count")
    private Integer rowCount;
    @TableField("operator_id")
    private String operatorId;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
