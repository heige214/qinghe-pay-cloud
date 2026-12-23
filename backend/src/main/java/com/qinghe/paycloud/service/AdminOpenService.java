package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminOpenDtos.ApiKeyCreateReq;
import com.qinghe.paycloud.dto.AdminOpenDtos.ApiKeyCreatedVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.ApiKeyVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenAppCreateReq;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenAppSecretVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenAppStatusReq;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenAppVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.OpenCallLogVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.PageVo;
import com.qinghe.paycloud.dto.AdminOpenDtos.WebhookSaveReq;
import com.qinghe.paycloud.dto.AdminOpenDtos.WebhookVo;
import com.qinghe.paycloud.entity.ApiCallLog;
import com.qinghe.paycloud.entity.ApiKey;
import com.qinghe.paycloud.entity.OpenApp;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.entity.WebhookEndpoint;
import com.qinghe.paycloud.mapper.ApiCallLogMapper;
import com.qinghe.paycloud.mapper.ApiKeyMapper;
import com.qinghe.paycloud.mapper.OpenAppMapper;
import com.qinghe.paycloud.mapper.WebhookEndpointMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 管理后台 · 11 开放平台业务：应用 / API 密钥 / Webhook / 调用日志。
 * 租户隔离由 TenantLineInnerInterceptor 注入；写操作 @Transactional + audit_log。
 * 安全：appSecret / apiKey 只存 SHA-256 哈希，明文仅在创建/轮换时返回一次；
 * 列表与查询不返回任何哈希或 secret；Webhook signingSecret 仅首次保存返回一次。
 */
@Service
public class AdminOpenService {

    private static final String ALPHANUM = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final OpenAppMapper openAppMapper;
    private final ApiKeyMapper apiKeyMapper;
    private final WebhookEndpointMapper webhookEndpointMapper;
    private final ApiCallLogMapper apiCallLogMapper;
    private final AuditService auditService;

    public AdminOpenService(OpenAppMapper openAppMapper, ApiKeyMapper apiKeyMapper,
                            WebhookEndpointMapper webhookEndpointMapper, ApiCallLogMapper apiCallLogMapper,
                            AuditService auditService) {
        this.openAppMapper = openAppMapper;
        this.apiKeyMapper = apiKeyMapper;
        this.webhookEndpointMapper = webhookEndpointMapper;
        this.apiCallLogMapper = apiCallLogMapper;
        this.auditService = auditService;
    }

    // ==================== 应用 ====================

    public PageVo<OpenAppVo> listApps(String keyword, Integer status, Integer page, Integer pageSize) {
        LambdaQueryWrapper<OpenApp> w = new LambdaQueryWrapper<>();
        String kw = emptyToNull(keyword);
        if (kw != null) {
            w.and(x -> x.like(OpenApp::getName, kw).or().like(OpenApp::getAppKey, kw));
        }
        if (status != null) {
            if (status != 0 && status != 1) {
                throw new BizException(ErrorCode.BAD_REQUEST, "状态仅支持 0（停用）或 1（启用）");
            }
            w.eq(OpenApp::getStatus, status);
        }
        w.orderByDesc(OpenApp::getCreatedAt).orderByDesc(OpenApp::getId);
        List<OpenAppVo> all = openAppMapper.selectList(w).stream().map(this::appVo).toList();
        return page(all, page, pageSize);
    }

    @Transactional
    public OpenAppSecretVo createApp(OpenAppCreateReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String name = required(req.name(), "应用名称不能为空", 64, "应用名称");
        String appKey = generateAppKey();
        String appSecret = randomChars(40);
        OpenApp app = new OpenApp();
        app.setId(TimeUtil.newId("app"));
        app.setTenantId(current.getTenantId());
        app.setName(name);
        app.setAppKey(appKey);
        app.setAppSecretHash(sha256Hex(appSecret));
        app.setStatus(1);
        app.setLastUsedAt(null);
        app.setCreatedAt(LocalDateTime.now());
        openAppMapper.insert(app);
        audit("OPEN_APP_CREATE", "open_app", app.getId(), detail(
                "name", name, "appKey", appKey));
        return new OpenAppSecretVo(app.getId(), app.getName(), app.getAppKey(), appSecret,
                app.getStatus() == null ? 1 : app.getStatus(), TimeUtil.fmt(app.getCreatedAt()));
    }

