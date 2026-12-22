package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.SysTenant;
import org.apache.ibatis.annotations.Mapper;

/** 系统级租户表 Mapper（不走租户隔离，定时任务按启用租户生成批次）。 */
@Mapper
public interface SysTenantMapper extends BaseMapper<SysTenant> {
}
