package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.RiskRule;
import org.apache.ibatis.annotations.Mapper;

/** 风控规则数据访问（10 风控预警模块新增）。 */
@Mapper
public interface RiskRuleMapper extends BaseMapper<RiskRule> {
}
