package com.qinghe.paycloud.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 支付宝沙箱配置。
 * 私钥、公钥通过环境变量注入，禁止写入代码库或日志。
 */
@Component
@ConfigurationProperties(prefix = "alipay")
public class AlipayProperties {

    /** 沙箱应用 APPID */
    private String appId;
    /** 商户 PID，用于异步通知四校验 */
    private String sellerId = "2088721124557565";
    /** 沙箱网关地址 */
    private String gateway = "https://openapi-sandbox.dl.alipaydev.com/gateway.do";
    /** 应用私钥（PKCS#8 / PKCS#1 Base64 或 PEM），来自环境变量 ALIPAY_PRIVATE_KEY */
    private String privateKey;
    /** 支付宝公钥（X.509 Base64 或 PEM），来自环境变量 ALIPAY_PUBLIC_KEY */
    private String publicKey;
    /** 异步通知公网地址 */
    private String notifyUrl;
    private String signType = "RSA2";
    private String charset = "UTF-8";
    /** 主动查单补偿间隔（毫秒，默认 15s，F16 缩短首次查单延迟） */
    private long queryIntervalMs = 15000;
    /** 首次查单最小等待秒数（F16，避免过长 130s 悬挂） */
    private long queryFirstDelaySeconds = 20;
    /** 支付二维码有效时长（秒），仅用于前端提示 */
    private long qrExpireSeconds = 120;
    /** 关联渠道 ID（channels 表） */
    private String channelId = "CH_ALIPAY";

    public String getAppId() { return appId; }
    public void setAppId(String appId) { this.appId = appId; }
    public String getSellerId() { return sellerId; }
    public void setSellerId(String sellerId) { this.sellerId = sellerId; }
    public String getGateway() { return gateway; }
    public void setGateway(String gateway) { this.gateway = gateway; }
    public String getPrivateKey() { return privateKey; }
    public void setPrivateKey(String privateKey) { this.privateKey = privateKey; }
    public String getPublicKey() { return publicKey; }
    public void setPublicKey(String publicKey) { this.publicKey = publicKey; }
    public String getNotifyUrl() { return notifyUrl; }
    public void setNotifyUrl(String notifyUrl) { this.notifyUrl = notifyUrl; }
    public String getSignType() { return signType; }
    public void setSignType(String signType) { this.signType = signType; }
    public String getCharset() { return charset; }
    public void setCharset(String charset) { this.charset = charset; }
    public long getQueryIntervalMs() { return queryIntervalMs; }
    public void setQueryIntervalMs(long queryIntervalMs) { this.queryIntervalMs = queryIntervalMs; }
    public long getQueryFirstDelaySeconds() { return queryFirstDelaySeconds; }
    public void setQueryFirstDelaySeconds(long queryFirstDelaySeconds) { this.queryFirstDelaySeconds = queryFirstDelaySeconds; }
    public long getQrExpireSeconds() { return qrExpireSeconds; }
    public void setQrExpireSeconds(long qrExpireSeconds) { this.qrExpireSeconds = qrExpireSeconds; }
    public String getChannelId() { return channelId; }
    public void setChannelId(String channelId) { this.channelId = channelId; }
}
