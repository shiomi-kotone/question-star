package com.wenqu.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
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
 * 前后测追踪（PKG-05）。需要真实 MySQL。两份问卷各有配对码、李克特“专注”和数字“时长”，真实提交后配对比较。
 * “专注”的 5 对和 PairedComparisonTest 的 A 组相同，期望值见 src/test/resources/stats/check_paired.py。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class PairedIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private static Map<String, Object> survey(String title) {
        return Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", title, "kind", "survey", "language", "zh-CN"),
                "settings", Map.of("anonymity", "anonymous"),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        Map.of("id", "i1", "code", "code", "type", "short_text", "title", "配对码", "required", true, "tags", List.of("pair-code")),
                        Map.of("id", "i2", "code", "focus", "type", "likert", "title", "我能专注学习", "required", true, "props", Map.of("levels", 5)),
                        Map.of("id", "i3", "code", "minutes", "type", "number", "title", "每天学习多少分钟", "required", true)))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pairsByAnonymousCodeAndComparesWaves() throws Exception {
        long pre = published(survey("前测"));
        long post = published(survey("后测"));
        // 前测：D44D 重复两份、AB 太短；后测：l-08-y 规整后配上 L08Y，M15F 和 M15T 只差一个字符，X99X 无对应
        submitAll(pre, List.of(row("L08Y", 3, 10), row("W12K", 2, 20), row("Z03Q", 4, 30), row("Q77R", 1, 40), row("M15T", 3, 50),
                row("D44D", 5, 60), row("D44D", 2, 70), row("AB", 4, 80)));
        submitAll(post, List.of(row("l-08-y", 4, 12), row("W12K", 4, 18), row("Z03Q", 4, 35), row("Q77R", 4, 41), row("M15F", 4, 55),
                row("D44D", 3, 60), row("X99X", 1, 90)));

        String base = API + "/surveys/" + post + "/analysis/paired";
        send(get(base + "/partners")).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == " + pre + ")].title").value("前测"));
        send(get(base + "/variables").param("partnerId", String.valueOf(pre)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeItems[0].code").value("code"))
                .andExpect(jsonPath("$.codeItems[0].tagged").value(true))
                .andExpect(jsonPath("$.outcomes[*].code").value(org.hamcrest.Matchers.contains("focus", "minutes")));

        // 只用精确配对：4 对，近似候选 1 个
        Map<String, Object> request = new HashMap<>(Map.of("partnerId", pre, "role", "post", "code", "code", "partnerCode", "code",
                "outcomes", List.of("focus", "minutes"), "acceptNear", false, "excludeFlagged", false));
        String strict = text(send(post(base), request).andExpect(status().isOk()));
        Map<String, Object> matching = JsonPath.read(strict, "$.matching");
        assertThat(matching).containsEntry("pairs", 4).containsEntry("exact", 4).containsEntry("nearAccepted", 0)
                .containsEntry("invalidPre", 1).containsEntry("invalidPost", 0).containsEntry("unmatchedPre", 1).containsEntry("unmatchedPost", 3);
        assertThat((List<Map<String, Object>>) matching.get("nearCandidates")).containsExactly(Map.of("pre", "M15T", "post", "M15F"));
        assertThat((List<Map<String, Object>>) matching.get("duplicatePre")).containsExactly(Map.of("code", "D44D", "count", 2));
        assertThat((List<String>) matching.get("unmatchedPostCodes")).containsExactly("D44D", "M15F", "X99X");
        assertThat(JsonPath.<String>read(strict, "$.pre.title")).isEqualTo("前测");
        assertThat(JsonPath.<Integer>read(strict, "$.post.responses")).isEqualTo(7);

        // 采纳近似配对：5 对，“专注”的差值 1、2、0、3、1
        request.put("acceptNear", true);
        String loose = text(send(post(base), request).andExpect(status().isOk()));
        assertThat(JsonPath.<Integer>read(loose, "$.matching.nearAccepted")).isEqualTo(1);
        Map<String, Object> focus = JsonPath.read(loose, "$.outcomes[0]");
        assertThat(focus).containsEntry("id", "focus").containsEntry("n", 5).containsEntry("preMean", 2.6).containsEntry("postMean", 4.0)
                .containsEntry("difference", 1.4).containsEntry("statistic", 2.746).containsEntry("df", 4);
        assertThat(((Number) focus.get("pValue")).doubleValue()).isCloseTo(0.051606, within(1e-5));
        // “时长”的差值 2、−2、5、1、5，均值 2.2
        assertThat(JsonPath.<Double>read(loose, "$.outcomes[1].difference")).isEqualTo(2.2);
        assertThat(JsonPath.<Object>read(loose, "$.outcomes[1].pHolm")).isNotNull();

        // 从前测那边看：角色反过来，差值方向不变（仍是后测 − 前测）
        Map<String, Object> reversed = new HashMap<>(request);
        reversed.put("partnerId", post);
        reversed.put("role", "pre");
        send(post(API + "/surveys/" + pre + "/analysis/paired"), reversed)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcomes[0].difference").value(1.4))
                .andExpect(jsonPath("$.pre.surveyId").value(pre));

        // 不合法：选自己、两边没有的结果、不是单行文本的配对码
        Map<String, Object> self = new HashMap<>(request);
        self.put("partnerId", post);
        send(post(base), self).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PAIRED_INVALID"));
        Map<String, Object> unknown = new HashMap<>(request);
        unknown.put("outcomes", List.of("nothing"));
        send(post(base), unknown).andExpect(status().isUnprocessableEntity());
        Map<String, Object> wrongCode = new HashMap<>(request);
        wrongCode.put("code", "focus");
        send(post(base), wrongCode).andExpect(status().isUnprocessableEntity());

        // 配对码不是开放题，不出现在开放题编码里
        send(get(API + "/surveys/" + post + "/coding")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    private static Map<String, Object> row(String code, int focus, int minutes) {
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("code", code);
        answers.put("focus", focus);
        answers.put("minutes", minutes);
        return answers;
    }

    private long published(Map<String, Object> definition) throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "配对测试", "kind", "survey")).andExpect(status().isCreated())), "$.id"))
                .longValue();
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return id;
    }

    private void submitAll(long surveyId, List<Map<String, Object>> rows) throws Exception {
        String fillCode = JsonPath.read(text(send(get(API + "/surveys/" + surveyId))), "$.fillCode");
        for (Map<String, Object> answers : rows) {
            String token = UUID.randomUUID().toString();
            String session = text(send(post(API + "/public/f/" + fillCode + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk()));
            send(post(API + "/public/sessions/" + JsonPath.read(session, "$.sessionId") + "/submit"),
                    Map.of("answers", answers, "path", List.of("b1"), "durationMs", 600000)).andExpect(status().isOk());
        }
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
