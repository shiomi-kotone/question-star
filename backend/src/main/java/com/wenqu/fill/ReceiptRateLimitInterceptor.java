package com.wenqu.fill;

import com.wenqu.core.runtime.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 回执码接口的限流（FIL-14、FIL-15）。回执码不是登录凭证，但能看到答卷状态、能撤回，
 * 所以要防止有人批量试码。按来源 IP 计数，只信 getRemoteAddr，不信 X-Forwarded-For 这类可伪造的头。
 */
public class ReceiptRateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter limiter;

    public ReceiptRateLimitInterceptor(RateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"POST".equals(request.getMethod())) {
            return true;
        }
        RateLimiter.Decision decision = limiter.tryAcquire(request.getRemoteAddr());
        if (!decision.allowed()) {
            throw new RateLimitedException(decision.retryAfterSeconds());
        }
        return true;
    }
}