    @Transactional
    public OpenAppVo updateAppStatus(String id, OpenAppStatusReq req) {
        Integer status = req == null ? null : req.status();
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "状态仅支持 0（停用）或 1（启用）");
        }
        OpenApp app = requireApp(id);
        openAppMapper.update(null, new UpdateWrapper<OpenApp>().eq("id", id).set("status", status));
        audit("OPEN_APP_STATUS", "open_app", id, detail(
                "name", app.getName(), "appKey", app.getAppKey(), "status", status));
        app.setStatus(status);
        return appVo(app);
    }

    @Transactional
    public OpenAppSecretVo rotateAppSecret(String id) {
        OpenApp app = requireApp(id);
        String newSecret = randomChars(40);
        openAppMapper.update(null, new UpdateWrapper<OpenApp>()
                .eq("id", id)
                .set("app_secret_hash", sha256Hex(newSecret)));
        audit("OPEN_KEY_ROTATE", "open_app", id, detail(
                "name", app.getName(), "appKey", app.getAppKey()));
        return new OpenAppSecretVo(app.getId(), app.getName(), app.getAppKey(), newSecret,
                app.getStatus() == null ? 1 : app.getStatus(), TimeUtil.fmt(app.getCreatedAt()));
    }

    // ==================== API 密钥 ====================

    public List<ApiKeyVo> listKeys(String appId) {
        requireApp(appId);
        return apiKeyMapper.selectList(new LambdaQueryWrapper<ApiKey>()
                        .eq(ApiKey::getAppId, appId)
                        .orderByDesc(ApiKey::getCreatedAt)
                        .orderByAsc(ApiKey::getId))
                .stream().map(this::apiKeyVo).toList();
    }

    @Transactional
    public ApiKeyCreatedVo createKey(String appId, ApiKeyCreateReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        requireApp(appId);
        String name = required(req.name(), "密钥名称不能为空", 64, "密钥名称");
        String prefix = "sk_" + randomChars(8);
        String plainKey = prefix + randomChars(32);
        ApiKey key = new ApiKey();
        key.setId(TimeUtil.newId("key"));
        key.setTenantId(current.getTenantId());
        key.setAppId(appId);
        key.setName(name);
        key.setKeyPrefix(prefix);
        key.setKeyHash(sha256Hex(plainKey));
        key.setStatus(1);
        key.setLastUsedAt(null);
        key.setCreatedAt(LocalDateTime.now());
        apiKeyMapper.insert(key);
        audit("OPEN_KEY_CREATE", "api_key", key.getId(), detail(
                "appId", appId, "name", name, "keyPrefix", prefix));
        return new ApiKeyCreatedVo(key.getId(), key.getName(), key.getKeyPrefix(), plainKey,
                key.getStatus() == null ? 1 : key.getStatus(), TimeUtil.fmt(key.getCreatedAt()));
    }

    // ==================== Webhook ====================

    public WebhookVo getWebhook(String appId) {
        requireApp(appId);
        WebhookEndpoint hook = findWebhook(appId);
        return hook == null ? null : webhookVo(hook, null);
    }

    @Transactional
    public WebhookVo saveWebhook(String appId, WebhookSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        requireApp(appId);
        String url = required(req.url(), "Webhook 地址不能为空", 255, "Webhook 地址");
        String lower = url.toLowerCase();
        if (!(lower.startsWith("http://") || lower.startsWith("https://"))
                || url.chars().anyMatch(Character::isWhitespace)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "Webhook 地址须为合法 http:// 或 https:// URL");
        }
        List<String> events = normalizeEvents(req.subscribedEvents());
        String eventStr = String.join(",", events);
        if (eventStr.length() > 255) {
            throw new BizException(ErrorCode.BAD_REQUEST, "订阅事件合计长度不能超过 255 个字符");
        }
        int status = req.status() == null ? 1 : req.status();
        if (status != 0 && status != 1) {
            throw new BizException(ErrorCode.BAD_REQUEST, "回调状态仅支持 0（停用）或 1（启用）");
        }
        WebhookEndpoint existing = findWebhook(appId);
        LocalDateTime now = LocalDateTime.now();
        String signingSecret = null;
        String hookId;
        if (existing == null) {
            signingSecret = "whsec_" + randomChars(40);
            WebhookEndpoint hook = new WebhookEndpoint();
            hook.setId(TimeUtil.newId("wh"));
            hook.setTenantId(current.getTenantId());
            hook.setAppId(appId);
            hook.setUrl(url);
            hook.setSigningSecret(signingSecret);
            hook.setSubscribedEvents(eventStr.isEmpty() ? null : eventStr);
            hook.setStatus(status);
            hook.setCreatedAt(now);
            webhookEndpointMapper.insert(hook);
            hookId = hook.getId();
        } else {
            hookId = existing.getId();
            webhookEndpointMapper.update(null, new UpdateWrapper<WebhookEndpoint>()
                    .eq("id", hookId)
                    .set("url", url)
                    .set("subscribed_events", eventStr.isEmpty() ? null : eventStr)
                    .set("status", status));
        }
        audit("OPEN_WEBHOOK_UPDATE", "webhook_endpoint", hookId, detail(
                "appId", appId, "url", url, "subscribedEvents", events, "status", status,
                "signingSecretGenerated", existing == null));
        WebhookEndpoint saved = webhookEndpointMapper.selectById(hookId);
        return webhookVo(saved == null ? new WebhookEndpoint() : saved, signingSecret);
    }

    // ==================== 调用日志 ====================

    public PageVo<OpenCallLogVo> listCallLogs(String apiKeyId, String endpoint, Integer statusCode,
                                              String startDate, String endDate,
                                              Integer page, Integer pageSize) {
        LambdaQueryWrapper<ApiCallLog> w = new LambdaQueryWrapper<>();
        String keyId = emptyToNull(apiKeyId);
        if (keyId != null) {
            w.eq(ApiCallLog::getApiKeyId, keyId);
        }
        String ep = emptyToNull(endpoint);
        if (ep != null) {
            w.like(ApiCallLog::getEndpoint, ep);
        }
        if (statusCode != null) {
            w.eq(ApiCallLog::getStatusCode, statusCode);
        }
        LocalDateTime start = parseDay(startDate, false);
        LocalDateTime end = parseDay(endDate, true);
        if (start != null && end != null && start.isAfter(end)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "开始日期不能晚于结束日期");
        }
        if (start != null) {
            w.ge(ApiCallLog::getCreatedAt, start);
        }
        if (end != null) {
            w.le(ApiCallLog::getCreatedAt, end);
        }
        w.orderByDesc(ApiCallLog::getCreatedAt).orderByDesc(ApiCallLog::getId);
        List<OpenCallLogVo> all = apiCallLogMapper.selectList(w).stream()
                .map(l -> new OpenCallLogVo(l.getId(), l.getApiKeyId(), l.getEndpoint(),
                        l.getStatusCode() == null ? 0 : l.getStatusCode(),
                        l.getCostMs() == null ? 0 : l.getCostMs(),
                        TimeUtil.fmt(l.getCreatedAt())))
                .toList();
        return page(all, page, pageSize);
    }

    // ==================== 内部辅助 ====================

    private OpenApp requireApp(String id) {
        OpenApp app = id == null || id.isBlank() ? null : openAppMapper.selectById(id);
        if (app == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "应用不存在");
        }
        return app;
    }

    private WebhookEndpoint findWebhook(String appId) {
        return webhookEndpointMapper.selectOne(new LambdaQueryWrapper<WebhookEndpoint>()
                .eq(WebhookEndpoint::getAppId, appId)
                .orderByAsc(WebhookEndpoint::getCreatedAt)
                .last("LIMIT 1"));
    }

    private OpenAppVo appVo(OpenApp a) {
        return new OpenAppVo(a.getId(), a.getName(), a.getAppKey(),
                a.getStatus() == null ? 0 : a.getStatus(),
                TimeUtil.fmt(a.getLastUsedAt()), TimeUtil.fmt(a.getCreatedAt()));
    }

    private ApiKeyVo apiKeyVo(ApiKey k) {
        return new ApiKeyVo(k.getId(), k.getName(), k.getKeyPrefix(),
                k.getStatus() == null ? 0 : k.getStatus(),
                TimeUtil.fmt(k.getLastUsedAt()), TimeUtil.fmt(k.getCreatedAt()));
    }

    private WebhookVo webhookVo(WebhookEndpoint h, String signingSecret) {
        return new WebhookVo(h.getId(), h.getUrl(), parseEvents(h.getSubscribedEvents()),
                h.getStatus() == null ? 0 : h.getStatus(),
                TimeUtil.fmt(h.getCreatedAt()), signingSecret);
    }

    private String generateAppKey() {
        for (int i = 0; i < 8; i++) {
            String candidate = "AK" + randomChars(18);
            Long n = openAppMapper.selectCount(new LambdaQueryWrapper<OpenApp>()
                    .eq(OpenApp::getAppKey, candidate));
            if (n == null || n == 0) {
                return candidate;
            }
        }
        throw new BizException(ErrorCode.BAD_REQUEST, "应用 app_key 生成冲突，请重试");
    }

    private static List<String> normalizeEvents(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String e : raw) {
            if (e == null) {
                continue;
            }
            String v = e.trim();
            if (v.isEmpty()) {
                continue;
            }
            if (v.length() > 64) {
                throw new BizException(ErrorCode.BAD_REQUEST, "订阅事件名长度不能超过 64 个字符");
            }
            set.add(v);
        }
        return new ArrayList<>(set);
    }

    private static List<String> parseEvents(String raw) {
        String s = emptyToNull(raw);
        if (s == null) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (String part : s.split(",")) {
            String v = part.trim();
            if (!v.isEmpty()) {
                list.add(v);
            }
        }
        return list;
    }

    private static String randomChars(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHANUM.charAt(RANDOM.nextInt(ALPHANUM.length())));
        }
        return sb.toString();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static LocalDateTime parseDay(String raw, boolean endOfDay) {
        String s = emptyToNull(raw);
        if (s == null) {
            return null;
        }
        try {
            String normalized = s.replace('T', ' ');
            if (normalized.length() >= 19) {
                return LocalDateTime.parse(normalized.substring(0, 19), DATE_TIME);
            }
            LocalDate d = LocalDate.parse(normalized);
            return endOfDay ? d.atTime(23, 59, 59) : d.atStartOfDay();
        } catch (Exception e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "日期格式应为 yyyy-MM-dd");
        }
    }

    private static String required(String raw, String emptyMsg, int maxLen, String label) {
        String v = emptyToNull(raw);
        if (v == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, emptyMsg);
        }
        if (v.length() > maxLen) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "长度不能超过 " + maxLen + " 个字符");
        }
        return v;
    }

    private static String emptyToNull(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        return v.isEmpty() ? null : v;
    }

    /** 内存分页（项目未注册 MyBatis-Plus 分页插件）。 */
    private static <T> PageVo<T> page(List<T> all, Integer page, Integer pageSize) {
        int p = page == null || page < 1 ? 1 : page;
        int size = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 100);
        int from = (int) Math.min((long) (p - 1) * size, all.size());
        int to = (int) Math.min((long) from + size, all.size());
        List<T> rows = all.isEmpty() ? List.of() : new ArrayList<>(all.subList(from, to));
        return new PageVo<>(rows, all.size(), p, size);
    }

    private void audit(String action, String targetType, String targetId, Map<String, Object> detail) {
        auditService.record(action, targetType, targetId, detail);
    }

    private static Map<String, Object> detail(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }
}
