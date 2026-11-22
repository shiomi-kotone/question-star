package com.wenqu.fill;

import com.wenqu.common.BusinessException;
import org.springframework.http.HttpStatus;

/** 超过限流阈值。除了统一错误格式，还要带上 Retry-After 头，见 RateLimitAdvice。 */
public class RateLimitedException extends BusinessException {

    private final long retryAfterSeconds;

    public RateLimitedException(long retryAfterSeconds) {
        this(retryAfterSeconds, "尝试次数太多，请稍后再试");
    }

    public RateLimitedException(long retryAfterSeconds, String message) {
        super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", message);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
