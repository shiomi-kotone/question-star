package com.wenqu.fill;

import com.wenqu.common.BusinessException;
import com.wenqu.core.runtime.RateLimiter;
import java.util.function.Supplier;

/**
 * 访问密码（DST-07）的防暴力猜测：按来源 IP 只数失败次数。
 * 超限后无论密码对不对都返回 429，否则猜中的那一次仍会成功；输对密码的人不占名额，
 * 一个教室共用出口 IP 时不会因为大家都输了一次密码就被拦。
 */
public class VerifyGuard {

    private final RateLimiter failures;

    public VerifyGuard(RateLimiter failures) {
        this.failures = failures;
    }

    public <T> T attempt(String address, Supplier<T> verify) {
        RateLimiter.Decision decision = failures.peek(address);
        if (!decision.allowed()) {
            throw new RateLimitedException(decision.retryAfterSeconds(), "密码错误次数太多，请稍后再试");
        }
        try {
            return verify.get();
        } catch (BusinessException e) {
            if ("PASSWORD_WRONG".equals(e.code())) {
                failures.tryAcquire(address);
            }
            throw e;
        }
    }
}
