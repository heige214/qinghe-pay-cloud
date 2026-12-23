package com.qinghe.paycloud.gateway;

import java.util.Map;

/**
 * 支付宝当面付网关（沙箱）。
 * 签名与验签遵循支付宝开放平台《自行实现验签》规范（沙箱实测通过）：
 * - 请求：按 key 升序拼 k=v&...，仅剔除 sign，sign_type 参与签名
 * - 异步通知：剔除 sign（及通知中不存在的 sign_type）后按 key 升序拼 k=v&...
 * - 同步 API 响应：对 xxx_response 的原始 JSON 子串（含 {}、双引号、\/ 转义）验签
 */
public interface AlipayGateway {

    /** 统一收单线下交易预创建，返回 qr_code 内容 */
    String createQrCode(String outTradeNo, long amountFen, String subject);

    /** 交易查询，返回状态与渠道流水号 */
    TradeResult queryTrade(String outTradeNo);

    /**
     * 关闭未支付交易（alipay.trade.close）。
     * 返回 true 表示支付宝侧已关闭或不存在有效交易；返回 false 表示网关异常，需稍后重试，
     * 调用方此时不得本地关单，以免用户仍可扫码付款却出现本地已关闭的资金悬挂。
     */
    boolean closeTrade(String outTradeNo);

    /** 异步通知验签（RSA2 + 支付宝公钥） */
    boolean verifyNotify(Map<String, String> params);

    /** 原路退款（alipay.trade.refund），返回支付宝退款单号 */
    String refund(String outTradeNo, String tradeNo, long amountFen, String reason);

    record TradeResult(String tradeStatus, String tradeNo, String totalAmount) {
        public boolean isSuccess() {
            return "TRADE_SUCCESS".equals(tradeStatus) || "TRADE_FINISHED".equals(tradeStatus);
        }
    }
}
