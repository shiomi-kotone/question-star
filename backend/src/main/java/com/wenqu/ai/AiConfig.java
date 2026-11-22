package com.wenqu.ai;

import com.wenqu.core.ai.ModelGateway;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * 模型配置写在 application-local.yml 的 wenqu.ai 下，密钥不进仓库。provider 选择适配器：
 *
 * <pre>
 * # Claude（默认）。直连官方时 base-url 留空；model 不填时用 claude-opus-5-5。
 * wenqu:
 *   ai:
 *     provider: anthropic
 *     api-key: "在这里填写密钥"
 *     base-url: ""
 *     model: claude-opus-5-5
 *
 * # OpenAI 兼容接口，例如 Gemini。base-url 和 model 都必须填写，没有默认值。
 * # fallback 是可选的备用模型，主模型限流、繁忙、连不上时自动改用，写法和主模型相同。
 * wenqu:
 *   ai:
 *     provider: openai
 *     api-key: "在这里填写密钥"
 *     base-url: "https://generativelanguage.googleapis.com/v1beta/openai"
 *     model: "gemini-4-hydrogen"
 *     timeout-seconds: 180              # 一次调用的整体超时
 *     connect-timeout-seconds: 10       # 建立连接的超时，连不上时尽快切到备用
 *     reasoning-headroom-tokens: 8000   # 思考 token 也占 max_tokens，额外留出的余量
 *     interview-timeout-seconds: 40     # 访谈追问（AI-11）的总时限，填写者在等，超过就不追问
 *     interview-first-attempt-seconds: 12  # 访谈追问时首选模型的时限，剩下的时间留给备用模型
 *     fallback:
 *       provider: openai
 *       api-key: "在这里填写备用线路的密钥"
 *       base-url: "https://中转服务地址/v1"
 *       model: "gemini-4-hydrogen"
 * </pre>
 *
 * Claude 通过中转服务访问时填 base-url。中转服务通常不转发 beta 请求头，所以这时不启用服务端的拒答回退。
 * 环境变量 ANTHROPIC_API_KEY 只在主模型的 provider 为 anthropic 时作为密钥的后备，免得把 Claude 的密钥发给别家；备用模型从不使用它。
 * 主模型配置不完整时用 UnavailableModelGateway，并说明缺了什么，其他功能不受影响（AI-03）。
 * fallback 一项都没填就没有备用；填了但不完整时启动日志说明缺什么，不启用备用。超时和 headroom 沿用主配置。
 */
@Configuration
public class AiConfig {

    static final String DEFAULT_ANTHROPIC_MODEL = "claude-opus-5-5";
    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    @Bean
    ModelGateway modelGateway(
            @Value("${wenqu.ai.enabled:true}") boolean enabled,
            @Value("${wenqu.ai.provider:anthropic}") String provider,
            @Value("${wenqu.ai.api-key:}") String apiKey,
            @Value("${ANTHROPIC_API_KEY:}") String anthropicEnvKey,
            @Value("${wenqu.ai.base-url:}") String baseUrl,
            @Value("${wenqu.ai.model:}") String model,
            @Value("${wenqu.ai.timeout-seconds:180}") int timeoutSeconds,
            @Value("${wenqu.ai.connect-timeout-seconds:10}") int connectTimeoutSeconds,
            @Value("${wenqu.ai.reasoning-headroom-tokens:8000}") int reasoningHeadroom,
            @Value("${wenqu.ai.fallback.provider:}") String fallbackProvider,
            @Value("${wenqu.ai.fallback.api-key:}") String fallbackApiKey,
            @Value("${wenqu.ai.fallback.base-url:}") String fallbackBaseUrl,
            @Value("${wenqu.ai.fallback.model:}") String fallbackModel,
            JsonMapper json,
            JdbcTemplate jdbc) {
        Settings settings = new Settings(enabled, provider, apiKey, anthropicEnvKey, baseUrl, model, Duration.ofSeconds(timeoutSeconds),
                Duration.ofSeconds(connectTimeoutSeconds), reasoningHeadroom);
        FallbackSettings fallbackSettings = new FallbackSettings(fallbackProvider, fallbackApiKey, fallbackBaseUrl, fallbackModel);
        ModelGateway primary = select(settings, json);
        if (primary instanceof UnavailableModelGateway unavailable) {
            log.warn("AI 不可用：{}", unavailable.reason());
        }
        ModelGateway fallback = selectFallback(settings, fallbackSettings, json);
        if (fallback instanceof UnavailableModelGateway incomplete) {
            log.warn("备用模型配置不完整，不启用备用：{}", incomplete.reason());
            fallback = null;
        }
        log.info("AI 主模型：{}；备用模型：{}", describe(primary, settings.provider(), settings.baseUrl()),
                fallback == null ? "无" : describe(fallback, fallbackSettings.provider(), fallbackSettings.baseUrl()));
        ModelGateway recordedPrimary = new RecordingModelGateway(primary, jdbc, RecordingModelGateway.PRIMARY);
        if (fallback == null) {
            return recordedPrimary;
        }
        return new FallbackModelGateway(recordedPrimary, new RecordingModelGateway(fallback, jdbc, RecordingModelGateway.FALLBACK));
    }

