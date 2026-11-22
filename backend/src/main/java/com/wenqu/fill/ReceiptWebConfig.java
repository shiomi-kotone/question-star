package com.wenqu.fill;

import com.wenqu.core.runtime.RateLimiter;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 把回执码限流挂到查询、撤回、续答和发码四个接口上。阈值见 application.yml 的 wenqu.receipt.rate-limit。 */
@Configuration
public class ReceiptWebConfig implements WebMvcConfigurer {

    private final RateLimiter limiter;

    public ReceiptWebConfig(@Value("${wenqu.receipt.rate-limit.max-attempts:20}") int maxAttempts,
                            @Value("${wenqu.receipt.rate-limit.window:10m}") Duration window,
                            @Value("${wenqu.receipt.rate-limit.max-keys:10000}") int maxKeys) {
        this.limiter = new RateLimiter(maxAttempts, window, maxKeys, Clock.systemUTC());
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new ReceiptRateLimitInterceptor(limiter))
                .addPathPatterns("/api/v1/public/receipts/**", "/api/v1/public/sessions/resume", "/api/v1/public/sessions/*/receipt");
    }
}
