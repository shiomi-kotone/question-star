package com.wenqu.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

/**
 * 可执行的分析计划（RES-06）。需要真实 MySQL。研究问卷的研究问题下写三项能执行的分析和一项写错的，发布、收答卷，
 * 再在第 2 版加一项分析：报告里前三项是预先计划，第 2 版加的标出发布前已有 8 份答卷。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class PlanIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private static Map<String, Object> item(String id, String code, String type, Map<String, Object> extra) {
        Map<String, Object> item = new LinkedHashMap<>(Map.of("id", id, "code", code, "type", type, "title", "题目" + code, "required", true));
        item.putAll(extra);
        return item;
    }

    private static Map<String, Object> definition(List<Map<String, Object>> analyses) {
        Map<String, Object> grade = Map.of("choices", List.of(Map.of("value", "1", "label", "大一"), Map.of("value", "2", "label", "大二")));
        return Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "计划分析测试", "kind", "research", "language", "zh-CN"),
                "settings", Map.of("anonymity", "anonymous"),
                "researchQuestions", List.of(Map.of("id", "rq1", "text", "年级和专注有关吗", "analysisPlan", "按年级比较专注", "analyses", analyses)),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        item("i0", "同意", "consent", Map.of()),
                        item("i1", "年级", "single_choice", Map.of("props", grade, "rq", List.of("rq1"))),
                        item("i2", "专注", "likert", Map.of("props", Map.of("levels", 5), "rq", List.of("rq1"))),
                        item("i3", "坚持", "likert", Map.of("props", Map.of("levels", 5), "rq", List.of("rq1"))),
                        item("i4", "感受", "short_text", Map.of("rq", List.of("rq1"), "required", false))))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void plannedAnalysesRunInTheReportAndShowWhenTheyWereWritten() throws Exception {
        List<Map<String, Object>> analyses = new ArrayList<>(List.of(
                Map.of("type", "crosstab", "row", "年级", "column", "专注"),
                Map.of("type", "compare", "group", "年级", "outcome", "专注"),
                Map.of("type", "correlation", "variables", List.of("专注", "坚持")),
                Map.of("type", "crosstab", "row", "年级", "column", "感受")));
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "计划分析测试", "kind", "research")).andExpect(status().isCreated())),
                "$.id")).longValue();
        String draft = text(send(get(API + "/surveys/" + id + "/draft"), null));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", JsonPath.<Integer>read(draft, "$.revision"), "definition", definition(analyses)))
                .andExpect(status().isOk());

        // 编辑时的可选变量：文本题不在分类变量里
        send(get(API + "/surveys/" + id + "/plan-variables"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoricals[*].code").value(org.hamcrest.Matchers.contains("年级", "专注", "坚持")))
                .andExpect(jsonPath("$.outcomes[*].code").value(org.hamcrest.Matchers.contains("专注", "坚持")));
        // 写错的那项编译时警告，不阻止发布
        send(post(API + "/surveys/" + id + "/check"), null)
                .andExpect(jsonPath("$.diagnostics[?(@.code == 'RES-06')].message").value(org.hamcrest.Matchers.contains(
                        org.hamcrest.Matchers.containsString("“感受”不是单值分类变量"))));
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());

        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        for (int i = 0; i < 8; i++) {
            String token = UUID.randomUUID().toString();
            send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
            Map<String, Object> answers = Map.of("同意", true, "年级", String.valueOf(i % 2 + 1), "专注", i % 5 + 1, "坚持", (i + 2) % 5 + 1);
            send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", answers, "durationMs", 600000)).andExpect(status().isOk());
        }

        // 收到答卷后在第 2 版加一项：按年级比较坚持
        analyses.add(Map.of("type", "compare", "group", "年级", "outcome", "坚持"));
        draft = text(send(get(API + "/surveys/" + id + "/draft"), null));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", JsonPath.<Integer>read(draft, "$.revision"), "definition", definition(analyses)))
                .andExpect(status().isOk());
        send(get(API + "/surveys/" + id + "/versions/published/diff/draft"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changes[?(@.kind == 'changed')].summary").value(org.hamcrest.Matchers.hasItem("研究问题的计划分析改了")));
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());

        String report = text(send(get(API + "/surveys/" + id + "/analysis/report"), null).andExpect(status().isOk()));
        List<Map<String, Object>> planned = JsonPath.read(report, "$.planned");
        assertThat(planned).extracting(entry -> entry.get("key"))
                .containsExactly("crosstab:年级:专注", "compare:年级:专注", "correlation:专注,坚持|auto", "crosstab:年级:感受", "compare:年级:坚持");
        assertThat(planned).extracting(entry -> entry.get("rq")).containsOnly("rq1");
        // 前三项在第 1 版就写下了，发布前没有答卷
        for (Map<String, Object> entry : planned.subList(0, 3)) {
            assertThat(entry.get("error")).isNull();
            assertThat(entry.get("result")).isNotNull();
            assertThat((Map<String, Object>) entry.get("origin")).containsEntry("declaredIn", 1).containsEntry("responsesBefore", 0).containsEntry("preregistered", true);
        }
        assertThat(JsonPath.<Integer>read(report, "$.planned[0].result.n")).isEqualTo(8);
        assertThat(JsonPath.<String>read(report, "$.planned[1].result.method")).isEqualTo("welch_t");
        assertThat(JsonPath.<String>read(report, "$.planned[1].label")).isEqualTo("组间比较：按题目年级比较题目专注");
        // 写错的一项不执行，写明原因
        assertThat(planned.get(3).get("result")).isNull();
        assertThat((String) planned.get(3).get("error")).contains("“感受”不是单值分类变量");
        // 第 2 版加的：发布前已有 8 份答卷，不是预先计划
        assertThat((Map<String, Object>) planned.get(4).get("origin")).containsEntry("declaredIn", 2).containsEntry("responsesBefore", 8)
                .containsEntry("preregistered", false);

        // 能执行的计划分析交给结论体检，页面再交给 AI 解读
        assertThat(JsonPath.<List<Object>>read(report, "$.plannedRequests.crosstabs")).hasSize(1);
        assertThat(JsonPath.<List<Object>>read(report, "$.plannedRequests.comparisons")).hasSize(2);
        assertThat(JsonPath.<List<String>>read(report, "$.plannedRequests.correlation.variables")).containsExactly("专注", "坚持");
        Map<String, Object> robustness = JsonPath.read(report, "$.robustness");
        assertThat(robustness).containsKeys("crosstab:年级:专注", "compare:年级:专注", "compare:年级:坚持", "correlation:专注~坚持");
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
