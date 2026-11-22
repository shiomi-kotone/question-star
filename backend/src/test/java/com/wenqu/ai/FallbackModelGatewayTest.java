package com.wenqu.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wenqu.core.ai.ModelGateway;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException.Kind;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.Test;

/** AI-03：主模型失败时什么情况切到备用、什么情况不切。只用假模型。 */
class FallbackModelGatewayTest {

    private static final ModelGateway.ModelRequest REQUEST = new ModelGateway.ModelRequest("review", "v1", "系统", "用户", null, ModelGateway.Effort.LOW, 100);
    private static final ModelGateway.ModelRequest QUICK = new ModelGateway.ModelRequest("interview", "v1", "系统", "访谈材料", null, ModelGateway.Effort.LOW, 100,
            Duration.ofSeconds(12));

    /** 依次给出预设的回复；回复是异常时抛出。 */
    private static final class Scripted implements ModelGateway {
        private final String name;
        private final Deque<Object> replies = new ArrayDeque<>();
        int calls;
        ModelRequest lastRequest;

        Scripted(String name, Object... replies) {
            this.name = name;
            this.replies.addAll(List.of(replies));
        }

        @Override
        public ModelResponse complete(ModelRequest request) {
            calls++;
            lastRequest = request;
            Object reply = replies.poll();
            if (reply instanceof RuntimeException failure) {
                throw failure;
            }
            return new ModelResponse((String) reply, name + "-answered", 1, 2);
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public String modelName() {
            return name;
        }
    }

    private static ModelGateway.ModelUnavailableException failure(Kind kind, String message) {
        return new ModelGateway.ModelUnavailableException(kind, message);
    }

    @Test
    void primarySuccessNeverTouchesFallback() {
        Scripted primary = new Scripted("gemini", "主");
        Scripted backup = new Scripted("relay", "备");

        ModelGateway.ModelResponse response = new FallbackModelGateway(primary, backup).complete(REQUEST);

        assertEquals("主", response.text());
        assertEquals("gemini-answered", response.model());
        assertEquals(1, primary.calls);
        assertEquals(0, backup.calls);
    }

    @Test
    void transientFailuresSwitchToFallback() {
        for (Kind kind : List.of(Kind.QUOTA, Kind.OVERLOADED, Kind.NETWORK, Kind.TIMEOUT, Kind.AUTH, Kind.NOT_FOUND, Kind.OTHER)) {
            Scripted primary = new Scripted("gemini", failure(kind, "主模型失败"));
            Scripted backup = new Scripted("relay", "备");

            ModelGateway.ModelResponse response = new FallbackModelGateway(primary, backup).complete(REQUEST);

            assertEquals("备", response.text(), kind.name());
            assertEquals("relay-answered", response.model(), kind.name());
            assertEquals(1, primary.calls, kind.name());
            assertEquals(1, backup.calls, kind.name());
        }
    }

    @Test
    void requestProblemsAreNotRetriedOnFallback() {
        for (Kind kind : List.of(Kind.BAD_REQUEST, Kind.REFUSED, Kind.TRUNCATED)) {
            ModelGateway.ModelUnavailableException original = failure(kind, "请求有问题");
            Scripted primary = new Scripted("gemini", original);
            Scripted backup = new Scripted("relay", "备");

            ModelGateway.ModelUnavailableException thrown = assertThrows(ModelGateway.ModelUnavailableException.class,
                    () -> new FallbackModelGateway(primary, backup).complete(REQUEST));

            assertSame(original, thrown, kind.name());
            assertEquals(0, backup.calls, kind.name());
        }
    }

    @Test
    void cancelledCallsAreNotRetriedOnFallback() {
        ModelGateway.ModelUnavailableException original = failure(Kind.CANCELLED, "调用模型被中断");
        Scripted primary = new Scripted("gemini", original);
        Scripted backup = new Scripted("relay", "备");

        assertSame(original, assertThrows(ModelGateway.ModelUnavailableException.class, () -> new FallbackModelGateway(primary, backup).complete(REQUEST)));
        assertEquals(0, backup.calls);
    }

