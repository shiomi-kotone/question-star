package com.wenqu.fill;

import com.wenqu.core.runtime.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 填写端公开接口的限流（SEC-01）：开始作答、自动暂存、提交，各用一个计数器，按来源 IP 计数。
 * 和回执码限流一样只信 getRemoteAddr，不信 X-Forwarded-For。只对指定的 HTTP 方法计数，
 * 同一路径上的其他方法（例如取回会话的 GET）不受影响。
 */
public class PublicRateLimitInterceptor implements HandlerInterceptor {

    private final String method;
    private final RateLimiter limiter;
    private final String message;

    public PublicRateLimitInterceptor(String method, RateLimiter limiter, String message) {
        this.method = method;
        this.limiter = limiter;
        this.message = message;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!method.equals(request.getMethod())) {
            return true;
        }
        RateLimiter.Decision decision = limiter.tryAcquire(request.getRemoteAddr());
        if (!decision.allowed()) {
            throw new RateLimitedException(decision.retryAfterSeconds(), message);
        }
        return true;
    }
}
