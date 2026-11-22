package com.wenqu.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wenqu.core.ai.ModelGateway;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** AI-01、AI-03：wenqu.ai.provider 和 wenqu.ai.fallback 的各个装配分支。只构造对象，不发请求。 */
class AiConfigTest {

    private static final String GEMINI = "https://generativelanguage.googleapis.com/v1beta/openai";
    private static final String RELAY = "https://relay.example.com/v1";
    private final JsonMapper json = JsonMapper.builder().build();

    private static AiConfig.Settings settings(boolean enabled, String provider, String key, String envKey, String baseUrl, String model) {
        return new AiConfig.Settings(enabled, provider, key, envKey, baseUrl, model, Duration.ofSeconds(30), Duration.ofSeconds(7), 8000);
    }

    private ModelGateway select(boolean enabled, String provider, String key, String envKey, String baseUrl, String model) {
        return AiConfig.select(settings(enabled, provider, key, envKey, baseUrl, model), json);
    }

    /** 主模型是 Gemini，环境变量里有 Claude 的密钥。 */
    private ModelGateway fallback(String provider, String key, String baseUrl, String model) {
        return AiConfig.selectFallback(settings(true, "openai", "k", "claude-env-key", GEMINI, "gemini-4-hydrogen"),
                new AiConfig.FallbackSettings(provider, key, baseUrl, model), json);
    }

    private static String reason(ModelGateway gateway) {
        return assertInstanceOf(UnavailableModelGateway.class, gateway).reason();
    }

    @Test
    void defaultProviderIsAnthropicWithDefaultModel() {
        ModelGateway gateway = select(true, "", "k", "", "", "");

        assertInstanceOf(AnthropicModelGateway.class, gateway);
        assertEquals(AiConfig.DEFAULT_ANTHROPIC_MODEL, gateway.modelName());
        assertEquals("claude-x", select(true, "anthropic", "k", "", "", "claude-x").modelName());
    }

    @Test
    void anthropicFallsBackToEnvironmentKey() {
        assertInstanceOf(AnthropicModelGateway.class, select(true, "anthropic", "", "env-key", "", ""));
    }

    @Test
    void disabledAndMissingKeyKeepExistingReasons() {
        assertEquals("AI 功能已关闭", reason(select(false, "openai", "k", "", GEMINI, "m")));
        assertEquals("还没有配置模型密钥", reason(select(true, "anthropic", "", "", "", "")));
        assertEquals("还没有配置模型密钥", reason(select(true, "openai", " ", "", GEMINI, "m")));
    }

    @Test
    void openaiNeverUsesAnthropicEnvironmentKey() {
        assertEquals("还没有配置模型密钥", reason(select(true, "openai", "", "env-key", GEMINI, "m")));
    }

    @Test
    void openaiRequiresBaseUrlAndModel() {
        ModelGateway gateway = select(true, "OpenAI", "k", "", GEMINI, "gemini-4-hydrogen");
        assertInstanceOf(OpenAiCompatModelGateway.class, gateway);
        assertTrue(gateway.available());
        assertEquals("gemini-4-hydrogen", gateway.modelName());

        assertTrue(reason(select(true, "openai", "k", "", "", "m")).contains("wenqu.ai.base-url"));
        assertTrue(reason(select(true, "openai", "k", "", GEMINI, "")).contains("wenqu.ai.model"));
    }

    @Test
    void unknownProviderIsUnavailable() {
        ModelGateway gateway = select(true, "gemini", "k", "", GEMINI, "m");

        assertFalse(gateway.available());
        assertTrue(reason(gateway).contains("gemini"));
    }

    @Test
    void connectTimeoutReachesTheHttpClient() {
        OpenAiCompatModelGateway gateway = assertInstanceOf(OpenAiCompatModelGateway.class, select(true, "openai", "k", "", GEMINI, "m"));

        assertEquals(Duration.ofSeconds(7), gateway.connectTimeout());
    }

    // ---------- 备用模型 ----------

    @Test
    void completeFallbackIsBuilt() {
        ModelGateway gateway = fallback("openai", "relay-key", RELAY, "gemini-4-hydrogen");

        OpenAiCompatModelGateway openai = assertInstanceOf(OpenAiCompatModelGateway.class, gateway);
        assertEquals("gemini-4-hydrogen", openai.modelName());
        // 超时沿用主配置。
        assertEquals(Duration.ofSeconds(7), openai.connectTimeout());
    }

    @Test
    void emptyFallbackMeansNone() {
        assertNull(fallback("", "", "", ""));
        assertNull(fallback(" ", null, "  ", null));
        assertNull(AiConfig.selectFallback(settings(true, "openai", "k", "", GEMINI, "m"), null, json));
    }

    @Test
    void disabledAiHasNoFallback() {
        assertNull(AiConfig.selectFallback(settings(false, "openai", "k", "", GEMINI, "m"),
                new AiConfig.FallbackSettings("openai", "relay-key", RELAY, "m"), json));
    }

    @Test
    void incompleteFallbackSaysWhatIsMissing() {
        assertEquals("必须配置 wenqu.ai.fallback.api-key", reason(fallback("openai", "", RELAY, "m")));
        assertEquals("provider 为 openai 时必须配置 wenqu.ai.fallback.base-url", reason(fallback("openai", "relay-key", "", "m")));
        assertEquals("provider 为 openai 时必须配置 wenqu.ai.fallback.model", reason(fallback("openai", "relay-key", RELAY, "")));
        assertEquals("provider 为 openai 时必须配置 wenqu.ai.fallback.base-url 和 wenqu.ai.fallback.model", reason(fallback("openai", "relay-key", "", "")));
        assertEquals("不支持的模型服务 wenqu.ai.fallback.provider：gemini，可选 anthropic 或 openai", reason(fallback("gemini", "relay-key", RELAY, "m")));
    }

    @Test
    void fallbackNeverUsesAnthropicEnvironmentKey() {
        // 主模型那边有 ANTHROPIC_API_KEY，备用只填了 provider 和地址，不能拿环境变量的密钥去请求备用地址。
        assertEquals("必须配置 wenqu.ai.fallback.api-key", reason(fallback("anthropic", "", RELAY, "")));
        assertEquals("必须配置 wenqu.ai.fallback.api-key", reason(fallback("", "", RELAY, "claude-x")));
        assertInstanceOf(AnthropicModelGateway.class, fallback("anthropic", "relay-key", RELAY, ""));
    }

    @Test
    void describeShowsOnlyModelProviderAndHost() {
        ModelGateway gateway = select(true, "openai", "secret-key", "", "https://relay.example.com/v1/secret-path?token=abc", "gemini-4-hydrogen");

        String text = AiConfig.describe(gateway, "openai", "https://relay.example.com/v1/secret-path?token=abc");

        assertEquals("gemini-4-hydrogen（openai，relay.example.com）", text);
        assertEquals("claude-opus-5-5（anthropic，官方地址）", AiConfig.describe(select(true, "", "k", "", "", ""), "", ""));
        assertEquals("不可用（还没有配置模型密钥）", AiConfig.describe(select(true, "openai", "", "", GEMINI, "m"), "openai", GEMINI));
        assertEquals("地址无法解析", AiConfig.host("not a url"));
    }
}
