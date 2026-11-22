package com.wenqu.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.wenqu.core.ai.ModelGateway.Effort;
import com.wenqu.core.ai.ModelGateway.ModelRequest;
import com.wenqu.core.ai.ModelGateway.ModelResponse;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI-01：用 application-local.yml 里的真实配置，把 Prompts 里每个带 Schema 的提示词各发一次最小请求。
 * 会访问外网、消耗额度，默认跳过，设置 WENQU_AI_LIVE=1 才运行。只打印结果，不打印密钥。
 */
@EnabledIfEnvironmentVariable(named = "WENQU_AI_LIVE", matches = "1")
class OpenAiCompatLiveTest {

    private static final Path LOCAL_CONFIG = Path.of("config", "application-local.yml");

    private record Case(String feature, String version, String system, String user, String schema, Effort effort, int maxTokens) {
    }

    private final JsonMapper json = JsonMapper.builder().build();

    @SuppressWarnings("unchecked")
    private static Map<String, Object> aiConfig() throws IOException {
        try (Reader reader = Files.newBufferedReader(LOCAL_CONFIG, StandardCharsets.UTF_8)) {
            Map<String, Object> root = new Yaml().load(reader);
            return (Map<String, Object>) ((Map<String, Object>) root.get("wenqu")).get("ai");
        }
    }

    private static String text(Map<String, Object> config, String key, String fallback) {
        Object value = config.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    /** 和 AiService 用相同的功能名、effort 和 maxTokens，用户消息只放最小的材料。 */
    private static List<Case> cases() {
        return List.of(
                new Case("generate", Prompts.SURVEY_VERSION, Prompts.SURVEY_SYSTEM,
                        "研究目标：\n了解本科生每周使用图书馆的频率和主要用途，题目尽量少，3 到 5 题即可。\n\n问卷类型偏好：普通调查",
                        Prompts.SURVEY_SCHEMA, Effort.HIGH, 16000),
                new Case("review", Prompts.REVIEW_VERSION, Prompts.REVIEW_SYSTEM,
                        "待审阅的题目：\n[{\"code\":\"q1\",\"title\":\"你是否认为学校食堂的饭菜又贵又难吃？\",\"options\":[\"是\",\"否\"]}]",
                        Prompts.REVIEW_SCHEMA, Effort.MEDIUM, 8000),
                new Case("classify", Prompts.CLASSIFY_VERSION, Prompts.CLASSIFY_SYSTEM,
                        "框架的维度：\n[{\"id\":\"teaching\",\"name\":\"教学质量\"},{\"id\":\"workload\",\"name\":\"课业负担\"}]\n\n"
                                + "待归类的题目：\n[{\"code\":\"q1\",\"title\":\"老师讲解清楚易懂\"},{\"code\":\"q2\",\"title\":\"作业多到做不完\"}]",
                        Prompts.CLASSIFY_SCHEMA, Effort.LOW, 8000),
                new Case("insights", Prompts.INSIGHT_VERSION, Prompts.INSIGHT_SYSTEM,
                        "统计结果：\n{\"evidence\":[{\"id\":\"e1\",\"code\":\"满意度\",\"n\":42,\"mean\":3.8,\"sd\":0.9}],\"randomizedEvidence\":[],"
                                + "\"researchQuestions\":[{\"id\":\"rq1\",\"text\":\"学生对课程是否满意\"}]}",
                        Prompts.INSIGHT_SCHEMA, Effort.MEDIUM, 8000));
    }

    @Test
    void everySchemaPromptWorksAgainstTheRealService() throws IOException {
        Map<String, Object> config = aiConfig();
        assertEquals("openai", text(config, "provider", "anthropic"), "application-local.yml 的 wenqu.ai.provider 应为 openai");
        int headroom = Integer.parseInt(text(config, "reasoning-headroom-tokens", "8000"));
        OpenAiCompatModelGateway gateway = new OpenAiCompatModelGateway(text(config, "api-key", ""), text(config, "base-url", ""),
                text(config, "model", ""), Duration.ofSeconds(Integer.parseInt(text(config, "timeout-seconds", "180"))), headroom, json);

        List<String> failures = new ArrayList<>();
        for (Case item : cases()) {
            long started = System.currentTimeMillis();
            String outcome;
            try {
                ModelResponse response = gateway.complete(new ModelRequest(item.feature(), item.version(), item.system(), item.user(), item.schema(), item.effort(), item.maxTokens()));
                List<Error> errors = schema(item.schema()).validate(response.text(), InputFormat.JSON);
                outcome = errors.isEmpty() ? "成功" : "Schema 不符：" + errors;
                outcome += "，model=" + response.model() + "，输入 " + response.inputTokens() + " / 输出 " + response.outputTokens() + " token";
                if (!errors.isEmpty()) {
                    failures.add(item.feature());
                }
                System.out.println("[live] " + item.feature() + " 返回：" + response.text());
            } catch (ModelUnavailableException e) {
                outcome = "失败：" + e.getMessage();
                failures.add(item.feature());
            } catch (RuntimeException e) {
                outcome = "失败（返回的不是合法 JSON）：" + e.getClass().getSimpleName();
                failures.add(item.feature());
            }
            System.out.println("[live] " + item.feature() + "：" + outcome + "，耗时 " + (System.currentTimeMillis() - started) + " ms");
        }
        assertTrue(failures.isEmpty(), "失败的功能：" + failures);
    }

    private static Schema schema(String text) {
        return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(text, InputFormat.JSON);
    }
}
