package com.qinghe.paycloud.common;

import java.util.UUID;

/**
 * 请求级 traceId：由 AuthInterceptor 在入口设置、出口清理；
 * 统一响应信封、渠道日志与网关异常共用同一 ID，便于前后端定位。
 * 无 HTTP 上下文（异步通知、定时任务）时惰性生成短 ID。
 */
public final class TraceContext {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private TraceContext() {}

    public static void begin() {
        CURRENT.set(newId());
    }

    public static String current() {
        String id = CURRENT.get();
        if (id == null || id.isBlank()) {
            id = newId();
            CURRENT.set(id);
        }
        return id;
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static String newId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
