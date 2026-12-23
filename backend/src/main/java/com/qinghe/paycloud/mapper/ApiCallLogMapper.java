package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.ApiCallLog;
import org.apache.ibatis.annotations.Mapper;

/** 开放平台调用日志数据访问（11 开放平台模块新增）。 */
@Mapper
public interface ApiCallLogMapper extends BaseMapper<ApiCallLog> {
}
