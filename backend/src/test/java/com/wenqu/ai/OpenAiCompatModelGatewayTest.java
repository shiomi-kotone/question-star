package com.wenqu.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wenqu.core.ai.ModelGateway.Effort;
import com.wenqu.core.ai.ModelGateway.ModelRequest;
import com.wenqu.core.ai.ModelGateway.ModelResponse;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** AI-01：OpenAI 兼容适配器的请求体和响应解析，不走网络。 */
class OpenAiCompatModelGatewayTest {

    private final JsonMapper json = JsonMapper.builder().build();

    private static ModelRequest request(String feature, String schema, Effort effort, int maxTokens) {
        return new ModelRequest(feature, "v1", "系统提示", "用户消息", schema, effort, maxTokens);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> body(ModelRequest request, int headroom) {
        return json.readValue(OpenAiCompatModelGateway.requestBody(json, "gemini-test", request, headroom), Map.class);
    }

    @Test
    void bodyWithSchemaCarriesStrictJsonSchema() {
        String schema = "{\"type\":\"object\",\"required\":[\"a\"],\"properties\":{\"a\":{\"type\":\"string\"}}}";
        Map<String, Object> body = body(request("generate", schema, Effort.HIGH, 16000), 8000);

        assertEquals("gemini-test", body.get("model"));
        assertEquals(List.of(Map.of("role", "system", "content", "系统提示"), Map.of("role", "user", "content", "用户消息")), body.get("messages"));
        assertEquals(24000, body.get("max_tokens"));
        assertEquals("high", body.get("reasoning_effort"));
        Map<?, ?> format = (Map<?, ?>) body.get("response_format");
        assertEquals("json_schema", format.get("type"));
        Map<?, ?> jsonSchema = (Map<?, ?>) format.get("json_schema");
        assertEquals("generate", jsonSchema.get("name"));
        assertEquals(true, jsonSchema.get("strict"));
        assertEquals(Map.of("type", "object", "required", List.of("a"), "properties", Map.of("a", Map.of("type", "string"))), jsonSchema.get("schema"));
    }

    @Test
    void bodyWithoutSchemaHasNoResponseFormat() {
        Map<String, Object> body = body(request("chat", null, Effort.LOW, 1000), 0);

        assertFalse(body.containsKey("response_format"));
        assertEquals(1000, body.get("max_tokens"));
        assertEquals("low", body.get("reasoning_effort"));
    }

    @Test
    void effortMapsToLowerCase() {
        assertEquals("low", OpenAiCompatModelGateway.effort(Effort.LOW));
        assertEquals("medium", OpenAiCompatModelGateway.effort(Effort.MEDIUM));
        assertEquals("high", OpenAiCompatModelGateway.effort(Effort.HIGH));
    }

    @Test
    void schemaNameKeepsOnlySafeCharacters() {
        assertEquals("insights", OpenAiCompatModelGateway.schemaName("insights"));
        assertEquals("wording_review_1", OpenAiCompatModelGateway.schemaName("wording-review.1"));
        assertEquals("___", OpenAiCompatModelGateway.schemaName("生成题"));
        assertEquals("output", OpenAiCompatModelGateway.schemaName(""));
        assertEquals("output", OpenAiCompatModelGateway.schemaName(null));
        assertEquals(64, OpenAiCompatModelGateway.schemaName("x".repeat(100)).length());
    }

    @Test
    void endpointToleratesTrailingSlash() {
        assertEquals("https://h.example/v1beta/openai/chat/completions", OpenAiCompatModelGateway.endpoint("https://h.example/v1beta/openai").toString());
        assertEquals("https://h.example/v1beta/openai/chat/completions", OpenAiCompatModelGateway.endpoint("https://h.example/v1beta/openai/").toString());
        assertEquals("https://h.example/v1beta/openai/chat/completions", OpenAiCompatModelGateway.endpoint(" https://h.example/v1beta/openai// ").toString());
    }

    @Test
    void parsesNormalResponse() {
        String body = """
                {"model":"gemini-4-hydrogen","choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"{\\"a\\":\\"x\\"}"}}],
                 "usage":{"prompt_tokens":12,"completion_tokens":34,"total_tokens":46}}
                """;
        ModelResponse response = OpenAiCompatModelGateway.parseResponse(json, body, "fallback");

        assertEquals("{\"a\":\"x\"}", response.text());
        assertEquals("gemini-4-hydrogen", response.model());
        assertEquals(12, response.inputTokens());
        assertEquals(34, response.outputTokens());
    }

    @Test
    void missingModelAndUsageFallBack() {
        String body = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"好\"}}]}";
        ModelResponse response = OpenAiCompatModelGateway.parseResponse(json, body, "fallback");

        assertEquals("fallback", response.model());
        assertEquals(0, response.inputTokens());
        assertEquals(0, response.outputTokens());
    }

    @Test
    void lengthIsUnavailable() {
        String body = "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"{\\\"a\\\":\"}}]}";
        assertMessage("模型的回答超出了长度上限", body);
    }

    @Test
    void contentFilterIsRefusal() {
        String body = "{\"choices\":[{\"finish_reason\":\"content_filter\",\"message\":{\"content\":null}}]}";
        assertMessage("模型拒绝处理这个请求", body);
    }

    @Test
    void finishReasonsAreClassified() {
        String length = "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"{\\\"a\\\":\"}}]}";
        String filtered = "{\"choices\":[{\"finish_reason\":\"content_filter\",\"message\":{\"content\":null}}]}";
        String refusal = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":null,\"refusal\":\"我不能回答\"}}]}";

        assertEquals(ModelUnavailableException.Kind.TRUNCATED, kind(length));
        assertEquals(ModelUnavailableException.Kind.REFUSED, kind(filtered));
        assertEquals(ModelUnavailableException.Kind.REFUSED, kind(refusal));
        assertEquals(ModelUnavailableException.Kind.OTHER, kind("{\"choices\":[]}"));
        assertFalse(assertThrows(ModelUnavailableException.class, () -> OpenAiCompatModelGateway.parseResponse(json, length, "m")).fallbackAllowed());
    }

    @Test
    void nullRefusalIsIgnored() {
        String body = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"好\",\"refusal\":null}}]}";

        assertEquals("好", OpenAiCompatModelGateway.parseResponse(json, body, "m").text());
    }

    private ModelUnavailableException.Kind kind(String body) {
        return assertThrows(ModelUnavailableException.class, () -> OpenAiCompatModelGateway.parseResponse(json, body, "m")).kind();
    }

    @Test
    void emptyChoicesIsUnavailable() {
        assertMessage("模型服务没有返回结果", "{\"choices\":[]}");
        assertMessage("模型服务没有返回结果", "{\"error\":{\"message\":\"x\"}}");
    }

    @Test
    void emptyContentIsUnavailable() {
        assertMessage("模型返回了空内容", "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"  \"}}]}");
        assertMessage("模型返回了空内容", "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{}}]}");
    }

    @Test
    void nonJsonIsUnavailable() {
        assertMessage("模型服务的响应无法解析", "<html>502 Bad Gateway</html>");
        assertMessage("模型服务的响应无法解析", "[1,2]");
    }

    @Test
    void errorSnippetIsTruncatedAndMasksKey() {
        String snippet = OpenAiCompatModelGateway.errorSnippet("bad key sk-secret\n\n" + "x".repeat(500), "sk-secret");

        assertFalse(snippet.contains("sk-secret"));
        assertTrue(snippet.startsWith("bad key *** x"));
        assertTrue(snippet.length() <= 301);
        assertEquals("（响应体为空）", OpenAiCompatModelGateway.errorSnippet("", "k"));
    }

    private void assertMessage(String expected, String body) {
        ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> OpenAiCompatModelGateway.parseResponse(json, body, "m"));
        assertEquals(expected, e.getMessage());
    }
}
