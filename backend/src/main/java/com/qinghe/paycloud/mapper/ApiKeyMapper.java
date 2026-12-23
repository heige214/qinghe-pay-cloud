package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.ApiKey;
import org.apache.ibatis.annotations.Mapper;

/** API 密钥数据访问（11 开放平台模块新增）。 */
@Mapper
public interface ApiKeyMapper extends BaseMapper<ApiKey> {
}
