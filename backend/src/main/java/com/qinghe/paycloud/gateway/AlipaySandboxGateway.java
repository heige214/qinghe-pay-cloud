package com.qinghe.paycloud.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TraceContext;
import com.qinghe.paycloud.config.AlipayProperties;
import com.qinghe.paycloud.service.ChannelMetricsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 支付宝沙箱当面付实现：JDK HttpClient + RSA2，无第三方 SDK 依赖。
 * 2026-12-22 沙箱真机实测通过，三种待签串必须区分：
 * - 请求签名（getSignContent）：剔除 sign 与空值，保留 sign_type=RSA2；
 * - 同步 API 响应验签：xxx_response 原始 JSON 子串（含 {}、双引号、\/ 转义）；
 * - 异步通知验签（getSignCheckContentV1）：剔除 sign 与 sign_type，按 key 升序拼 k=v&...。
 */
@Component
public class AlipaySandboxGateway implements AlipayGateway {

    private static final Logger log = LoggerFactory.getLogger(AlipaySandboxGateway.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final AlipayProperties props;
    private final ObjectMapper mapper;
    private final ChannelMetricsService metrics;
    private final PrivateKey privateKey;
    private final PublicKey alipayPublicKey;

    public AlipaySandboxGateway(AlipayProperties props, ObjectMapper mapper, ChannelMetricsService metrics) {
        this.props = props;
        this.mapper = mapper;
        this.metrics = metrics;
        PrivateKey pk = null;
        PublicKey pub = null;
        if (props.getPrivateKey() != null && !props.getPrivateKey().isBlank()
                && props.getPublicKey() != null && !props.getPublicKey().isBlank()) {
            try {
                pk = loadPrivateKey(props.getPrivateKey());
                pub = KeyFactory.getInstance("RSA")
                        .generatePublic(new X509EncodedKeySpec(toDer(props.getPublicKey())));
            } catch (Exception e) {
                throw new IllegalStateException("支付宝密钥格式错误，请检查 ALIPAY_PRIVATE_KEY / ALIPAY_PUBLIC_KEY", e);
            }
        }
        this.privateKey = pk;
        this.alipayPublicKey = pub;
    }

    /** 携带支付宝 sub_code，供关单、前端提示与运维日志区分「参数/重复单号」与「系统异常」 */
    public static final class AliBizException extends BizException {
        private final String subCode;

        AliBizException(String subCode, String msg) {
            super(classify(subCode), "支付宝接口失败"
                    + (subCode == null || subCode.isBlank() ? "" : "[" + subCode + "]")
                    + "：" + msg);
            this.subCode = subCode;
        }

        public String subCode() {
            return subCode;
        }

        private static int classify(String subCode) {
            String c = subCode == null ? "" : subCode;
            if (c.startsWith("ACQ.") || c.startsWith("ILLEGAL") || c.startsWith("INVALID")
                    || c.startsWith("isv.")) {
                return ErrorCode.BAD_REQUEST;
            }
            return ErrorCode.SERVER_ERROR;
        }
    }

    private void requireKeys() {
        if (privateKey == null || alipayPublicKey == null
                || props.getAppId() == null || props.getAppId().isBlank()
                || props.getNotifyUrl() == null || props.getNotifyUrl().isBlank()) {
            throw new BizException(ErrorCode.SERVER_ERROR,
                    "支付宝沙箱未配置完整：请设置环境变量 ALIPAY_PRIVATE_KEY 并检查 alipay.* 配置");
        }
    }

    @Override
    public String createQrCode(String outTradeNo, long amountFen, String subject) {
        requireKeys();
        if (amountFen <= 0) throw new BizException(ErrorCode.BAD_REQUEST, "支付金额必须大于 0");
        Map<String, String> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", outTradeNo);
        biz.put("total_amount", fenToYuan(amountFen));
        biz.put("subject", subject);
        JsonNode resp = execute("alipay.trade.precreate", biz);
        String qr = resp.path("qr_code").asText("");
        if (qr.isBlank()) throw new BizException(ErrorCode.SERVER_ERROR, "支付宝未返回收款二维码");
        return qr;
    }

    @Override
    public TradeResult queryTrade(String outTradeNo) {
        requireKeys();
        Map<String, String> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", outTradeNo);
        JsonNode resp = execute("alipay.trade.query", biz);
        return new TradeResult(
                resp.path("trade_status").asText(""),
                resp.path("trade_no").asText(""),
                resp.path("total_amount").asText(""));
    }

    @Override
    public boolean closeTrade(String outTradeNo) {
        requireKeys();
        Map<String, String> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", outTradeNo);
        try {
            execute("alipay.trade.close", biz);
            return true;
        } catch (AliBizException e) {
            // 支付宝侧本就不存在有效交易，视为已关闭，可安全落本地 CLOSED
            if ("ACQ.TRADE_NOT_EXIST".equals(e.subCode)) {
                log.info("支付宝交易不存在，视为已关闭 outTradeNo={}", outTradeNo);
                return true;
            }
            log.warn("支付宝关单业务失败 outTradeNo={} subCode={} msg={}", outTradeNo, e.subCode, e.getMessage());
            return false;
        } catch (BizException e) {
            log.warn("支付宝关单失败 outTradeNo={} err={}", outTradeNo, e.getMessage());
            return false;
        }
    }

    @Override
    public String refund(String outTradeNo, String tradeNo, long amountFen, String reason) {
        requireKeys();
        if (amountFen <= 0) throw new BizException(ErrorCode.BAD_REQUEST, "退款金额必须大于 0");
        Map<String, String> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", outTradeNo);
        if (tradeNo != null && !tradeNo.isBlank()) biz.put("trade_no", tradeNo);
        biz.put("refund_amount", fenToYuan(amountFen));
        String outRequestNo = "RF" + outTradeNo + "_" + amountFen;
        biz.put("out_request_no", outRequestNo);
        if (reason != null && !reason.isBlank()) biz.put("refund_reason", reason);
        JsonNode resp = execute("alipay.trade.refund", biz);
        // 当面付退款响应在部分沙箱/通道下不返回 refund_id，以 out_request_no（幂等键）作为退款凭据，
        // 避免「支付宝已真实退款、本地却因缺字段回滚导致账实不符」
        String refundId = resp.path("refund_id").asText("");
        if (refundId.isBlank()) refundId = outRequestNo;
        log.info("支付宝原路退款成功 outTradeNo={} refundNo={} fundChange={} refundFee={}",
                outTradeNo, refundId, resp.path("fund_change").asText(""),
                resp.path("refund_fee").asText(""));
        return refundId;
    }

    @Override
    public boolean verifyNotify(Map<String, String> params) {
        requireKeys();
        if (params == null || params.isEmpty()) return false;
        String sign = params.get("sign");
        if (sign == null || sign.isBlank()) return false;
        // 异步通知验签用 getSignCheckContentV1：剔除 sign 与 sign_type
        // （与请求签名 getSignContent 不同，后者保留 sign_type，2026-12-22 真机回调实测确认）
        String content = joinForSign(params, false);
        log.debug("ALIPAY_NOTIFY_VERIFY keys={} content_len={}", params.keySet(), content.length());
        return verify(content, sign);
    }

    /** F04 网关连通性自检结果：仅返回配置状态与脱敏摘要，绝不回显私钥/公钥原文 */
    public record SelfCheckVo(boolean configReady, boolean gatewayReachable, boolean signatureVerified,
                              long responseMs, String appIdMasked, String gatewayHost,
                              String message, String traceId) {}

    /**
     * F04 不回显私钥的网关自检：以不存在的测试单号发起真实 RSA2 签名 alipay.trade.query，
     * 无资金副作用、不计入渠道业务指标；响应验签通过即证明密钥/签名/网络/验签链路可用。
     */
    public SelfCheckVo selfCheck() {
        String traceId = TraceContext.current();
        String appId = props.getAppId() == null ? "" : props.getAppId();
        String appIdMasked = appId.length() > 8
                ? appId.substring(0, 4) + "****" + appId.substring(appId.length() - 4) : "****";
        String gatewayHost;
        try {
            gatewayHost = URI.create(props.getGateway()).getHost();
        } catch (Exception e) {
            gatewayHost = "INVALID_GATEWAY";
        }
        boolean configReady = privateKey != null && alipayPublicKey != null && !appId.isBlank();
        if (!configReady) {
            return new SelfCheckVo(false, false, false, 0, appIdMasked, gatewayHost,
                    "支付宝密钥或 APPID 未配置完整，请检查环境变量 ALIPAY_PRIVATE_KEY", traceId);
        }
        requireTenant();
        Map<String, String> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", "QHSELFCHECK" + System.currentTimeMillis());
        long started = System.nanoTime();
        try {
            doExecute("alipay.trade.query", biz);
            long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000);
            return new SelfCheckVo(true, true, true, ms, appIdMasked, gatewayHost,
                    "网关连通、RSA2 签名与响应验签正常（不存在的自检单号，无资金动作）", traceId);
        } catch (AliBizException e) {
            // doExecute 验签通过后才解析业务码；ACQ.TRADE_NOT_EXIST 正是自检预期结果
            long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000);
            boolean expected = "ACQ.TRADE_NOT_EXIST".equals(e.subCode());
            return new SelfCheckVo(true, true, expected, ms, appIdMasked, gatewayHost,
                    expected ? "网关连通、RSA2 签名与响应验签正常（自检单号不存在，无资金动作）"
                            : "网关响应验签通过，但业务返回 " + e.subCode(), traceId);
        } catch (BizException e) {
            long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000);
            boolean verifyFailed = e.getMessage() != null && e.getMessage().contains("验签");
            return new SelfCheckVo(true, !verifyFailed, false, ms, appIdMasked, gatewayHost,
                    "网关自检失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage()), traceId);
        }
    }

    /** 发起网关请求，并对同步响应按原始 JSON 子串验签；统一记录真实耗时与成败用于渠道监控 */
    private JsonNode execute(String method, Map<String, String> biz) {
        String tenantId = requireTenant();
        long started = System.nanoTime();
        boolean ok = false;
        try {
            JsonNode node = doExecute(method, biz);
            ok = true;
            return node;
        } catch (BizException e) {
            log.warn("支付宝网关业务失败 traceId={} method={} code={} msg={}",
                    TraceContext.current(), method, e.getCode(), e.getMessage());
            throw e;
        } finally {
            long elapsedMs = Math.max(0, (System.nanoTime() - started) / 1_000_000);
            try {
                metrics.record(tenantId, props.getChannelId(), ok, elapsedMs, false);
            } catch (Exception ignored) {
                // 监控埋点异常不得影响支付主链路
            }
        }
    }

    /** 网关调用必须处于明确的租户上下文，禁止默认 T001 造成多租户埋点串户 */
    private static String requireTenant() {
        var ctx = AuthContext.get();
        if (ctx == null || ctx.getTenantId() == null || ctx.getTenantId().isBlank()) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "支付宝网关调用缺少租户上下文");
        }
        return ctx.getTenantId();
    }

    private JsonNode doExecute(String method, Map<String, String> biz) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("app_id", props.getAppId());
        params.put("method", method);
        params.put("format", "JSON");
        params.put("charset", props.getCharset());
        params.put("sign_type", props.getSignType());
        params.put("timestamp", TS.format(LocalDateTime.now(ZONE_SHANGHAI)));
        params.put("version", "1.0");
        params.put("notify_url", props.getNotifyUrl());
        try {
            params.put("biz_content", mapper.writeValueAsString(biz));
            params.put("sign", sign(joinForSign(params, true)));
            String form = formEncode(params);
            HttpRequest req = HttpRequest.newBuilder(URI.create(props.getGateway()))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/x-www-form-urlencoded;charset=" + props.getCharset())
                    .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) {
                throw new BizException(ErrorCode.SERVER_ERROR, "支付宝网关 HTTP " + res.statusCode());
            }
            String raw = res.body();
            String responseKey = method.replace('.', '_') + "_response";
            String sign = extractSign(raw);
            String content = extractResponseJson(raw, responseKey);
            if (sign == null || content == null || !verify(content, sign)) {
                throw new BizException(ErrorCode.SERVER_ERROR, "支付宝响应验签失败");
            }
            JsonNode node = mapper.readTree(content);
            if (!"10000".equals(node.path("code").asText())) {
                String msg = node.path("sub_msg").asText(node.path("msg").asText("支付宝接口调用失败"));
                String subCode = node.path("sub_code").asText("");
                log.warn("支付宝接口业务失败 method={} code={} subCode={} msg={}",
                        method, node.path("code").asText(), subCode, msg);
                throw new AliBizException(subCode, msg);
            }
            return node;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("支付宝网关调用异常 method={} err={}", method, e.getMessage());
            throw new BizException(ErrorCode.SERVER_ERROR, "支付宝网关调用异常，请稍后重试");
        }
    }

    /**
     * 按 key 升序拼 k=v&...，过滤空值。
     * @param includeSignType true=请求签名 getSignContent（保留 sign_type）；false=通知验签 getSignCheckContentV1（剔除 sign 与 sign_type）
     */
    private String joinForSign(Map<String, String> params, boolean includeSignType) {
        TreeMap<String, String> sorted = new TreeMap<>();
        params.forEach((k, v) -> {
            boolean skip = "sign".equals(k) || (!includeSignType && "sign_type".equals(k));
            if (!skip && v != null && !v.isEmpty()) {
                sorted.put(k, v);
            }
        });
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private String sign(String content) throws Exception {
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(privateKey);
        signature.update(content.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(signature.sign());
    }

    private boolean verify(String content, String sign) {
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(alipayPublicKey);
            signature.update(content.getBytes(StandardCharsets.UTF_8));
            return signature.verify(Base64.getDecoder().decode(sign));
        } catch (Exception e) {
            log.warn("支付宝验签异常：{}", e.getMessage());
            return false;
        }
    }

    /** 从原始响应中提取顶层 sign（不修改原始 JSON 转义） */
    private String extractSign(String raw) throws Exception {
        JsonNode top = mapper.readTree(raw);
        return top.path("sign").asText(null);
    }

    /** 提取 xxx_response 的原始 JSON 子串，保留双引号与 \/ 转义 */
    private String extractResponseJson(String raw, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*").matcher(raw);
        if (!m.find()) return null;
        int start = m.end();
        java.util.regex.Matcher sign = java.util.regex.Pattern
                .compile(",\\s*\"sign\"\\s*:").matcher(raw);
        int end = sign.find(start) ? sign.start() : raw.lastIndexOf('}') + 1;
        return raw.substring(start, end);
    }

    private String formEncode(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private static String fenToYuan(long fen) {
        return BigDecimal.valueOf(fen, 2).setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    private static byte[] toDer(String key) {
        String clean = key.replaceAll("\\s+", "")
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "");
        return Base64.getDecoder().decode(clean);
    }

    /** 兼容 PKCS#8 与 PKCS#1（支付宝密钥工具可能生成 RSA PRIVATE KEY） */
    private static PrivateKey loadPrivateKey(String pemOrBase64) throws Exception {
        byte[] der = toDer(pemOrBase64);
        // PKCS#8: 30 ... 02 01 00 30 0d ...；PKCS#1: 30 ... 02 01 00 02 82 ...
        byte[] pkcs8 = der.length > 6 && (der[0] & 0xFF) == 0x30
                && der[2] == 0x02 && der[4] == 0x01 && der[5] == 0x02
                ? wrapPkcs1(der) : der;
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    }

    private static byte[] wrapPkcs1(byte[] pkcs1) throws Exception {
        byte[] algId = new byte[]{0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86,
                (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00};
        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        inner.write(new byte[]{0x02, 0x01, 0x00});
        inner.write(algId);
        inner.write(derTag(0x04, pkcs1));
        return derTag(0x30, inner.toByteArray());
    }

    private static byte[] derTag(int tag, byte[] content) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = content.length;
        if (len < 128) {
            out.write(len);
        } else if (len < 256) {
            out.write(0x81);
            out.write(len);
        } else {
            out.write(0x82);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        }
        out.write(content);
        return out.toByteArray();
    }
}
