package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.SysSodConstraint;
import org.apache.ibatis.annotations.Mapper;

/** 职责分离互斥约束数据访问（12 组织与系统模块新增）。 */
@Mapper
public interface SysSodConstraintMapper extends BaseMapper<SysSodConstraint> {
}
