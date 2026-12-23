package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.CompanyInvoiceSettings;
import org.apache.ibatis.annotations.Mapper;

/** 开票与税务设置数据访问（12 组织与系统模块新增）。 */
@Mapper
public interface CompanyInvoiceSettingsMapper extends BaseMapper<CompanyInvoiceSettings> {
}
