package com.wenqu.analysis;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** 研究报告（RES-04、RPT-04）的接口。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ReportIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private static Map<String, Object> item(String id, String code, String type, Map<String, Object> extra) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", id);
        item.put("code", code);
        item.put("type", type);
        item.put("title", "题目" + code);
        item.putAll(extra);
        return item;
    }

    @Test
    void reportGroupsItemsByResearchQuestion() throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "报告接口测试", "kind", "survey"))
                .andExpect(status().isCreated())), "$.id")).longValue();
        Map<String, Object> grade = Map.of("choices", List.of(Map.of("value", "1", "label", "大一"), Map.of("value", "2", "label", "大二")));
        Map<String, Object> scenes = Map.of("choices", List.of(Map.of("value", "a", "label", "写作业"), Map.of("value", "b", "label", "查资料")));
        Map<String, Object> definition = Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "报告接口测试", "kind", "survey", "language", "zh-CN"),
                "researchQuestions", List.of(Map.of("id", "rq1", "text", "依赖程度和年级有关吗", "analysisPlan", "卡方检验：年级 × 依赖"),
                        Map.of("id", "rq2", "text", "用在哪些场景"), Map.of("id", "rq3", "text", "还没有题的问题")),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        item("i1", "年级", "single_choice", Map.of("props", grade, "tags", List.of("background"))),
                        item("i2", "依赖", "likert", Map.of("props", Map.of("levels", 5), "rq", List.of("rq1"), "whyAsked", "了解依赖程度")),
                        item("i3", "场景", "multiple_choice", Map.of("props", scenes, "rq", List.of("rq1", "rq2"))),
                        item("i4", "备注", "short_text", Map.of())))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        // 没发布：和分析页一样 409
        send(get(API + "/surveys/" + id + "/analysis/report"), null).andExpect(status().isConflict());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        for (int i = 0; i < 10; i++) {
            String token = UUID.randomUUID().toString();
            send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
            Map<String, Object> answers = Map.of("年级", String.valueOf(i % 2 + 1), "依赖", i % 5 + 1, "场景", i % 2 == 0 ? List.of("a") : List.of("a", "b"));
            send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", answers, "durationMs", 600000)).andExpect(status().isOk());
        }

        send(get(API + "/surveys/" + id + "/analysis/report"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(10))
                .andExpect(jsonPath("$.versions[0]").value(1))
                .andExpect(jsonPath("$.chapters.length()").value(2))
                .andExpect(jsonPath("$.chapters[0].id").value("rq1"))
                .andExpect(jsonPath("$.chapters[0].analysisPlan").value("卡方检验：年级 × 依赖"))
                .andExpect(jsonPath("$.chapters[0].items[0].code").value("依赖"))
                .andExpect(jsonPath("$.chapters[0].items[0].whyAsked").value("了解依赖程度"))
                .andExpect(jsonPath("$.chapters[0].items[0].originLabel").value("自编"))
                .andExpect(jsonPath("$.chapters[1].items[0].code").value("场景"))
                .andExpect(jsonPath("$.empty[0].id").value("rq3"))
                .andExpect(jsonPath("$.background[0].code").value("年级"))
                .andExpect(jsonPath("$.unlinked[0].code").value("备注"))
                .andExpect(jsonPath("$.provenance.self").value(4))
                // 统计结果和分析页同一份；结论体检的判定也带上（这批答卷没有可疑的，样本不足以体检）
                .andExpect(jsonPath("$.results['summary:依赖'].numeric.n").value(10))
                .andExpect(jsonPath("$.robustness['summary:依赖'].overall").value("insufficient"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
