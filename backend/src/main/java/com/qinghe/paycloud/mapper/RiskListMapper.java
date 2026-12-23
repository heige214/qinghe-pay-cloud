package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.RiskList;
import org.apache.ibatis.annotations.Mapper;

/** 风控黑白名单数据访问（10 风控预警模块新增）。 */
@Mapper
public interface RiskListMapper extends BaseMapper<RiskList> {
}
