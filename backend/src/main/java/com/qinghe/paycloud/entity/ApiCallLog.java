package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 开放平台调用日志：对应 api_call_logs（只读查询）。 */
@Data
@TableName("api_call_logs")
public class ApiCallLog {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("api_key_id")
    private String apiKeyId;
    private String endpoint;
    @TableField("status_code")
    private Integer statusCode;
    @TableField("cost_ms")
    private Integer costMs;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
