package com.qinghe.paycloud.service;

import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.entity.Channel;
import com.qinghe.paycloud.entity.ChannelLog;
import com.qinghe.paycloud.entity.ChannelMetricsMinute;
import com.qinghe.paycloud.mapper.ChannelLogMapper;
import com.qinghe.paycloud.mapper.ChannelMetricsMinuteMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 渠道中心（03）真实监控埋点聚合。
 * 指标全部来自支付网关调用的真实耗时与结果；按分钟窗口持久化到 channel_metrics_minute，
 * 进程内桶仅作数据库不可用时的降级兜底，不使用任何样例数字。
 */
@Service
public class ChannelMetricsService {

    private static final Logger log = LoggerFactory.getLogger(ChannelMetricsService.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    /** 趋势窗口：近 60 分钟每分钟真实成功笔数，用于密集折线展示 */
    private static final int TREND_MINUTES = 60;

    /** 按分钟聚合桶：key = tenantId|channelId|yyyyMMddHHmm */
    private static final class MinuteBucket {
        int reqCount;
        int successCount;
        int failCount;
        long totalResponseMs;
        int maxResponseMs;
        int failoverCount;
        LocalDateTime minuteAt;
    }

    private final Map<String, MinuteBucket> buckets = new ConcurrentHashMap<>();
    /** 告警状态翻转标记，避免同一渠道连续超阈值刷屏写日志 */
    private final Map<String, AtomicBoolean> alertFlags = new ConcurrentHashMap<>();
    private final ChannelLogMapper logMapper;
    private final ChannelMetricsMinuteMapper metricMapper;
    private final long latencyThresholdMs;

    public ChannelMetricsService(ChannelLogMapper logMapper, ChannelMetricsMinuteMapper metricMapper,
                                 @Value("${channel.latency-threshold-ms:3000}") long latencyThresholdMs) {
        this.logMapper = logMapper;
        this.metricMapper = metricMapper;
        this.latencyThresholdMs = latencyThresholdMs;
    }

    /** 网关一次调用结束后记录真实结果；异常不得影响支付主流程。 */
    public void record(String tenantId, String channelId, boolean success, long responseMs, boolean failover) {
        if (channelId == null || channelId.isBlank()) return;
        String t = tenantId == null || tenantId.isBlank() ? "T001" : tenantId;
        LocalDateTime now = LocalDateTime.now(ZONE);
        LocalDateTime minute = now.withSecond(0).withNano(0);
        String key = t + "|" + channelId + "|" + minute.toString();
        MinuteBucket b = buckets.computeIfAbsent(key, k -> {
            MinuteBucket nb = new MinuteBucket();
            nb.minuteAt = minute;
            return nb;
        });
        synchronized (b) {
            b.reqCount++;
            if (success) b.successCount++; else b.failCount++;
            b.totalResponseMs += Math.max(0, responseMs);
            b.maxResponseMs = (int) Math.max(b.maxResponseMs, responseMs);
            if (failover) b.failoverCount++;
        }
        persist(t, channelId, minute, 1, success ? 1 : 0, success ? 0 : 1, responseMs, false);

        // 近 5 分钟平均响应超阈值 → 自动「延迟告警」并落一条 WARN 日志（仅状态翻转时写）
        Recent recent = recentOf(t, channelId, minute, 5);
        boolean alert = recent.timedReqCount > 0 && recent.avgResponseMs() > latencyThresholdMs;
        String alertKey = t + "|" + channelId;
        AtomicBoolean flag = alertFlags.computeIfAbsent(alertKey, k -> new AtomicBoolean(false));
        boolean wasAlert = flag.getAndSet(alert);
        if (alert && !wasAlert) {
            writeAlert(t, channelId, recent.avgResponseMs(), recent.failCount);
        }
        if (buckets.size() > 20000) evictOld(minute.minusDays(2));
    }

    /** 手动记录一次故障切换（路由决策层调用）：只计切换次数，不污染网关请求成功率与平均耗时。 */
    public void recordFailover(String tenantId, String channelId) {
        if (channelId == null || channelId.isBlank()) return;
        String t = tenantId == null || tenantId.isBlank() ? "T001" : tenantId;
        LocalDateTime minute = LocalDateTime.now(ZONE).withSecond(0).withNano(0);
        String key = t + "|" + channelId + "|" + minute.toString();
        MinuteBucket b = buckets.computeIfAbsent(key, k -> {
            MinuteBucket nb = new MinuteBucket();
            nb.minuteAt = minute;
            return nb;
        });
        synchronized (b) {
            b.failoverCount++;
        }
        persist(t, channelId, minute, 0, 0, 0, 0, true);
    }

    /** 四格指标 + 每渠道实时 TPS / 成功率 / 趋势 / 告警状态；优先读持久化表，异常时降级进程内桶。 */
    public OverviewVo overview(List<Channel> channels) {
        LocalDateTime now = LocalDateTime.now(ZONE);
        LocalDateTime minute = now.withSecond(0).withNano(0);
        LocalDate today = now.toLocalDate();
        String tenant = channels.isEmpty() ? null : channels.get(0).getTenantId();
        String t = tenant == null || tenant.isBlank() ? "T001" : tenant;

        LocalDateTime trendStart = minute.minusMinutes(TREND_MINUTES - 1L);
        Map<String, List<ChannelMetricsMinute>> dbRows;
        try {
            List<ChannelMetricsMinute> rows = metricMapper.selectSince(t, trendStart);
            dbRows = new HashMap<>();
            for (ChannelMetricsMinute r : rows) {
                dbRows.computeIfAbsent(r.getChannelId(), k -> new ArrayList<>()).add(r);
            }
        } catch (Exception e) {
            log.warn("渠道指标读取降级至进程内缓存 err={}", e.getMessage());
            dbRows = null;
        }

        long todayReq = 0, todayOk = 0, todayFailover = 0, todayResponseMs = 0, todayTimedReq = 0;
        List<MetricVo> metrics = new ArrayList<>();
        for (Channel c : channels) {
            String cid = c.getId();
            Recent oneMin, fiveMin;
            int[] trend = new int[TREND_MINUTES];
            if (dbRows != null) {
                List<ChannelMetricsMinute> rows = dbRows.getOrDefault(cid, List.of());
                oneMin = fromRows(rows, minute, 1);
                fiveMin = fromRows(rows, minute, 5);
                for (ChannelMetricsMinute r : rows) {
                    if (r.getMinuteAt() == null) continue;
                    if (!r.getMinuteAt().isBefore(trendStart) && !r.getMinuteAt().isAfter(minute)) {
                        int idx = (int) java.time.Duration.between(trendStart, r.getMinuteAt()).toMinutes();
                        if (idx >= 0 && idx < trend.length) trend[idx] += r.getSuccessCount();
                    }
                    if (!r.getMinuteAt().toLocalDate().equals(today)) continue;
                    todayReq += r.getReqCount();
                    todayOk += r.getSuccessCount();
                    todayFailover += r.getFailoverCount();
                    // 记账式收款无外部网关耗时（avg_response_ms=0），不参与响应时间均值，避免稀释真实网关指标
                    if (r.getAvgResponseMs() > 0) {
                        todayTimedReq += r.getReqCount();
                        todayResponseMs += (long) r.getAvgResponseMs() * r.getReqCount();
                    }
                }
            } else {
                oneMin = recentOf(t, cid, minute, 1);
                fiveMin = recentOf(t, cid, minute, 5);
                for (int i = 0; i < TREND_MINUTES; i++) {
                    MinuteBucket b = buckets.get(keyOf(t, cid, trendStart.plusMinutes(i)));
                    trend[i] = b == null ? 0 : b.successCount;
                }
                for (Map.Entry<String, MinuteBucket> e : buckets.entrySet()) {
                    if (!e.getKey().startsWith(t + "|" + cid + "|")) continue;
                    MinuteBucket b = e.getValue();
                    if (b.minuteAt == null || b.minuteAt.toLocalDate().equals(today)) {
                        todayReq += b.reqCount;
                        todayOk += b.successCount;
                        todayFailover += b.failoverCount;
                        if (b.totalResponseMs > 0) {
                            todayTimedReq += b.reqCount;
                            todayResponseMs += b.totalResponseMs;
                        }
                    }
                }
            }
            boolean alert = fiveMin.timedReqCount > 0 && fiveMin.avgResponseMs() > latencyThresholdMs;
            String status = "DISABLED".equals(c.getStatus()) ? "DISABLED" : (alert ? "ALERT" : "ONLINE");
            metrics.add(new MetricVo(cid, c.getName(), round2(oneMin.reqCount / 60.0),
                    rate(fiveMin.successCount, fiveMin.reqCount),
                    fiveMin.timedReqCount == 0 ? null : (int) fiveMin.avgResponseMs(),
                    trend, status, fiveMax(fiveMin)));
        }
        return new OverviewVo(rate(todayOk, todayReq),
                todayTimedReq == 0 ? null : (int) Math.round(todayResponseMs * 1.0 / todayTimedReq),
                todayFailover, metrics);
    }

    public long getLatencyThresholdMs() { return latencyThresholdMs; }

    /** 持久化按唯一键幂等累加；失败仅记日志，不影响支付链路与进程内指标。 */
    private void persist(String tenant, String channelId, LocalDateTime minute,
                         int reqCount, int successCount, int failCount, long responseMs, boolean failoverOnly) {
        try {
            ChannelMetricsMinute m = new ChannelMetricsMinute();
            m.setId(TimeUtil.newId("cm"));
            m.setTenantId(tenant);
            m.setChannelId(channelId);
            m.setMinuteAt(minute);
            m.setReqCount(reqCount);
            m.setSuccessCount(successCount);
            m.setFailCount(failCount);
            m.setAvgResponseMs(responseMs <= 0 ? 0 : (int) Math.round(responseMs));
            if (failoverOnly) metricMapper.addFailover(m);
            else metricMapper.upsertMetric(m);
        } catch (Exception e) {
            log.warn("渠道指标持久化失败 channel={} err={}", channelId, e.getMessage());
        }
    }

    private static Recent fromRows(List<ChannelMetricsMinute> rows, LocalDateTime minute, int minutes) {
        Recent r = new Recent();
        LocalDateTime from = minute.minusMinutes(minutes - 1L);
        for (ChannelMetricsMinute row : rows) {
            if (row.getMinuteAt() == null || row.getMinuteAt().isBefore(from) || row.getMinuteAt().isAfter(minute)) continue;
            r.reqCount += row.getReqCount();
            r.successCount += row.getSuccessCount();
            r.failCount += row.getFailCount();
            r.failoverCount += row.getFailoverCount();
            if (row.getAvgResponseMs() > 0) {
                r.timedReqCount += row.getReqCount();
                r.totalResponseMs += (long) row.getAvgResponseMs() * row.getReqCount();
                r.maxResponseMs = Math.max(r.maxResponseMs, row.getAvgResponseMs());
            }
        }
        return r;
    }

    private static int fiveMax(Recent r) {
        return r.timedReqCount == 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, r.totalResponseMs / r.timedReqCount);
    }

