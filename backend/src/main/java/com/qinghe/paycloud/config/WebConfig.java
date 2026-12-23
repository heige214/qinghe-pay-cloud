package com.qinghe.paycloud.config;
import com.qinghe.paycloud.auth.AuthInterceptor;
import com.qinghe.paycloud.auth.PermissionInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
@Configuration
public class WebConfig implements WebMvcConfigurer {
    /** 支付宝异步通知：无 JWT、无功能权限点，安全性由 RSA2 验签 + 四校验保证 */
    private static final String ALIPAY_NOTIFY = "/api/v1/public/alipay/notify";
    private final AuthInterceptor authInterceptor;
    private final PermissionInterceptor permissionInterceptor;
    public WebConfig(AuthInterceptor authInterceptor, PermissionInterceptor permissionInterceptor) {
        this.authInterceptor = authInterceptor; this.permissionInterceptor = permissionInterceptor;
    }
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/v1/**")
                .excludePathPatterns("/api/v1/auth/login", ALIPAY_NOTIFY);
        registry.addInterceptor(permissionInterceptor)
                .addPathPatterns("/api/v1/**")
                .excludePathPatterns("/api/v1/auth/**", ALIPAY_NOTIFY);
    }
    @Override public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**").allowedOriginPatterns("*")
                .allowedMethods("GET","POST","PUT","PATCH","DELETE","OPTIONS").allowedHeaders("*");
    }
}
