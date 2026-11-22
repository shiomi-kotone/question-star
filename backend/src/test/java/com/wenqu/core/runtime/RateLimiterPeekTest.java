package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** peek 只看不记，用于访问密码只数失败次数（DST-07）。 */
class RateLimiterPeekTest {

    private static final class FakeClock extends Clock {
        private Instant now = Instant.parse("2026-11-17T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void peekDoesNotConsumeOrRememberKeys() {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new RateLimiter(2, Duration.ofMinutes(10), 100, clock);
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.peek("a").allowed()).isTrue();
        }
        assertThat(limiter.size()).isZero();
        limiter.tryAcquire("a");
        assertThat(limiter.peek("a").allowed()).isTrue();
        limiter.tryAcquire("a");
        RateLimiter.Decision denied = limiter.peek("a");
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isEqualTo(600);
        // 窗口过去后恢复。
        clock.advance(Duration.ofMinutes(10));
        assertThat(limiter.peek("a").allowed()).isTrue();
    }
}
