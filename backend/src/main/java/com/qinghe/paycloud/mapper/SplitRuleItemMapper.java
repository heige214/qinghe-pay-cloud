package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.SplitRuleItem;
import org.apache.ibatis.annotations.Mapper;

/** 分账规则明细数据访问（04 账户与分账模块新增）。 */
@Mapper
public interface SplitRuleItemMapper extends BaseMapper<SplitRuleItem> {
}
