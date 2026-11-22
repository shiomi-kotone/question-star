package com.wenqu.ai;

import com.wenqu.core.ai.ModelGateway;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 主模型失败时自动改用备用模型（AI-03）。主、备各自包一层 RecordingModelGateway，每次尝试都有记录。
 * 只有失败原因允许切换（Kind.fallbackAllowed）时才换：请求本身有问题、被拒答或超长截断，换模型也一样，原样抛出；
 * 调用方已经放弃（线程被中断）时也不换，备用模型是付费的，结果没人要就别调。
 *
 * <p>冷却：主模型因为可切换的原因失败后，接下来 {@link #DEFAULT_COOLDOWN} 内直接用备用模型，不再先等主模型。
 * 免费配额用完时 Google 要十几秒才返回 429，不开代理时连接会一直挂到超时，每次都先试一遍会让每个 AI 功能白等这么久。
 * 冷却期过后的第一次调用重新试主模型。
 */
final class FallbackModelGateway implements ModelGateway {

    static final Duration DEFAULT_COOLDOWN = Duration.ofMinutes(5);
    private static final Logger log = LoggerFactory.getLogger(FallbackModelGateway.class);
    private static final int MAX_REASON = 120;

    private final ModelGateway primary;
    private final ModelGateway fallback;
    private final Clock clock;
    private final Duration cooldown;
    /** 在这个时刻之前跳过主模型；null 表示主模型正常。 */
    private volatile Instant primaryPausedUntil;

    FallbackModelGateway(ModelGateway primary, ModelGateway fallback) {
        this(primary, fallback, Clock.systemUTC(), DEFAULT_COOLDOWN);
    }

    FallbackModelGateway(ModelGateway primary, ModelGateway fallback, Clock clock, Duration cooldown) {
        this.primary = primary;
        this.fallback = fallback;
        this.clock = clock;
        this.cooldown = cooldown;
    }

    @Override
    public boolean available() {
        return primary.available() || fallback.available();
    }

    @Override
    public String modelName() {
        return primary.available() ? primary.modelName() : fallback.modelName();
    }

    @Override
    public String fallbackModelName() {
        return fallback.available() ? fallback.modelName() : null;
    }

    @Override
    public ModelResponse complete(ModelRequest request) {
        if (!primary.available() && fallback.available()) {
            return fallback.complete(request.withoutFirstAttemptTimeout());
        }
        if (fallback.available() && primaryPaused()) {
            try {
                return fallback.complete(request.withoutFirstAttemptTimeout());
            } catch (ModelUnavailableException second) {
                throw new ModelUnavailableException(second.kind(), "主模型刚失败过，暂时跳过；备用模型：" + brief(second.getMessage()), second);
            }
        }
        try {
            ModelResponse response = primary.complete(request);
            primaryPausedUntil = null;
            return response;
        } catch (ModelUnavailableException first) {
            // 线程被中断说明调用方已经放弃（如访谈追问超时），不管哪个适配器把它归成了什么原因，都不再调备用模型。
            if (!first.fallbackAllowed() || !fallback.available() || Thread.currentThread().isInterrupted()) {
                throw first;
            }
            primaryPausedUntil = clock.instant().plus(cooldown);
            log.warn("主模型不可用（{}），改用备用模型 {}，{} 分钟内不再先试主模型", brief(first.getMessage()), fallback.modelName(), cooldown.toMinutes());
            try {
                return fallback.complete(request.withoutFirstAttemptTimeout());
            } catch (ModelUnavailableException second) {
                second.addSuppressed(first);
                throw new ModelUnavailableException(second.kind(), "主模型：" + brief(first.getMessage()) + "；备用模型：" + brief(second.getMessage()), second);
            }
        }
    }

    private boolean primaryPaused() {
        Instant until = primaryPausedUntil;
        return until != null && clock.instant().isBefore(until);
    }

    static String brief(String message) {
        String text = message == null ? "未知错误" : message.strip();
        return text.length() > MAX_REASON ? text.substring(0, MAX_REASON) + "…" : text;
    }
}
