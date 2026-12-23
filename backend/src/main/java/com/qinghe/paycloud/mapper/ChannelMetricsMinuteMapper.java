package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.ChannelMetricsMinute;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 渠道分钟指标持久化：按唯一键幂等累加，禁止覆盖既有统计。 */
@Mapper
public interface ChannelMetricsMinuteMapper extends BaseMapper<ChannelMetricsMinute> {

    @Insert("""
            INSERT INTO channel_metrics_minute
              (id, tenant_id, channel_id, minute_at, req_count, success_count, fail_count, avg_response_ms, failover_count)
            VALUES
              (#{id}, #{tenantId}, #{channelId}, #{minuteAt}, #{reqCount}, #{successCount}, #{failCount}, #{avgResponseMs}, #{failoverCount})
            ON DUPLICATE KEY UPDATE
              avg_response_ms = ROUND((avg_response_ms * (req_count - VALUES(req_count)) + VALUES(avg_response_ms) * VALUES(req_count))
                                      / GREATEST(req_count, 1)),
              req_count = req_count + VALUES(req_count),
              success_count = success_count + VALUES(success_count),
              fail_count = fail_count + VALUES(fail_count),
              failover_count = failover_count + VALUES(failover_count)
            """)
    int upsertMetric(ChannelMetricsMinute m);

    @Insert("""
            INSERT INTO channel_metrics_minute
              (id, tenant_id, channel_id, minute_at, req_count, success_count, fail_count, avg_response_ms, failover_count)
            VALUES
              (#{id}, #{tenantId}, #{channelId}, #{minuteAt}, 0, 0, 0, 0, 1)
            ON DUPLICATE KEY UPDATE
              failover_count = failover_count + 1
            """)
    int addFailover(ChannelMetricsMinute m);

    @Select("""
            SELECT id, tenant_id, channel_id, minute_at, req_count, success_count,
                   fail_count, avg_response_ms, failover_count
              FROM channel_metrics_minute
             WHERE tenant_id = #{tenantId} AND minute_at >= #{from}
             ORDER BY minute_at
            """)
    List<ChannelMetricsMinute> selectSince(@Param("tenantId") String tenantId, @Param("from") LocalDateTime from);
}
