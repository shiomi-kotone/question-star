package com.wenqu.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.core.RequestOptions;
import com.anthropic.core.Timeout;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicRetryableException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.wenqu.core.ai.ModelGateway;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException.Kind;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;

/** Claude 的适配器（AI-01）。结构化输出让模型只能返回约定的 JSON，后面的校验才有意义。 */
final class AnthropicModelGateway implements ModelGateway {

    private static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final AnthropicClient client;
    private final Duration timeout;
    private final Duration connectTimeout;
    private final String model;
    private final boolean refusalFallback;
    private final JsonMapper json;

    AnthropicModelGateway(String apiKey, String baseUrl, String model, Duration timeout, boolean refusalFallback, JsonMapper json) {
        this(apiKey, baseUrl, model, timeout, timeout, refusalFallback, json);
    }

    /** 读写超时不单独设时 SDK 沿用整体超时（Timeout.read() 回落到 request()），这里只把连接超时缩短。 */
    AnthropicModelGateway(String apiKey, String baseUrl, String model, Duration timeout, Duration connectTimeout, boolean refusalFallback, JsonMapper json) {
        Timeout timeouts = Timeout.builder().request(timeout).connect(connectTimeout).build();
        AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(timeouts).maxRetries(1);
        if (!baseUrl.isBlank()) {
            builder.baseUrl(baseUrl);
        }
        this.client = builder.build();
        this.timeout = timeout;
        this.connectTimeout = connectTimeout;
        this.model = model;
        this.refusalFallback = refusalFallback;
        this.json = json;
    }

    /** 这次请求的超时：整体超时取较短的一个，连接超时也不超过它。 */
    private Timeout attemptTimeouts(ModelRequest request) {
        Duration total = request.timeoutWithin(timeout);
        Duration connect = connectTimeout.compareTo(total) <= 0 ? connectTimeout : total;
        return Timeout.builder().request(total).connect(connect).build();
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public String modelName() {
        return model;
    }

    @Override
    public ModelResponse complete(ModelRequest request) {
        try {
            Message message = request.firstAttemptTimeout() == null
                    ? client.messages().create(params(request))
                    : client.messages().create(params(request), RequestOptions.builder().timeout(attemptTimeouts(request)).build());
            if (message.stopReason().filter(StopReason.REFUSAL::equals).isPresent()) {
                throw new ModelUnavailableException(Kind.REFUSED, "模型拒绝处理这个请求");
            }
            if (message.stopReason().filter(StopReason.MAX_TOKENS::equals).isPresent()) {
                throw new ModelUnavailableException(Kind.TRUNCATED, "模型的回答超出了长度上限");
            }
            String text = message.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(block -> block.text())
                    .collect(Collectors.joining());
            return new ModelResponse(text, message.model().asString(), message.usage().inputTokens(), message.usage().outputTokens());
        } catch (AnthropicException e) {
            throw new ModelUnavailableException(kindOf(e), "调用模型失败：" + e.getClass().getSimpleName(), e);
        }
    }

    /**
     * SDK 的异常：带状态码的都是 AnthropicServiceException 的子类（RateLimitException 429、OverloadedException 529 等），
     * 按状态码分类；AnthropicIoException 是网络层失败，原因是 InterruptedIOException（含 SocketTimeoutException）时算超时；
     * AnthropicRetryableException 是可重试的传输错误，算网络；其他（如响应解析失败）算 OTHER。
     */
    static Kind kindOf(AnthropicException e) {
        if (e instanceof AnthropicServiceException service) {
            return Kind.ofHttpStatus(service.statusCode());
        }
        if (e instanceof AnthropicIoException) {
            for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
                if (cause instanceof InterruptedIOException) {
                    return Kind.TIMEOUT;
                }
            }
            return Kind.NETWORK;
        }
        if (e instanceof AnthropicRetryableException) {
            return Kind.NETWORK;
        }
        return Kind.OTHER;
    }

    private MessageCreateParams params(ModelRequest request) {
        OutputConfig.Builder output = OutputConfig.builder().effort(effort(request.effort()));
        if (request.jsonSchema() != null) {
            output.format(JsonOutputFormat.builder().schema(schema(request.jsonSchema())).build());
        }
        MessageCreateParams.Builder builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens((long) request.maxTokens())
                .system(request.system())
                .addUserMessage(request.user())
                .outputConfig(output.build());
        if (refusalFallback) {
            builder.putAdditionalHeader("anthropic-beta", FALLBACK_BETA).putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        }
        return builder.build();
    }

    private JsonOutputFormat.Schema schema(String text) {
        JsonOutputFormat.Schema.Builder schema = JsonOutputFormat.Schema.builder();
        @SuppressWarnings("unchecked")
        Map<String, Object> tree = json.readValue(text, Map.class);
        tree.forEach((key, value) -> schema.putAdditionalProperty(key, JsonValue.from(value)));
        return schema.build();
    }

    private static OutputConfig.Effort effort(Effort effort) {
        return switch (effort) {
            case LOW -> OutputConfig.Effort.LOW;
            case MEDIUM -> OutputConfig.Effort.MEDIUM;
            case HIGH -> OutputConfig.Effort.HIGH;
        };
    }
}
