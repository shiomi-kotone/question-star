package com.wenqu.ai;

import com.wenqu.core.ai.ModelGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 装饰器：给任意模型实现加上调用记录（AI-07）。redacted 列记下发送前遮掉了几处个人信息（AI-08）。记录失败不能影响业务，所以只写日志。
 * channel 区分主线路和备用线路（primary / fallback）：两条线路的模型名可能一样，只看 model 列分不出哪次花了钱。
 */
final class RecordingModelGateway implements ModelGateway {

    static final String PRIMARY = "primary";
    static final String FALLBACK = "fallback";

    private static final Logger log = LoggerFactory.getLogger(RecordingModelGateway.class);
    private static final String INSERT = """
            INSERT INTO ai_call (feature, prompt_version, model, channel, status, input_tokens, output_tokens, duration_ms, error, redacted)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final ModelGateway inner;
    private final JdbcTemplate jdbc;
    private final String channel;

    RecordingModelGateway(ModelGateway inner, JdbcTemplate jdbc, String channel) {
        this.inner = inner;
        this.jdbc = jdbc;
        this.channel = channel;
    }

    @Override
    public boolean available() {
        return inner.available();
    }

    @Override
    public String modelName() {
        return inner.modelName();
    }

    @Override
    public String fallbackModelName() {
        return inner.fallbackModelName();
    }

    @Override
    public ModelResponse complete(ModelRequest request) {
        long started = System.currentTimeMillis();
        try {
            ModelResponse response = inner.complete(request);
            record(request, response.model(), "ok", response.inputTokens(), response.outputTokens(), started, null);
            return response;
        } catch (ModelUnavailableException e) {
            record(request, inner.modelName(), "failed", null, null, started, e.getMessage());
            throw e;
        }
    }

    private void record(ModelRequest request, String model, String status, Long input, Long output, long started, String error) {
        try {
            String message = error != null && error.length() > 255 ? error.substring(0, 255) : error;
            jdbc.update(INSERT, request.feature(), request.promptVersion(), model, channel, status, input, output, System.currentTimeMillis() - started, message,
                    request.redactions());
        } catch (RuntimeException e) {
            log.warn("写入模型调用记录失败", e);
        }
    }
}
