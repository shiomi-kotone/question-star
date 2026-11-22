package com.wenqu.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.jayway.jsonpath.JsonPath;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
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
 * 水流图接口（ANA-18），需要真实 MySQL，用法同 SurveyFlowIntegrationTest。只建自己的问卷和答卷。
 * 四份答卷：完成、拒绝、答了 q1 后两小时没动（流失在 q2）、刚开始没答（填写中，停在 c1）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class StreamIntegrationTest {

    private static final String API = "/api/v1";

    private static final String SURVEY = """
            {
              "protocolVersion": "1.0",
              "meta": {"title": "水流接口测试", "kind": "general", "language": "zh-CN"},
              "settings": {},
              "blocks": [
                {"id": "bc", "title": "知情同意", "items": [
                  {"id": "c1", "code": "同意", "type": "consent", "title": "你是否同意参与本研究？", "required": true,
                   "jumps": [{"when": "{同意} = false", "to": {"kind": "ending", "id": "end_no"}}]}
                ]},
                {"id": "b1", "title": "第一页", "items": [
                  {"id": "q1", "code": "q1", "type": "single_choice", "title": "一二三四五六",
                   "props": {"choices": [{"value": "a", "label": "a"}, {"value": "b", "label": "b"}]}},
                  {"id": "q2", "code": "q2", "type": "short_text", "title": "一二三四五六"}
                ]}
              ],
              "flow": [
                {"type": "block", "block": "bc"},
                {"type": "block", "block": "b1"},
                {"type": "end", "ending": "end_ok"}
              ],
              "endings": [{"id": "end_ok", "title": "结束"}, {"id": "end_no", "title": "未同意"}]
            }""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private ResponseMapper responseRows;

    @Test
    @SuppressWarnings("unchecked")
    void streamSummarizesWhereResponsesWent() throws Exception {
        long id = create();
        send(get(API + "/surveys/" + id + "/analysis/stream"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_NOT_PUBLISHED"));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", json.readValue(SURVEY, Map.class)))
                .andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id))), "$.fillCode");

        String done = start(code);
        submit(done, Map.of("同意", true, "q1", "a", "q2", "x"), List.of("bc", "b1")).andExpect(jsonPath("$.ending").value("end_ok"));
        String declined = start(code);
        submit(declined, Map.of("同意", false), List.of("bc")).andExpect(jsonPath("$.state").value("abandoned"));
        String dropped = start(code);
        send(put(API + "/public/sessions/" + dropped), Map.of("answers", Map.of("同意", true, "q1", "a"))).andExpect(status().isNoContent());
        // 把最后保存时间改到两小时前，让它超出“填写中”的 30 分钟。
        responseRows.update(Wrappers.<ResponseRow>lambdaUpdate()
                .eq(ResponseRow::getClientToken, dropped)
                .set(ResponseRow::getUpdatedAt, LocalDateTime.now().minusHours(2)));
        start(code);

        String body = text(send(get(API + "/surveys/" + id + "/analysis/stream"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versionNumber").value(1))
                .andExpect(jsonPath("$.definition.blocks[0].id").value("bc"))
                .andExpect(jsonPath("$.activeWindowMinutes").value(30))
                .andExpect(jsonPath("$.totals.started").value(4))
                .andExpect(jsonPath("$.totals.completed").value(1))
                .andExpect(jsonPath("$.totals.declined").value(1))
                .andExpect(jsonPath("$.totals.dropped").value(1))
                .andExpect(jsonPath("$.totals.active").value(1))
                .andExpect(jsonPath("$.totals.mismatch").value(0))
                // bc：四份都进入，没答的那份填写中；b1：完成和流失两份进入，流失停在 q2。
                .andExpect(jsonPath("$.nodes['block:bc'].entered").value(4))
                .andExpect(jsonPath("$.nodes['block:bc'].active").value(1))
                .andExpect(jsonPath("$.nodes['block:b1'].entered").value(2))
                .andExpect(jsonPath("$.nodes['block:b1'].left").value(1))
                .andExpect(jsonPath("$.nodes['ending:end_ok'].arrived").value(1))
                .andExpect(jsonPath("$.nodes['ending:end_no'].arrived").value(1))
                .andExpect(jsonPath("$.items.q2.shown").value(2))
                .andExpect(jsonPath("$.items.q2.left").value(1))
                .andExpect(jsonPath("$.blockExits.b1").value(0)));
        // 拒绝的一份由跳转到达 end_no；完成和流失两份顺着流程从 bc 到 b1；完成的一份从 b1 到 end_ok。
        List<Map<String, Object>> transitions = JsonPath.read(body, "$.transitions");
        assertThat(transitions).containsExactlyInAnyOrder(
                Map.of("from", "block:bc", "to", "ending:end_no", "via", "jump", "count", 1),
                Map.of("from", "block:bc", "to", "block:b1", "via", "flow", "count", 2),
                Map.of("from", "block:b1", "to", "ending:end_ok", "via", "flow", "count", 1));
        send(get(API + "/surveys/" + id + "/analysis/stream").param("versionId", "0"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VERSION_NOT_FOUND"));
    }

    private long create() throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", "水流图", "kind", "survey")).andExpect(status().isCreated()));
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private String start(String code) throws Exception {
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        return token;
    }

    private ResultActions submit(String token, Map<String, Object> answers, List<String> path) throws Exception {
        return send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", answers, "path", path, "durationMs", 600000))
                .andExpect(status().isOk());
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
