package com.wenqu.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** 场景包（PKG-01）的接口和事件总线（EXT-05）记下的问卷动态。需要真实 MySQL，请求默认带本机用户的测试会话。（覆盖功能：MGT-03 问卷类型） */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class EventIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void packsDecideTheKindsAndStarterContent() throws Exception {
        send(get(API + "/packs"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].kind").value(org.hamcrest.Matchers.contains("survey", "research", "assessment")))
                .andExpect(jsonPath("$[1].pages[0]").value("research"))
                .andExpect(jsonPath("$[2].features[0]").value("result-feedback"));

        long research = create("研究包测试", "research");
        send(get(API + "/surveys/" + research + "/draft"), null)
                .andExpect(jsonPath("$.definition.blocks[0].id").value("b_consent"))
                .andExpect(jsonPath("$.definition.settings.anonymity").value("anonymous"))
                .andExpect(jsonPath("$.definition.researchQuestions[0].id").value("rq_1"));
        // 草稿里写了没注册的类型：列表里的类型不跟着变，编译时按调查包处理。
        Map<String, Object> unknown = Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "研究包测试", "kind", "made-up", "language", "zh-CN"),
                "blocks", List.of(Map.of("id", "b_1", "title", "第一页", "items", List.of())),
                "flow", List.of(Map.of("type", "block", "block", "b_1"), Map.of("type", "end", "ending", "end_done")),
                "endings", List.of(Map.of("id", "end_done", "title", "结束")));
        send(put(API + "/surveys/" + research + "/draft"), Map.of("revision", 0, "definition", unknown)).andExpect(status().isOk());
        send(get(API + "/surveys/" + research), null).andExpect(jsonPath("$.kind").value("research"));
        long assessment = create("测评包测试", "assessment");
        send(get(API + "/surveys/" + assessment + "/draft"), null)
                .andExpect(jsonPath("$.definition.variables[0].name").value("总分"))
                .andExpect(jsonPath("$.definition.endings.length()").value(2));
        send(post(API + "/surveys/" + assessment + "/check"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canPublish").value(true));
        send(post(API + "/surveys"), Map.of("title", "没有这种类型", "kind", "general"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("KIND_INVALID"));
    }

    @Test
    void lifecycleAndResponsesShowUpAsEvents() throws Exception {
        long id = create("动态测试", "survey");
        Map<String, Object> definition = Map.of(
                "protocolVersion", "1.0",
                "meta", Map.of("title", "动态测试", "kind", "survey", "language", "zh-CN"),
                "settings", Map.of(),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        Map.of("id", "q1", "code", "q1", "type", "short_text", "title", "一二三四五六", "required", true)))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());

        long distribution = ((Number) JsonPath.read(text(send(get(API + "/surveys/" + id + "/distributions"), null)), "$[0].id")).longValue();
        send(patch(API + "/distributions/" + distribution), Map.of("maxResponses", 1)).andExpect(status().isOk());
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", Map.of("q1", "好"), "durationMs", 600000)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/end"), null).andExpect(status().isOk());

        String body = text(send(get(API + "/surveys/" + id + "/events"), null).andExpect(status().isOk()));
        List<String> types = JsonPath.read(body, "$[*].type");
        // 最新的在前。
        assertThat(types).containsExactly("survey.state", "distribution.full", "response.submitted", "survey.published", "survey.created");
        assertThat((Integer) JsonPath.read(body, "$[3].data.version")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(body, "$[3].actor.id")).isEqualTo(1);
        assertThat((Object) JsonPath.read(body, "$[2].actor")).as("填写者提交，没有登录账号").isNull();
        assertThat((String) JsonPath.read(body, "$[2].data.state")).isEqualTo("submitted");
        assertThat((Integer) JsonPath.read(body, "$[1].data.maxResponses")).isEqualTo(1);
        assertThat((String) JsonPath.read(body, "$[0].data.state")).isEqualTo("ended");

        // 往前翻页、限制条数
        long newest = ((Number) JsonPath.read(body, "$[0].id")).longValue();
        send(get(API + "/surveys/" + id + "/events").param("before", String.valueOf(newest)).param("limit", "2"), null)
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].type").value("distribution.full"));
    }

    @Test
    void otherUsersEventsAreInvisible() throws Exception {
        long id = create("别人的问卷", "survey");
        jdbc.update("UPDATE survey SET owner_id = 999999 WHERE id = ?", id);
        send(get(API + "/surveys/" + id + "/events"), null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SURVEY_NOT_FOUND"));
        send(get(API + "/surveys"), null).andExpect(jsonPath("$.items[*].id").value(org.hamcrest.Matchers.not(hasItem((int) id))));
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
