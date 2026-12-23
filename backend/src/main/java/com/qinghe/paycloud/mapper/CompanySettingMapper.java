package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.CompanySetting;
import org.apache.ibatis.annotations.Mapper;

/** 企业系统设置数据访问（12 组织与系统模块新增）。 */
@Mapper
public interface CompanySettingMapper extends BaseMapper<CompanySetting> {
}