    private Recent recentOf(String tenant, String channelId, LocalDateTime minute, int minutes) {
        Recent r = new Recent();
        for (int i = 0; i < minutes; i++) {
            MinuteBucket b = buckets.get(keyOf(tenant, channelId, minute.minusMinutes(i)));
            if (b == null) continue;
            synchronized (b) {
                r.reqCount += b.reqCount;
                r.successCount += b.successCount;
                r.failCount += b.failCount;
                if (b.totalResponseMs > 0) {
                    r.timedReqCount += b.reqCount;
                    r.totalResponseMs += b.totalResponseMs;
                    r.maxResponseMs = Math.max(r.maxResponseMs, b.maxResponseMs);
                }
                r.failoverCount += b.failoverCount;
            }
        }
        return r;
    }

    private static String keyOf(String tenant, String channelId, LocalDateTime minute) {
        return tenant + "|" + channelId + "|" + minute.toString();
    }

    private void evictOld(LocalDateTime before) {
        buckets.keySet().removeIf(k -> {
            int idx = k.lastIndexOf('|');
            return idx > 0 && k.substring(idx + 1).compareTo(before.toString()) < 0;
        });
    }

    private void writeAlert(String tenant, String channelId, long avgMs, int failCount) {
        try {
            ChannelLog cl = new ChannelLog();
            cl.setId(TimeUtil.newId("cl"));
            cl.setTenantId(tenant);
            cl.setChannelId(channelId);
            cl.setLevel("WARN");
            cl.setEventType("LATENCY_ALERT");
            cl.setResponseMs(avgMs > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) avgMs);
            cl.setContent("LATENCY_ALERT channel=" + channelId + " avg_response_ms=" + avgMs
                    + " threshold_ms=" + latencyThresholdMs + " fail_count=" + failCount);
            cl.setCreatedAt(LocalDateTime.now(ZONE));
            logMapper.insert(cl);
        } catch (Exception ignored) {
            // 告警日志写入失败不得影响支付主链路
        }
    }

    private static Double rate(long ok, long total) {
        return total == 0 ? null : round2(ok * 100.0 / total);
    }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }

    private static final class Recent {
        int reqCount, successCount, failCount, maxResponseMs, failoverCount, timedReqCount;
        long totalResponseMs;
        long avgResponseMs() { return timedReqCount == 0 ? 0 : totalResponseMs / timedReqCount; }
    }

    public record MetricVo(
            String channelId, String channelName, double tps, Double successRate,
            Integer avgResponseMs, int[] trend, String status, int maxResponseMs
    ) {}

    public record OverviewVo(
            Double todaySuccessRate, Integer avgResponseMs, long failoverCount, List<MetricVo> channels
    ) {}
}
