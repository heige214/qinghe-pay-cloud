package com.qinghe.paycloud.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 开票与税务设置：对应 company_invoice_settings（每租户一条）。tax_rate 为万分比整数（600=6%）。 */
@Data
@TableName("company_invoice_settings")
public class CompanyInvoiceSettings {
    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("tenant_id")
    private String tenantId;
    @TableField("invoice_title")
    private String invoiceTitle;
    @TableField("tax_no")
    private String taxNo;
    @TableField("bank_name")
    private String bankName;
    @TableField("bank_account")
    private String bankAccount;
    @TableField("bank_address")
    private String bankAddress;
    @TableField("tax_rate")
    private Integer taxRate;
    @TableField("invoice_flow")
    private String invoiceFlow;
    @TableField("updated_by")
    private String updatedBy;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