    @Test
    void interruptedCallerNeverReachesFallbackWhateverTheKind() {
        // 有的适配器把中断归成超时或网络错误（如 SDK 的 InterruptedIOException），只看线程状态兜底。
        ModelGateway.ModelUnavailableException original = failure(Kind.TIMEOUT, "调用模型超时");
        Scripted primary = new Scripted("gemini", original);
        Scripted backup = new Scripted("relay", "备");
        Thread.currentThread().interrupt();
        try {
            assertSame(original, assertThrows(ModelGateway.ModelUnavailableException.class, () -> new FallbackModelGateway(primary, backup).complete(REQUEST)));
            assertEquals(0, backup.calls);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void firstAttemptTimeoutOnlyShortensTheConfiguredTimeout() {
        Duration configured = Duration.ofSeconds(180);
        assertEquals(configured, REQUEST.timeoutWithin(configured));
        assertEquals(Duration.ofSeconds(12), QUICK.timeoutWithin(configured));
        assertEquals(Duration.ofSeconds(5), QUICK.timeoutWithin(Duration.ofSeconds(5)));
        assertSame(REQUEST, REQUEST.withoutFirstAttemptTimeout());
        assertNull(QUICK.withoutFirstAttemptTimeout().firstAttemptTimeout());
    }

    @Test
    void fallbackIsNotBoundByTheFirstAttemptTimeout() {
        Scripted primary = new Scripted("gemini", failure(Kind.TIMEOUT, "调用模型超时"));
        Scripted backup = new Scripted("relay", "备");

        new FallbackModelGateway(primary, backup).complete(QUICK);

        assertEquals(Duration.ofSeconds(12), primary.lastRequest.firstAttemptTimeout());
        assertNull(backup.lastRequest.firstAttemptTimeout());
        assertEquals(QUICK.user(), backup.lastRequest.user());
    }

    @Test
    void failedPrimaryIsSkippedDuringCooldownThenTriedAgain() {
        MutableClock clock = new MutableClock();
        Scripted primary = new Scripted("gemini", failure(Kind.QUOTA, "HTTP 429"), "主恢复了");
        Scripted backup = new Scripted("relay", "备1", "备2", failure(Kind.NETWORK, "断网"));
        FallbackModelGateway gateway = new FallbackModelGateway(primary, backup, clock, Duration.ofMinutes(5));

        assertEquals("备1", gateway.complete(QUICK).text());
        assertEquals(1, primary.calls);

        clock.advance(Duration.ofMinutes(4));
        assertEquals("备2", gateway.complete(QUICK).text());
        assertEquals(1, primary.calls, "冷却期内不再先试主模型");
        assertNull(backup.lastRequest.firstAttemptTimeout(), "冷却期内备用模型也不受首选上限约束");

        ModelGateway.ModelUnavailableException thrown = assertThrows(ModelGateway.ModelUnavailableException.class, () -> gateway.complete(REQUEST));
        assertEquals("主模型刚失败过，暂时跳过；备用模型：断网", thrown.getMessage());
        assertEquals(Kind.NETWORK, thrown.kind());
        assertEquals(1, primary.calls);

        clock.advance(Duration.ofMinutes(2));
        assertEquals("主恢复了", gateway.complete(REQUEST).text());
        assertEquals(2, primary.calls);
    }

    @Test
    void requestProblemsDoNotStartACooldown() {
        MutableClock clock = new MutableClock();
        Scripted primary = new Scripted("gemini", failure(Kind.BAD_REQUEST, "请求有问题"), "主");
        Scripted backup = new Scripted("relay", "备");
        FallbackModelGateway gateway = new FallbackModelGateway(primary, backup, clock, Duration.ofMinutes(5));

        assertThrows(ModelGateway.ModelUnavailableException.class, () -> gateway.complete(REQUEST));
        assertEquals("主", gateway.complete(REQUEST).text());
        assertEquals(0, backup.calls);
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-20T10:00:00Z");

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
    void bothFailingCombinesMessagesAndUsesFallbackKind() {
        Scripted primary = new Scripted("gemini", failure(Kind.QUOTA, "模型服务返回 HTTP 429：quota"));
        Scripted backup = new Scripted("relay", failure(Kind.AUTH, "模型服务返回 HTTP 401：bad key"));

        ModelGateway.ModelUnavailableException thrown = assertThrows(ModelGateway.ModelUnavailableException.class,
                () -> new FallbackModelGateway(primary, backup).complete(REQUEST));

        assertEquals("主模型：模型服务返回 HTTP 429：quota；备用模型：模型服务返回 HTTP 401：bad key", thrown.getMessage());
        assertEquals(Kind.AUTH, thrown.kind());
    }

    @Test
    void longReasonsAreShortened() {
        String longMessage = "错".repeat(200);
        Scripted primary = new Scripted("gemini", failure(Kind.OVERLOADED, longMessage));
        Scripted backup = new Scripted("relay", failure(Kind.NETWORK, "无法连接模型服务：ConnectException"));

        ModelGateway.ModelUnavailableException thrown = assertThrows(ModelGateway.ModelUnavailableException.class,
                () -> new FallbackModelGateway(primary, backup).complete(REQUEST));

        assertEquals("主模型：" + "错".repeat(120) + "…；备用模型：无法连接模型服务：ConnectException", thrown.getMessage());
    }

    @Test
    void unavailablePrimaryGoesStraightToFallback() {
        Scripted backup = new Scripted("relay", "备");
        FallbackModelGateway gateway = new FallbackModelGateway(new UnavailableModelGateway("还没有配置模型密钥"), backup);

        assertTrue(gateway.available());
        assertEquals("relay", gateway.modelName());
        assertEquals("备", gateway.complete(REQUEST).text());
        assertEquals(1, backup.calls);
    }

    @Test
    void withoutUsableFallbackTheOriginalIsThrown() {
        ModelGateway.ModelUnavailableException original = failure(Kind.QUOTA, "配额用完");
        Scripted primary = new Scripted("gemini", original);
        FallbackModelGateway gateway = new FallbackModelGateway(primary, new UnavailableModelGateway("没有备用"));

        assertSame(original, assertThrows(ModelGateway.ModelUnavailableException.class, () -> gateway.complete(REQUEST)));
        assertNull(gateway.fallbackModelName());
    }

    @Test
    void bothUnavailableReportsPrimaryReason() {
        FallbackModelGateway gateway = new FallbackModelGateway(new UnavailableModelGateway("还没有配置模型密钥"), new UnavailableModelGateway("没有备用"));

        assertFalse(gateway.available());
        ModelGateway.ModelUnavailableException thrown = assertThrows(ModelGateway.ModelUnavailableException.class, () -> gateway.complete(REQUEST));
        assertEquals("还没有配置模型密钥", thrown.getMessage());
        assertEquals(Kind.NOT_CONFIGURED, thrown.kind());
    }

    @Test
    void namesReportPrimaryAndFallback() {
        FallbackModelGateway gateway = new FallbackModelGateway(new Scripted("gemini"), new Scripted("relay"));

        assertTrue(gateway.available());
        assertEquals("gemini", gateway.modelName());
        assertEquals("relay", gateway.fallbackModelName());
    }

    @Test
    void kindRules() {
        assertEquals(Kind.QUOTA, Kind.ofHttpStatus(429));
        assertEquals(Kind.OVERLOADED, Kind.ofHttpStatus(500));
        assertEquals(Kind.OVERLOADED, Kind.ofHttpStatus(503));
        assertEquals(Kind.OVERLOADED, Kind.ofHttpStatus(529));
        assertEquals(Kind.AUTH, Kind.ofHttpStatus(401));
        assertEquals(Kind.AUTH, Kind.ofHttpStatus(403));
        assertEquals(Kind.NOT_FOUND, Kind.ofHttpStatus(404));
        assertEquals(Kind.BAD_REQUEST, Kind.ofHttpStatus(400));
        assertEquals(Kind.BAD_REQUEST, Kind.ofHttpStatus(422));
        assertEquals(Kind.TIMEOUT, Kind.ofHttpStatus(408));
        assertEquals(Kind.OTHER, Kind.ofHttpStatus(409));
        assertEquals(Kind.OTHER, new ModelGateway.ModelUnavailableException("旧写法").kind());
        assertTrue(new ModelGateway.ModelUnavailableException("旧写法").fallbackAllowed());
    }
}
