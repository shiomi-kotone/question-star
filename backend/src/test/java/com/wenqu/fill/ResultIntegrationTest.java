package com.wenqu.fill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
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

/** 结果页（PKG-06）：测评问卷提交后返回分数，凭回执码能再看，撤回后没有；别的问卷没有结果。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ResultIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Test
    @SuppressWarnings("unchecked")
    void assessmentShowsScoresAfterSubmitAndThroughTheReceipt() throws Exception {
        long id = create("测评结果页", "assessment");
        // 起始内容加上回执码，用来测凭码查看
        String draft = text(send(get(API + "/surveys/" + id + "/draft"), null));
        Map<String, Object> definition = (Map<String, Object>) json.readValue(draft, Map.class).get("definition");
        ((Map<String, Object>) definition.get("settings")).put("receipt", Map.of("enabled", true, "allowWithdraw", true, "withdrawDays", 7));
        int revision = JsonPath.read(draft, "$.revision");
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", revision, "definition", definition)).andExpect(status().isOk());

        // 编译报告里有推出的范围：三道五级题之和 3～15
        send(post(API + "/surveys/" + id + "/check"), null)
                .andExpect(jsonPath("$.ranges[0].name").value("总分"))
                .andExpect(jsonPath("$.ranges[0].min").value(3.0))
                .andExpect(jsonPath("$.ranges[0].max").value(15.0));
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());

        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        String token = start(code);
        // 4 + 5 + 3 = 12，不低于 11，进“得分较高”
        String submitted = text(send(post(API + "/public/sessions/" + token + "/submit"),
                Map.of("answers", Map.of("q1", 4, "q2", 5, "q3", 3), "durationMs", 600000)).andExpect(status().isOk()));
        assertThat((String) JsonPath.read(submitted, "$.ending")).isEqualTo("end_high");
        assertThat((String) JsonPath.read(submitted, "$.result.scores[0].name")).isEqualTo("总分");
        assertThat((Double) JsonPath.read(submitted, "$.result.scores[0].value")).isEqualTo(12.0);
        assertThat((Double) JsonPath.read(submitted, "$.result.scores[0].min")).isEqualTo(3.0);
        assertThat((Double) JsonPath.read(submitted, "$.result.scores[0].max")).isEqualTo(15.0);
        assertThat((String) JsonPath.read(submitted, "$.result.scores[0].expr")).isEqualTo("{q1} + {q2} + {q3}");
        assertThat((List<Object>) JsonPath.read(submitted, "$.result.scores[0].terms[*].value")).containsExactly(4, 5, 3);
        assertThat((List<String>) JsonPath.read(submitted, "$.result.notes")).containsExactly("这些分数只根据你这次的回答算出，只供参考，不是诊断。");
        assertThat(submitted).doesNotContain("nothingToShow");
        String receipt = JsonPath.read(submitted, "$.receipt");

        // 网络重试再提交一次：同样的结果
        send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", Map.of("q1", 4, "q2", 5, "q3", 3), "durationMs", 600000))
                .andExpect(jsonPath("$.result.scores[0].value").value(12.0));

        // 凭回执码再看一次
        send(post(API + "/public/receipts/lookup"), Map.of("code", receipt))
                .andExpect(jsonPath("$.status").value("received"))
                .andExpect(jsonPath("$.result.scores[0].value").value(12.0));
        // 撤回后答案已清空，没有结果
        send(post(API + "/public/receipts/withdraw"), Map.of("code", receipt)).andExpect(status().isOk());
        send(post(API + "/public/receipts/lookup"), Map.of("code", receipt))
                .andExpect(jsonPath("$.status").value("withdrawn"))
                .andExpect(jsonPath("$.result").doesNotExist());
    }

    @Test
    void otherKindsHaveNoResult() throws Exception {
        long id = create("普通调查没有结果页", "survey");
        Map<String, Object> definition = Map.of(
                "protocolVersion", "1.0",
                "meta", Map.of("title", "普通调查没有结果页", "kind", "survey", "language", "zh-CN"),
                // 即使写了结果页设置也不生效
                "settings", Map.of("result", Map.of("variables", List.of("总分"))),
                "variables", List.of(Map.of("name", "总分", "type", "number", "expr", "{q1} * 2")),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        Map.of("id", "i1", "code", "q1", "type", "likert", "title", "一二三四五六", "required", true)))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/check"), null)
                .andExpect(jsonPath("$.diagnostics[?(@.code == 'PKG-06')].severity").value(org.hamcrest.Matchers.contains("hint")));
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        String token = start(code);
        send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", Map.of("q1", 4), "durationMs", 600000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ending").value("end_ok"))
                .andExpect(jsonPath("$.result").doesNotExist());
    }

    private String start(String code) throws Exception {
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        return token;
    }

    private long create(String title, String kind) throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", title, "kind", kind)).andExpect(status().isCreated()));
        return ((Number) JsonPath.read(body, "$.id")).longValue();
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
