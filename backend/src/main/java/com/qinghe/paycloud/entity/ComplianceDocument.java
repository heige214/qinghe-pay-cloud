package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 合规资料：对应 compliance_documents（文件只存 URL，不做真实上传）。 */
@Data
@TableName("compliance_documents")
public class ComplianceDocument {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("doc_type")
    private String docType;
    @TableField("file_name")
    private String fileName;
    @TableField("file_url")
    private String fileUrl;
    @TableField("expire_date")
    private LocalDate expireDate;
    @TableField("uploaded_by")
    private String uploadedBy;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
