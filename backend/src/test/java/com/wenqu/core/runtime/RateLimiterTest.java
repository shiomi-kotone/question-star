package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    /** 手动拨动的时钟。 */
    private static final class FakeClock extends Clock {
        private Instant now = Instant.parse("2026-11-16T00:00:00Z");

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
    void blocksAfterTheLimitWithinTheWindow() {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new RateLimiter(3, Duration.ofMinutes(10), 100, clock);
        assertThat(limiter.tryAcquire("a").allowed()).isTrue();
        clock.advance(Duration.ofMinutes(1));
        assertThat(limiter.tryAcquire("a").allowed()).isTrue();
        assertThat(limiter.tryAcquire("a").allowed()).isTrue();

        RateLimiter.Decision denied = limiter.tryAcquire("a");
        assertThat(denied.allowed()).isFalse();
        // 最早一次在 0 分，窗口 10 分钟，现在是 1 分：还要等 9 分钟 = 540 秒。
        assertThat(denied.retryAfter()).isEqualTo(Duration.ofMinutes(9));
        assertThat(denied.retryAfterSeconds()).isEqualTo(540);
        // 其他 key 不受影响。
        assertThat(limiter.tryAcquire("b").allowed()).isTrue();
    }

    @Test
    void slidingWindowRecoversOneSlotAtATime() {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new RateLimiter(2, Duration.ofMinutes(10), 100, clock);
        limiter.tryAcquire("a");
        clock.advance(Duration.ofMinutes(5));
        limiter.tryAcquire("a");
        assertThat(limiter.tryAcquire("a").allowed()).isFalse();

        // 10 分整：第一次正好滑出窗口，空出一个名额；第二次（5 分）还在。
        clock.advance(Duration.ofMinutes(5));
        assertThat(limiter.tryAcquire("a").allowed()).isTrue();
        assertThat(limiter.tryAcquire("a").allowed()).isFalse();

        clock.advance(Duration.ofMinutes(20));
        assertThat(limiter.tryAcquire("a").allowed()).isTrue();
        assertThat(limiter.tryAcquire("a").allowed()).isTrue();
    }

    @Test
    void deniedAttemptsDoNotExtendTheWait() {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new RateLimiter(1, Duration.ofSeconds(60), 100, clock);
        limiter.tryAcquire("a");
        for (int i = 0; i < 10; i++) {
            clock.advance(Duration.ofSeconds(5));
            limiter.tryAcquire("a");
        }
        // 0 秒那一次放行，之后 10 次都被拒绝且不计数；50 秒时还要等 10 秒。
        assertThat(limiter.tryAcquire("a").retryAfterSeconds()).isEqualTo(10);
        clock.advance(Duration.ofSeconds(10));
        assertThat(limiter.tryAcquire("a").allowed()).isTrue();
    }

    @Test
    void retryAfterRoundsUp() {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new RateLimiter(1, Duration.ofSeconds(60), 100, clock);
        limiter.tryAcquire("a");
        clock.advance(Duration.ofMillis(59_500));
        // 还剩 0.5 秒，向上取整为 1 秒。
        assertThat(limiter.tryAcquire("a").retryAfterSeconds()).isEqualTo(1);
    }

    @Test
    void keyCountStaysBounded() {
        FakeClock clock = new FakeClock();
        RateLimiter limiter = new RateLimiter(1, Duration.ofMinutes(10), 3, clock);
        limiter.tryAcquire("a");
        limiter.tryAcquire("b");
        limiter.tryAcquire("c");
        assertThat(limiter.size()).isEqualTo(3);

        // 都没过期：淘汰最久没出现的 a。
        limiter.tryAcquire("d");
        assertThat(limiter.size()).isEqualTo(3);
        assertThat(limiter.tryAcquire("b").allowed()).isFalse();
        assertThat(limiter.tryAcquire("c").allowed()).isFalse();
        assertThat(limiter.tryAcquire("d").allowed()).isFalse();

        // 全部过期后，新 key 进来时先清掉过期的。
        clock.advance(Duration.ofMinutes(11));
        limiter.tryAcquire("e");
        assertThat(limiter.size()).isEqualTo(1);
        for (int i = 0; i < 1000; i++) {
            limiter.tryAcquire("k" + i);
        }
        assertThat(limiter.size()).isEqualTo(3);
    }
}