    /** connectTimeout 是建立连接的超时，timeout 是一次调用的整体超时。 */
    record Settings(boolean enabled, String provider, String apiKey, String anthropicEnvKey, String baseUrl, String model, Duration timeout,
            Duration connectTimeout, int reasoningHeadroom) {
    }

    record FallbackSettings(String provider, String apiKey, String baseUrl, String model) {
        boolean empty() {
            return blankToEmpty(provider).isEmpty() && blankToEmpty(apiKey).isEmpty() && blankToEmpty(baseUrl).isEmpty() && blankToEmpty(model).isEmpty();
        }
    }

    /** 按配置选择适配器，不碰数据库，方便单测各个分支。 */
    static ModelGateway select(Settings settings, JsonMapper json) {
        if (!settings.enabled()) {
            return new UnavailableModelGateway("AI 功能已关闭");
        }
        return select(settings, blankToEmpty(settings.anthropicEnvKey()), "wenqu.ai", json);
    }

    /**
     * 备用模型。fallback 一项都没填或 AI 已关闭时返回 null；填了但不完整时返回 UnavailableModelGateway，原因写缺了什么。
     * 复用主模型的选择逻辑，但不把环境变量 ANTHROPIC_API_KEY 当作备用的密钥。
     */
    static ModelGateway selectFallback(Settings primary, FallbackSettings fallback, JsonMapper json) {
        if (!primary.enabled() || fallback == null || fallback.empty()) {
            return null;
        }
        Settings settings = new Settings(true, fallback.provider(), fallback.apiKey(), "", fallback.baseUrl(), fallback.model(), primary.timeout(),
                primary.connectTimeout(), primary.reasoningHeadroom());
        return select(settings, "", "wenqu.ai.fallback", json);
    }

    private static ModelGateway select(Settings settings, String envKey, String prefix, JsonMapper json) {
        String provider = blankToEmpty(settings.provider()).toLowerCase(Locale.ROOT);
        String baseUrl = blankToEmpty(settings.baseUrl());
        String model = blankToEmpty(settings.model());
        String apiKey = blankToEmpty(settings.apiKey());
        Duration connectTimeout = settings.connectTimeout() == null ? settings.timeout() : settings.connectTimeout();
        String missingKey = "wenqu.ai".equals(prefix) ? "还没有配置模型密钥" : "必须配置 " + prefix + ".api-key";
        return switch (provider) {
            case "", "anthropic" -> {
                String key = apiKey.isEmpty() ? envKey : apiKey;
                if (key.isEmpty()) {
                    yield new UnavailableModelGateway(missingKey);
                }
                yield new AnthropicModelGateway(key, baseUrl, model.isEmpty() ? DEFAULT_ANTHROPIC_MODEL : model, settings.timeout(), connectTimeout,
                        baseUrl.isEmpty(), json);
            }
            case "openai" -> {
                List<String> missing = new ArrayList<>();
                if (apiKey.isEmpty()) {
                    yield new UnavailableModelGateway(missingKey);
                }
                if (baseUrl.isEmpty()) {
                    missing.add(prefix + ".base-url");
                }
                if (model.isEmpty()) {
                    missing.add(prefix + ".model");
                }
                if (!missing.isEmpty()) {
                    yield new UnavailableModelGateway("provider 为 openai 时必须配置 " + String.join(" 和 ", missing));
                }
                yield new OpenAiCompatModelGateway(apiKey, baseUrl, model, settings.timeout(), connectTimeout, settings.reasoningHeadroom(), json);
            }
            default -> new UnavailableModelGateway("不支持的模型服务 " + prefix + ".provider：" + provider + "，可选 anthropic 或 openai");
        };
    }

    /** 启动日志里的一句描述：模型名、服务类型和主机名，不含密钥和地址的路径。 */
    static String describe(ModelGateway gateway, String provider, String baseUrl) {
        if (gateway instanceof UnavailableModelGateway unavailable) {
            return "不可用（" + unavailable.reason() + "）";
        }
        String kind = blankToEmpty(provider).isEmpty() ? "anthropic" : blankToEmpty(provider).toLowerCase(Locale.ROOT);
        return gateway.modelName() + "（" + kind + "，" + host(baseUrl) + "）";
    }

    static String host(String baseUrl) {
        String url = blankToEmpty(baseUrl);
        if (url.isEmpty()) {
            return "官方地址";
        }
        try {
            String host = URI.create(url).getHost();
            return host == null ? "地址无法解析" : host;
        } catch (IllegalArgumentException e) {
            return "地址无法解析";
        }
    }

    private static String blankToEmpty(String value) {
        return value == null ? "" : value.strip();
    }
}
