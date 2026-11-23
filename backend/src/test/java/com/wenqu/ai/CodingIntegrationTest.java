package com.wenqu.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * 开放题编码（RSP-07、AI-15）。需要真实 MySQL，模型用 AiFlowIntegrationTest 的假网关。
 *
 * <p>一致性的期望值手算（3 条回答，编码 A = 节省时间，B = 担心）：
 * A：两边都选 2、都没选 1，po = 1，pe = (2/3)² + (1/3)² = 5/9，κ = 1.0；
 * B：两边都选 1、只有研究者选 1、都没选 1，po = 2/3，pe = (1/3)(2/3) + (2/3)(1/3) = 4/9，κ = (2/9)/(5/9) = 0.4；
 * 合计 a = 3、c = 1、d = 2，po = 5/6，pe = (3/6)(4/6) + (3/6)(2/6) = 0.5，κ = 0.667，一致率 83.3%。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(AiFlowIntegrationTest.FakeConfig.class)
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class CodingIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private AiFlowIntegrationTest.FakeGateway model;

    private IntegrationApi api;

    @BeforeEach
    void setUp() {
        api = new IntegrationApi(mvc, json);
        model.reset();
    }

    private static Map<String, Object> survey(String title) {
        return Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", title, "kind", "survey", "language", "zh-CN"),
                "settings", Map.of("anonymity", "anonymous", "aiEnabled", true),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        Map.of("id", "i1", "code", "满意", "type", "likert", "title", "总体满意吗", "required", true, "props", Map.of("levels", 5)),
                        Map.of("id", "i2", "code", "感受", "type", "multi_line_text", "title", "说说你用 AI 学习的感受")))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void codingWithAiSuggestionsAndAgreement() throws Exception {
        String title = "编码测试";
        long id = api.published(survey(title));
        String code = api.fillCode(id);
        for (String text : List.of("节省了很多时间", "担心自己变懒，电话 13812345678", "节省时间，但也担心抄袭", "")) {
            Map<String, Object> answers = new LinkedHashMap<>();
            answers.put("满意", 4);
            if (!text.isEmpty()) {
                answers.put("感受", text);
            }
            api.submit(api.start(code), answers, List.of("b1"));
        }
        String base = API + "/surveys/" + id + "/coding";
        // 没写文字的那份不算
        api.send(get(base)).andExpect(status().isOk()).andExpect(jsonPath("$[0].code").value("感受")).andExpect(jsonPath("$[0].answered").value(3));
        // 没有编码表时不能让 AI 归类
        api.send(post(API + "/ai/surveys/" + id + "/coding/感受/suggest")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CODING_NO_CODES"));

        // AI 建议编码表：重复和“其他”被去掉；发出去的回答里手机号已换成占位符
        model.script("coding-codebook", "{\"themes\": [{\"label\": \"节省时间\", \"description\": \"效率\"}, {\"label\": \"其他\", \"description\": \"\"},"
                + " {\"label\": \"担心\", \"description\": \"顾虑\"}, {\"label\": \"节省时间\", \"description\": \"重复\"}]}");
        api.send(post(API + "/ai/surveys/" + id + "/coding/感受/codebook"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.themes.length()").value(2))
                .andExpect(jsonPath("$.themes[0].label").value("节省时间"))
                .andExpect(jsonPath("$.themes[1].label").value("担心"));
        String sent = model.of("coding-codebook").get(0).user();
        assertThat(sent).contains("[手机号]").doesNotContain("13812345678");

        // 研究者采纳两条，重复添加 409
        long saving = ((Number) JsonPath.read(IntegrationApi.text(api.send(post(base + "/感受/codes"), Map.of("label", "节省时间", "source", "ai"))
                .andExpect(status().isCreated())), "$.id")).longValue();
        long worry = ((Number) JsonPath.read(IntegrationApi.text(api.send(post(base + "/感受/codes"), Map.of("label", "担心", "description", "顾虑", "source", "ai"))
                .andExpect(status().isCreated())), "$.id")).longValue();
        api.send(post(base + "/感受/codes"), Map.of("label", "节省时间")).andExpect(status().isConflict());

        // AI 归类：越界的编号、编码表里没有的标签丢掉
        model.script("coding-assign", "{\"assignments\": [{\"index\": 0, \"codes\": [\"节省时间\"]}, {\"index\": 1, \"codes\": [\"担心\", \"瞎编的\"]},"
                + " {\"index\": 2, \"codes\": [\"节省时间\"]}, {\"index\": 9, \"codes\": [\"担心\"]}]}");
        api.send(post(API + "/ai/surveys/" + id + "/coding/感受/suggest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(3))
                .andExpect(jsonPath("$.coded").value(3))
                .andExpect(jsonPath("$.remaining").value(0));

        // 研究者复核
        String view = IntegrationApi.text(api.send(get(base + "/感受")).andExpect(status().isOk()));
        List<Map<String, Object>> answers = JsonPath.read(view, "$.answers");
        Map<String, Long> responseOf = new HashMap<>();
        answers.forEach(answer -> responseOf.put(String.valueOf(answer.get("text")), ((Number) answer.get("responseId")).longValue()));
        assertThat(answers).allSatisfy(answer -> assertThat(answer).containsEntry("aiCoded", true).containsEntry("reviewed", false));
        api.send(put(base + "/感受/answers/" + responseOf.get("节省了很多时间")), Map.of("codeIds", List.of(saving))).andExpect(status().isNoContent());
        api.send(put(base + "/感受/answers/" + responseOf.get("担心自己变懒，电话 13812345678")), Map.of("codeIds", List.of(worry))).andExpect(status().isNoContent());
        api.send(put(base + "/感受/answers/" + responseOf.get("节省时间，但也担心抄袭")), Map.of("codeIds", List.of(saving, worry))).andExpect(status().isNoContent());
        api.send(put(base + "/感受/answers/" + responseOf.get("节省了很多时间")), Map.of("codeIds", List.of(999999L))).andExpect(status().isUnprocessableEntity());

        api.send(get(base + "/感受"))
                .andExpect(jsonPath("$.reviewed").value(3))
                .andExpect(jsonPath("$.aiCoded").value(3))
                .andExpect(jsonPath("$.codebook[0].human").value(2))
                .andExpect(jsonPath("$.codebook[0].ai").value(2))
                .andExpect(jsonPath("$.codebook[1].human").value(2))
                .andExpect(jsonPath("$.codebook[1].ai").value(1))
                .andExpect(jsonPath("$.agreement.answers").value(3))
                .andExpect(jsonPath("$.agreement.codes[0].kappa").value(1.0))
                .andExpect(jsonPath("$.agreement.codes[1].kappa").value(0.4))
                .andExpect(jsonPath("$.agreement.kappa").value(0.667))
                .andExpect(jsonPath("$.agreement.percent").value(83.3));

        // 频数只数研究者复核过的编码：3 条里两个编码各 2 条（66.7%）；报告里同样有这一份
        api.send(get(base))
                .andExpect(jsonPath("$[0].reviewed").value(3))
                .andExpect(jsonPath("$[0].uncoded").value(0))
                .andExpect(jsonPath("$[0].codes[0].label").value("节省时间"))
                .andExpect(jsonPath("$[0].codes[0].count").value(2))
                .andExpect(jsonPath("$[0].codes[0].percent").value(66.7))
                .andExpect(jsonPath("$[0].codes[1].count").value(2));
        api.send(get(API + "/surveys/" + id + "/analysis/report"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coding['感受'].reviewed").value(3))
                .andExpect(jsonPath("$.coding['感受'].codes[1].label").value("担心"));

        // 删掉编码，连带删掉它的编码记录
        api.send(delete(base + "/codes/" + worry)).andExpect(status().isNoContent());
        api.send(get(base + "/感受")).andExpect(jsonPath("$.codebook.length()").value(1));

        // 彻底删除问卷时编码一起删，不会被外键卡住
        api.send(post(API + "/surveys/" + id + "/end")).andExpect(status().isOk());
        api.send(delete(API + "/surveys/" + id)).andExpect(status().is2xxSuccessful());
        api.send(post(API + "/surveys/" + id + "/purge"), Map.of("confirmTitle", title)).andExpect(status().isOk());
    }
}
