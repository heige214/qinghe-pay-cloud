package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.ExportTask;
import org.apache.ibatis.annotations.Mapper;

/** ExportTask 数据访问（06 转账导出落库）。 */
@Mapper
public interface ExportTaskMapper extends BaseMapper<ExportTask> {
}
