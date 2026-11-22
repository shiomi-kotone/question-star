package com.wenqu.analysis;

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

/** 相关分析（ANA-13）的接口。需要真实 MySQL。期望值见 CorrelationTest 的手算：r = 77.5 / 82.5 = 0.939。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class CorrelationIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Test
    @SuppressWarnings("unchecked")
    void correlationRunsOnSubmittedResponses() throws Exception {
        String created = text(send(post(API + "/surveys"), Map.of("title", "相关接口测试", "kind", "survey")).andExpect(status().isCreated()));
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();
        Map<String, Object> definition = Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "相关接口测试", "kind", "survey", "language", "zh-CN"),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        Map.of("id", "i1", "code", "时长", "type", "number", "title", "每周学习几小时", "required", true),
                        Map.of("id", "i2", "code", "天数", "type", "number", "title", "每周学习几天", "required", true),
                        Map.of("id", "i3", "code", "备注", "type", "short_text", "title", "备注")))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        int[] days = {2, 1, 4, 3, 6, 5, 8, 7, 10, 9};
        for (int i = 0; i < days.length; i++) {
            String token = UUID.randomUUID().toString();
            send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
            send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", Map.of("时长", i + 1, "天数", days[i]), "durationMs", 600000))
                    .andExpect(status().isOk());
        }

        send(post(API + "/surveys/" + id + "/analysis/correlation"), Map.of("variables", List.of("时长", "天数")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.method").value("pearson"))
                .andExpect(jsonPath("$.n").value(10))
                .andExpect(jsonPath("$.pairs[0].r").value(0.939))
                .andExpect(jsonPath("$.pairs[0].ciLow").value(0.758));
        // 文本题不是数值结果
        send(post(API + "/surveys/" + id + "/analysis/correlation"), Map.of("variables", List.of("时长", "备注")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CORRELATION_INVALID"));
        // 结论体检（ANA-19）：每一对一项结果；这批答卷没有可疑和过快的，两个条件都不适用，总判定为样本不足
        String robust = text(send(post(API + "/surveys/" + id + "/analysis/robustness"), Map.of("correlation", Map.of("variables", List.of("时长", "天数"))))
                .andExpect(status().isOk()));
        List<Map<String, Object>> findings = JsonPath.read(robust, "$.findings");
        Map<String, Object> pair = findings.stream().filter(finding -> "correlation:时长~天数".equals(finding.get("id"))).findFirst().orElseThrow();
        assertThat(pair).containsEntry("kind", "correlation").containsEntry("overall", "insufficient");
        assertThat((Map<String, Object>) pair.get("baseline")).containsEntry("r", 0.939).containsEntry("significant", true);
        send(post(API + "/surveys/" + id + "/analysis/robustness"), Map.of("correlation", Map.of("variables", List.of("时长", "备注"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CORRELATION_INVALID"));
        // 筛选后只剩 5 份：不报 p
        send(post(API + "/surveys/" + id + "/analysis/correlation"), Map.of("variables", List.of("时长", "天数"), "filter", "{时长} <= 5"))
                .andExpect(jsonPath("$.n").value(5))
                .andExpect(jsonPath("$.pairs[0].p").doesNotExist());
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
