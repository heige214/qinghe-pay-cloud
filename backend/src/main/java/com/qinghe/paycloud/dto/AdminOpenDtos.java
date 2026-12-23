package com.qinghe.paycloud.dto;

import java.util.List;

/**
 * 管理后台 · 11 开放平台 DTO（应用 / API 密钥 / Webhook / 调用日志）。
 * 时间字符串统一 yyyy-MM-dd HH:mm:ss；列表统一返回 {list,total,page,pageSize}。
 * 明文 appSecret / apiKey / signingSecret 仅在创建、轮换或首次保存时返回一次，列表与查询不返回。
 */
public final class AdminOpenDtos {

    private AdminOpenDtos() {
    }

    /** 通用分页返回 */
    public record PageVo<T>(List<T> list, long total, int page, int pageSize) {
    }

    // ---------------- 应用 ----------------

    /** 应用列表项（不含任何密钥/哈希） */
    public record OpenAppVo(
            String id,
            String name,
            String appKey,
            int status,
            String lastUsedAt,
            String createdAt
    ) {
    }

    /** 应用创建 / 轮换密钥响应：appSecret 明文仅本次返回 */
    public record OpenAppSecretVo(
            String id,
            String name,
            String appKey,
            String appSecret,
            int status,
            String createdAt
    ) {
    }

    public record OpenAppCreateReq(String name) {
    }

    public record OpenAppStatusReq(Integer status) {
    }

    // ---------------- API 密钥 ----------------

    /** 密钥列表项（只返回可展示字段，不含 hash / 明文） */
    public record ApiKeyVo(
            String id,
            String name,
            String keyPrefix,
            int status,
            String lastUsedAt,
            String createdAt
    ) {
    }

    /** 创建密钥响应：apiKey 明文仅本次返回 */
    public record ApiKeyCreatedVo(
            String id,
            String name,
            String keyPrefix,
            String apiKey,
            int status,
            String createdAt
    ) {
    }

    public record ApiKeyCreateReq(String name) {
    }

    // ---------------- Webhook ----------------

    /** Webhook 配置（signingSecret 仅首次保存返回，其余场景为空） */
    public record WebhookVo(
            String id,
            String url,
            List<String> subscribedEvents,
            int status,
            String createdAt,
            String signingSecret
    ) {
    }

    public record WebhookSaveReq(String url, List<String> subscribedEvents, Integer status) {
    }

    // ---------------- 调用日志 ----------------

    public record OpenCallLogVo(
            String id,
            String apiKeyId,
            String endpoint,
            int statusCode,
            int costMs,
            String createdAt
    ) {
    }
}
