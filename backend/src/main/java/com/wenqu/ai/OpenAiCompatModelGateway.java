package com.wenqu.ai;

import com.wenqu.core.ai.ModelGateway;
import java.io.IOException;
import java.net.URI;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException.Kind;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * OpenAI 兼容接口的适配器（AI-01），用于 Gemini 等提供 /chat/completions 的服务。
 * 用 JDK 自带的 HttpClient，不引入新的依赖。构造请求体和解析响应体是静态方法，和网络调用分开测。
 * 错误一律转成 ModelUnavailableException，消息和日志里不出现密钥。
 */
final class OpenAiCompatModelGateway implements ModelGateway {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatModelGateway.class);
    private static final int MAX_ERROR_BODY = 300;
    private static final int MAX_SCHEMA_NAME = 64;
    private static final Duration DEFAULT_RETRY_DELAY = Duration.ofSeconds(2);
    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient http;
    private final URI endpoint;
    private final String apiKey;
    private final String model;
    private final Duration timeout;
    private final int reasoningHeadroom;
    private final Duration retryDelay;
    private final JsonMapper json;

    OpenAiCompatModelGateway(String apiKey, String baseUrl, String model, Duration timeout, int reasoningHeadroom, JsonMapper json) {
        this(apiKey, baseUrl, model, timeout, shorter(timeout, DEFAULT_CONNECT_TIMEOUT), reasoningHeadroom, DEFAULT_RETRY_DELAY, json);
    }

    /**
     * connectTimeout 单独设：不开代理时连 Google 会一直卡在建立连接，
     * 若等于整体超时，切到备用模型前要白等好几分钟。
     */
    OpenAiCompatModelGateway(String apiKey, String baseUrl, String model, Duration timeout, Duration connectTimeout, int reasoningHeadroom, JsonMapper json) {
        this(apiKey, baseUrl, model, timeout, connectTimeout, reasoningHeadroom, DEFAULT_RETRY_DELAY, json);
    }

    /** retryDelay 单独开放给测试，免得测试真等两秒。 */
    OpenAiCompatModelGateway(String apiKey, String baseUrl, String model, Duration timeout, int reasoningHeadroom, Duration retryDelay, JsonMapper json) {
        this(apiKey, baseUrl, model, timeout, timeout, reasoningHeadroom, retryDelay, json);
    }

    OpenAiCompatModelGateway(String apiKey, String baseUrl, String model, Duration timeout, Duration connectTimeout, int reasoningHeadroom, Duration retryDelay,
            JsonMapper json) {
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        this.endpoint = endpoint(baseUrl);
        this.apiKey = apiKey;
        this.model = model;
        this.timeout = timeout;
        this.reasoningHeadroom = reasoningHeadroom;
        this.retryDelay = retryDelay;
        this.json = json;
    }

    /** 给测试核对配置有没有传到 HttpClient。 */
    Duration connectTimeout() {
        return http.connectTimeout().orElse(null);
    }

    private static Duration shorter(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    /** base-url 末尾有没有斜杠都拼成同一个地址。 */
    static URI endpoint(String baseUrl) {
        String base = baseUrl.strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return URI.create(base + "/chat/completions");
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
        String body = requestBody(json, model, request, reasoningHeadroom);
        HttpResponse<String> response = send(body, request.timeoutWithin(timeout));
        return parseResponse(json, response.body(), model);
    }

    /**
     * 5xx 短暂等待后重试一次，其他错误直接失败。429 是配额用完，几秒内不会恢复，不重试，直接交给备用模型。
     * 失败按状态码分类（Kind.ofHttpStatus），决定能不能切到备用模型。
     */
    private HttpResponse<String> send(String body, Duration requestTimeout) {
        HttpRequest httpRequest = HttpRequest.newBuilder(endpoint)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        for (int attempt = 1; ; attempt++) {
            HttpResponse<String> response = exchange(httpRequest);
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return response;
            }
            if (attempt == 1 && status >= 500) {
                log.warn("模型服务返回 HTTP {}，稍后重试一次", status);
                pause();
                continue;
            }
            throw new ModelUnavailableException(Kind.ofHttpStatus(status), "模型服务返回 HTTP " + status + "：" + errorSnippet(response.body(), apiKey));
        }
    }

    private HttpResponse<String> exchange(HttpRequest httpRequest) {
        try {
            return http.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpConnectTimeoutException e) {
            throw new ModelUnavailableException(Kind.TIMEOUT, "连接模型服务超时", e);
        } catch (HttpTimeoutException e) {
            throw new ModelUnavailableException(Kind.TIMEOUT, "调用模型超时", e);
        } catch (IOException e) {
            // 异常消息可能带地址等细节，只保留类型名
            throw new ModelUnavailableException(Kind.NETWORK, "无法连接模型服务：" + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelUnavailableException(Kind.CANCELLED, "调用模型被中断", e);
        }
    }

    private void pause() {
        try {
            Thread.sleep(retryDelay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelUnavailableException(Kind.CANCELLED, "调用模型被中断", e);
        }
    }

    /** 错误响应体压成一行、截断，并抹掉万一被回显的密钥。 */
    static String errorSnippet(String body, String apiKey) {
        String text = body == null ? "" : body.replaceAll("\\s+", " ").strip();
        if (apiKey != null && !apiKey.isBlank()) {
            text = text.replace(apiKey, "***");
        }
        if (text.isEmpty()) {
            return "（响应体为空）";
        }
        return text.length() > MAX_ERROR_BODY ? text.substring(0, MAX_ERROR_BODY) + "…" : text;
    }

    /**
     * 构造请求体。Gemini 的思考 token 也算在 max_tokens 里，所以在调用方给的额度上加 headroom，
     * 否则思考一多，正文还没写完就被截断（finish_reason=length）。
     */
    static String requestBody(JsonMapper json, String model, ModelRequest request, int headroom) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(message("system", request.system()), message("user", request.user())));
        body.put("max_tokens", request.maxTokens() + headroom);
        body.put("reasoning_effort", effort(request.effort()));
        if (request.jsonSchema() != null) {
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("name", schemaName(request.feature()));
            schema.put("strict", true);
            schema.put("schema", readObject(json, request.jsonSchema()));
            body.put("response_format", Map.of("type", "json_schema", "json_schema", schema));
        }
        return json.writeValueAsString(body);
    }

    private static Map<String, Object> message(String role, String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", role);
        message.put("content", content);
        return message;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readObject(JsonMapper json, String text) {
        return json.readValue(text, LinkedHashMap.class);
    }

    /** OpenAI 要求 name 只含字母、数字、下划线和连字符，这里更严格，只留下划线。 */
    static String schemaName(String feature) {
        String name = feature == null ? "" : feature.replaceAll("[^a-zA-Z0-9_]", "_");
        if (name.isEmpty()) {
            return "output";
        }
        return name.length() > MAX_SCHEMA_NAME ? name.substring(0, MAX_SCHEMA_NAME) : name;
    }

    static String effort(Effort effort) {
        return switch (effort) {
            case LOW -> "low";
            case MEDIUM -> "medium";
            case HIGH -> "high";
        };
    }

    /** 解析 choices[0]。被截断、被拒绝或内容为空都算不可用，调用方据此降级。 */
    static ModelResponse parseResponse(JsonMapper json, String body, String fallbackModel) {
        Map<String, Object> tree;
        try {
            tree = readObject(json, body);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new ModelUnavailableException("模型服务的响应无法解析", e);
        }
        if (tree == null || !(tree.get("choices") instanceof List<?> choices) || choices.isEmpty() || !(choices.get(0) instanceof Map<?, ?> choice)) {
            throw new ModelUnavailableException("模型服务没有返回结果");
        }
        Object finish = choice.get("finish_reason");
        if ("length".equals(finish)) {
            throw new ModelUnavailableException(Kind.TRUNCATED, "模型的回答超出了长度上限");
        }
        if ("content_filter".equals(finish)) {
            throw new ModelUnavailableException(Kind.REFUSED, "模型拒绝处理这个请求");
        }
        if (choice.get("message") instanceof Map<?, ?> refusal && refusal.get("refusal") instanceof String reason && !reason.isBlank()) {
            throw new ModelUnavailableException(Kind.REFUSED, "模型拒绝处理这个请求");
        }
        Object content = choice.get("message") instanceof Map<?, ?> message ? message.get("content") : null;
        if (!(content instanceof String text) || text.isBlank()) {
            throw new ModelUnavailableException("模型返回了空内容");
        }
        String model = tree.get("model") instanceof String name && !name.isBlank() ? name : fallbackModel;
        Map<?, ?> usage = tree.get("usage") instanceof Map<?, ?> map ? map : Map.of();
        return new ModelResponse(text, model, count(usage.get("prompt_tokens")), count(usage.get("completion_tokens")));
    }

    private static long count(Object value) {
        return value instanceof Number number ? number.longValue() : 0;
    }
}
