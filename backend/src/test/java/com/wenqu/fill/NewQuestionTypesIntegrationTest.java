package com.wenqu.fill;

import static org.assertj.core.api.Assertions.assertThat;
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

/** 新题型：滑块（QT-17）、矩阵多选（QT-15）、多项填空（QT-16）、排序（QT-18）从发布、提交、统计到导出。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class NewQuestionTypesIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private static Map<String, Object> item(String id, String code, String type, Map<String, Object> props) {
        return new LinkedHashMap<>(Map.of("id", id, "code", code, "type", type, "title", "题目" + code, "required", true, "props", props));
    }

    private static Map<String, Object> definition() {
        List<Map<String, Object>> two = List.of(Map.of("value", "1", "label", "查资料"), Map.of("value", "2", "label", "改错"));
        return Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "新题型测试", "kind", "survey", "language", "zh-CN"),
                "settings", Map.of("anonymity", "anonymous"),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        item("i1", "专注度", "slider", Map.of("min", 0, "max", 10, "step", 0.5)),
                        item("i2", "用途", "matrix_multiple", Map.of("rows", List.of(Map.of("value", "w", "label", "写作"), Map.of("value", "c", "label", "编程")),
                                "columns", two)),
                        item("i3", "信息", "multi_blank", Map.of("rows", List.of(Map.of("value", "city", "label", "城市"), Map.of("value", "school", "label", "学校")))),
                        item("i4", "看重", "ranking", Map.of("choices", List.of(Map.of("value", "x", "label", "速度"), Map.of("value", "y", "label", "准确"),
                                Map.of("value", "z", "label", "价格"))))))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
    }

    @Test
    void newTypesFlowThroughSubmitStatisticsAndExport() throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "新题型测试", "kind", "survey")).andExpect(status().isCreated())), "$.id"))
                .longValue();
        String draft = text(send(get(API + "/surveys/" + id + "/draft"), null));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", JsonPath.<Integer>read(draft, "$.revision"), "definition", definition())).andExpect(status().isOk());
        // 编译没有错误；空跑能生成这些题型的答案
        send(post(API + "/surveys/" + id + "/check"), null).andExpect(jsonPath("$.diagnostics[?(@.severity == 'error')]").isEmpty());
        send(post(API + "/surveys/" + id + "/dry-run").param("count", "20"), null).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");

        submit(code, answers(7.5, Map.of("w", List.of("1", "2"), "c", List.of("2")), Map.of("city", "杭州", "school", "某大学"), List.of("y", "x", "z")))
                .andExpect(status().isOk());
        submit(code, answers(3, Map.of("w", List.of("1"), "c", List.of("1")), Map.of("city", "宁波", "school", "某学院"), List.of("y", "z", "x")))
                .andExpect(status().isOk());
        // 不合法的答案：不在刻度上、矩阵有一行没选、少填一空、没排完
        submit(code, answers(7.3, Map.of("w", List.of("1"), "c", List.of("1")), Map.of("city", "a", "school", "b"), List.of("x", "y", "z")))
                .andExpect(status().isUnprocessableEntity());
        submit(code, answers(5, Map.of("w", List.of("1")), Map.of("city", "a", "school", "b"), List.of("x", "y", "z"))).andExpect(status().isUnprocessableEntity());
        submit(code, answers(5, Map.of("w", List.of("1"), "c", List.of("2")), Map.of("city", "a"), List.of("x", "y", "z"))).andExpect(status().isUnprocessableEntity());
        submit(code, answers(5, Map.of("w", List.of("1"), "c", List.of("2")), Map.of("city", "a", "school", "b"), List.of("x", "y"))).andExpect(status().isUnprocessableEntity());

        String summary = text(send(get(API + "/surveys/" + id + "/analysis/summary"), null).andExpect(status().isOk()));
        assertThat(JsonPath.<Double>read(summary, "$.results[0].numeric.mean")).isEqualTo(5.25);
        // 矩阵多选：写作这一行 2 份里“查资料”2 次、“改错”1 次
        assertThat(JsonPath.<Integer>read(summary, "$.results[1].rows[0].options[0].count")).isEqualTo(2);
        assertThat(JsonPath.<Double>read(summary, "$.results[1].rows[0].options[1].percent")).isEqualTo(50.0);
        assertThat(JsonPath.<Integer>read(summary, "$.results[2].blanks[1].filled")).isEqualTo(2);
        // 排序：“准确”两次第 1，平均名次 1.0，排在最前；“速度”(2+3)/2 = 2.5；“价格”(3+2)/2 = 2.5
        assertThat(JsonPath.<String>read(summary, "$.results[3].ranking[0].label")).isEqualTo("准确");
        assertThat(JsonPath.<Double>read(summary, "$.results[3].ranking[0].meanRank")).isEqualTo(1.0);
        assertThat(JsonPath.<Double>read(summary, "$.results[3].ranking[0].firstPercent")).isEqualTo(100.0);
        assertThat(JsonPath.<List<Double>>read(summary, "$.results[3].ranking[1:].meanRank")).containsExactly(2.5, 2.5);

        // 导出：每行、每空、每个选项各一列，排序题写名次
        String csv = text(send(get(API + "/surveys/" + id + "/exports").param("format", "csv"), null).andExpect(status().isOk()));
        String header = csv.lines().findFirst().orElseThrow();
        assertThat(header).contains("专注度", "用途.w", "用途.c", "信息.city", "信息.school", "看重.x", "看重.y", "看重.z");
        assertThat(csv).contains("杭州").contains("1;2");

        // SPSS（RPT-02）：zip 里是 CSV 和语法，语法给矩阵多选的列设了取值标签
        byte[] zip = send(get(API + "/surveys/" + id + "/exports").param("format", "spss"), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        Map<String, String> entries = new LinkedHashMap<>();
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            for (java.util.zip.ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                entries.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(entries.keySet()).hasSize(2).anyMatch(name -> name.endsWith(".csv")).anyMatch(name -> name.endsWith(".sps"));
        String syntax = entries.entrySet().stream().filter(entry -> entry.getKey().endsWith(".sps")).findFirst().orElseThrow().getValue();
        assertThat(syntax).contains("GET DATA").contains("专注度 F9.1").contains("看重.x F8.0").contains("'查资料'");
        send(get(API + "/surveys/" + id + "/exports").param("format", "sav"), null).andExpect(status().isUnprocessableEntity());
    }

    private static Map<String, Object> answers(Object slider, Object matrix, Object blanks, Object ranking) {
        return Map.of("专注度", slider, "用途", matrix, "信息", blanks, "看重", ranking);
    }

    private ResultActions submit(String code, Map<String, Object> answers) throws Exception {
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        return send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", answers, "path", List.of("b1"), "durationMs", 600000));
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
