package com.wenqu.ai;

import static com.wenqu.ai.IntegrationApi.API;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** NFR-09：AI 全关时 AI 接口都拒绝，核心流程照常运行。需要真实 MySQL。 */
@SpringBootTest(properties = "wenqu.ai.enabled=false")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class AiDisabledIntegrationTest {

    private static final Path SAMPLE = Path.of("..", "protocol", "samples", "survey-ai-study.json");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private IntegrationApi api;

    @BeforeEach
    void setUp() {
        api = new IntegrationApi(mvc, json);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sample() throws Exception {
        return json.readValue(Files.readString(SAMPLE, StandardCharsets.UTF_8), Map.class);
    }

    @Test
    void statusSaysDisabled() throws Exception {
        api.send(get(API + "/ai/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.model").value(nullValue()));
    }

    @Test
    void everyAiEndpointIsRefused() throws Exception {
        long id = api.published(sample());

        List<ResultActions> results = List.of(
                api.send(post(API + "/ai/surveys/generate"), Map.of("goal", "了解情况", "kind", "survey")),
                api.send(post(API + "/ai/surveys/" + id + "/review")),
                api.send(post(API + "/ai/surveys/" + id + "/classify"), Map.of("framework", "framework-seeq")),
                api.send(post(API + "/ai/surveys/" + id + "/insights"), Map.of()));

        for (ResultActions result : results) {
            result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AI_DISABLED"));
        }
    }

    @Test
    void coreFlowWorksWithoutAi() throws Exception {
        long id = api.draft(sample());
        api.send(post(API + "/surveys/" + id + "/check"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canPublish").value(true));
        api.send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("collecting"));

        String code = api.fillCode(id);
        api.send(get(API + "/public/f/" + code)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("open"));

        Map<String, Object> session = api.start(code);
        // 随机分组走到时才分配（LOG-15）：答完前两页后请服务端分配。
        String assigned = IntegrationApi.text(api.send(post(API + "/public/sessions/" + session.get("sessionId") + "/assign"),
                Map.of("answers", Map.of("知情同意", true, "年级", "3", "用过AI", true))).andExpect(status().isOk()));
        boolean groupA = "A".equals(com.jayway.jsonpath.JsonPath.read(assigned, "$.assignments.f_group"));
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("知情同意", true);
        answers.put("年级", "3");
        answers.put("用过AI", true);
        answers.put(groupA ? "场景感受A" : "场景感受B", 4);
        answers.put("使用场景", List.of("code"));
        answers.put("依赖度", Map.of("a", "4", "b", "2", "c", "3"));
        answers.put("注意力检验", "4");
        answers.put("推荐度", 9);
        api.submit(session, answers, List.of("b_consent", "b_profile", groupA ? "b_frame_a" : "b_frame_b", "b_usage", "b_end"));

        api.send(get(API + "/surveys/" + id + "/analysis/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(1))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].numeric.mean").value(hasItem(9.0)))
                .andExpect(jsonPath("$.results[?(@.code == '年级')].options[?(@.value == '3')].count").value(hasItem(1)));
        api.send(post(API + "/surveys/" + id + "/analysis/crosstab"), Map.of("row", "年级", "column", "用过AI"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(1));
        api.send(get(API + "/surveys/" + id + "/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(1));
    }
}
