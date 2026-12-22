package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.ChannelLog;
import org.apache.ibatis.annotations.Mapper;

/** ChannelLog 数据访问（渠道中心模块新增，只读）。 */
@Mapper
public interface ChannelLogMapper extends BaseMapper<ChannelLog> {
}
