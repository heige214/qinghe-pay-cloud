package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.WebhookEndpoint;
import org.apache.ibatis.annotations.Mapper;

/** Webhook 端点数据访问（11 开放平台模块新增）。 */
@Mapper
public interface WebhookEndpointMapper extends BaseMapper<WebhookEndpoint> {
}
