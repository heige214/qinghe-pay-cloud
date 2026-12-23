package com.qinghe.paycloud.web;

import com.qinghe.paycloud.service.AlipayPayService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 支付宝异步通知入口：无 JWT、无权限点，安全性由 RSA2 验签 + 四校验保证。
 * 响应必须为纯字符串 success / failure，不能返回 JSON 信封。
 */
@RestController
@RequestMapping("/api/v1/public/alipay")
public class AlipayNotifyController {

    private final AlipayPayService payService;

    public AlipayNotifyController(AlipayPayService payService) {
        this.payService = payService;
    }

    @PostMapping(value = "/notify", produces = "text/plain;charset=UTF-8")
    public String notify(@RequestParam Map<String, String> params) {
        try {
            return payService.handleNotify(params) ? "success" : "failure";
        } catch (Exception e) {
            return "failure";
        }
    }
}
