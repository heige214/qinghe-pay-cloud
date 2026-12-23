package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 分账规则主表：对应 split_rules 表。status=DRAFT/ACTIVE/INACTIVE，effective_at 起对新订单生效。 */
@Data
@TableName("split_rules")
public class SplitRule {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    private String name;
    private String status;
    @TableField("effective_at")
    private LocalDateTime effectiveAt;
    @TableField("created_by")
    private String createdBy;
    @TableField("created_at")
    private LocalDateTime createdAt;
    /** 适用业务类型：ALL 或 orders.pay_method（F15） */
    @TableField("biz_type")
    private String bizType;
    /** 适用主体范围：ALL / TENANT:<tenantId> / STORE:<storeId>（F15） */
    @TableField("subject_scope")
    private String subjectScope;
}
