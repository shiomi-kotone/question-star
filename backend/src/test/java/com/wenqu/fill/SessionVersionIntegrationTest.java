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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * 作答中途作者发布了新版本时，填写页看到的题目要和答卷绑定的版本一致（MGT-06、FIL-05、FIL-07、RSP-02）。
 * 第一版只有一题；第二版改了题干，又加了一页必答题，按第二版填的答案和路径过不了第一版的校验，反过来也一样。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class SessionVersionIntegrationTest {

    private static final String API = "/api/v1";
    private static final String OLD_TITLE = "你目前的年级是？";
    private static final String NEW_TITLE = "你现在读几年级？";
    private static final String FIRST_TITLE = "$.definition.blocks[0].items[0].title";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    /** 刷新续答：题目仍是开始作答时的那一版，按它填完能提交，答卷属于第一版；新来的人看到第二版。 */
    @Test
    void resumedSessionKeepsItsOwnVersion() throws Exception {
        long survey = firstVersion();
        String form = publicForm(survey);
        int v1 = JsonPath.read(text(send(get(form), null)), "$.versionId");
        String token = token();
        send(post(form + "/sessions"), Map.of("clientToken", token)).andExpect(status().isOk()).andExpect(jsonPath("$.versionId").value(v1));

        publishSecond(survey);

        send(get(form), null).andExpect(jsonPath(FIRST_TITLE).value(NEW_TITLE)).andExpect(jsonPath("$.definition.blocks.length()").value(2));
        send(get(form).param("session", token), null).andExpect(jsonPath("$.status").value("open"))
                .andExpect(jsonPath("$.versionId").value(v1))
                .andExpect(jsonPath(FIRST_TITLE).value(OLD_TITLE))
                .andExpect(jsonPath("$.definition.blocks.length()").value(1))
                .andExpect(jsonPath("$.compiled.symbols.专业").doesNotExist());
        send(post(form + "/sessions"), Map.of("clientToken", token)).andExpect(jsonPath("$.versionId").value(v1));

        send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", Map.of("年级", "3"), "path", List.of("b1"), "durationMs", 90000))
                .andExpect(status().isOk());
        assertThat(boundVersion(token)).isEqualTo(1);
        // 答卷详情里的题目也是第一版的，不是当前草稿的（RSP-02）。
        Long id = jdbc.queryForObject("SELECT id FROM response WHERE client_token = ?", Long.class, token);
        send(get(API + "/responses/" + id), null).andExpect(status().isOk()).andExpect(jsonPath("$.versionNumber").value(1))
                .andExpect(jsonPath(FIRST_TITLE).value(OLD_TITLE)).andExpect(jsonPath("$.definition.blocks.length()").value(1));
        // 交完以后这个会话不再算续答，再打开就是当前发布的版本。
        send(get(form).param("session", token), null).andExpect(jsonPath(FIRST_TITLE).value(NEW_TITLE));
    }

    /** 页面打开以后、点开始之前发布了新版：会话绑定第二版，返回的版本号和页面手上的不同，按会话重新取到第二版。 */
    @Test
    void sessionStartedAfterRepublishTellsThePageToReload() throws Exception {
        long survey = firstVersion();
        String form = publicForm(survey);
        int opened = JsonPath.read(text(send(get(form), null)), "$.versionId");
        publishSecond(survey);

        String token = token();
        int bound = JsonPath.read(text(send(post(form + "/sessions"), Map.of("clientToken", token)).andExpect(status().isOk())), "$.versionId");
        assertThat(bound).isNotEqualTo(opened);
        assertThat(boundVersion(token)).isEqualTo(2);
        send(get(form).param("session", token), null).andExpect(jsonPath("$.versionId").value(bound)).andExpect(jsonPath(FIRST_TITLE).value(NEW_TITLE));
    }

    /** 名单的人换设备：第二台设备没有会话，先拿到第二版，开始时接上第一台的会话，再按会话取到第一版。 */
    @Test
    void rosterSessionContinuedOnAnotherDeviceKeepsItsVersion() throws Exception {
        long survey = firstVersion();
        String created = text(send(post(API + "/surveys/" + survey + "/distributions"), Map.of("name", "名单", "channel", "roster"))
                .andExpect(status().isCreated()));
        String imported = text(send(post(API + "/distributions/" + JsonPath.<Number>read(created, "$.id") + "/invitees/text"),
                Map.of("text", "姓名\n样本甲")).andExpect(status().isOk()));
        String form = API + "/public/f/" + JsonPath.read(created, "$.code");
        String invite = JsonPath.read(imported, "$.roster.invitees[0].code");
        String first = token();
        send(post(form + "/sessions"), Map.of("clientToken", first, "invite", invite)).andExpect(status().isOk());

        publishSecond(survey);

        send(get(form).param("invite", invite), null).andExpect(jsonPath(FIRST_TITLE).value(NEW_TITLE));
        String joined = text(send(post(form + "/sessions"), Map.of("clientToken", token(), "invite", invite)).andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(first)));
        send(get(form).param("invite", invite).param("session", first), null)
                .andExpect(jsonPath("$.versionId").value(JsonPath.<Integer>read(joined, "$.versionId")))
                .andExpect(jsonPath(FIRST_TITLE).value(OLD_TITLE));
    }

    private Integer boundVersion(String token) {
        return jdbc.queryForObject("SELECT v.number FROM response r JOIN survey_version v ON v.id = r.version_id WHERE r.client_token = ?",
                Integer.class, token);
    }

    private long firstVersion() throws Exception {
        String created = text(send(post(API + "/surveys"), Map.of("title", "版本绑定", "kind", "survey")).andExpect(status().isCreated()));
        long id = JsonPath.<Number>read(created, "$.id").longValue();
        publish(id, definition(OLD_TITLE, false));
        return id;
    }

    private void publishSecond(long survey) throws Exception {
        publish(survey, definition(NEW_TITLE, true));
    }

    private void publish(long survey, Map<String, Object> definition) throws Exception {
        String draft = text(send(get(API + "/surveys/" + survey + "/draft"), null));
        send(put(API + "/surveys/" + survey + "/draft"), Map.of("revision", JsonPath.<Integer>read(draft, "$.revision"), "definition", definition))
                .andExpect(status().isOk());
        send(post(API + "/surveys/" + survey + "/publish"), Map.of("acknowledgeWarnings", true, "acknowledgeBreaking", true)).andExpect(status().isOk());
    }

    private static Map<String, Object> definition(String title, boolean second) {
        Map<String, Object> grade = Map.of("id", "b1", "title", "第一页", "items", List.of(choice("i1", "年级", title, "1", "2", "3")));
        Map<String, Object> major = Map.of("id", "b2", "title", "第二页", "items", List.of(choice("i2", "专业", "你的专业是？", "文", "理")));
        Map<String, Object> end = Map.of("type", "end", "ending", "end_ok");
        Map<String, Object> b1 = Map.of("type", "block", "block", "b1");
        return Map.of("protocolVersion", "1.0", "meta", Map.of("title", "版本绑定", "kind", "survey", "language", "zh-CN"),
                "settings", Map.of("anonymity", "confidential"),
                "blocks", second ? List.of(grade, major) : List.of(grade),
                "flow", second ? List.of(b1, Map.of("type", "block", "block", "b2"), end) : List.of(b1, end),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
    }

    private static Map<String, Object> choice(String id, String code, String title, String... values) {
        return Map.of("id", id, "code", code, "type", "single_choice", "title", title, "required", true,
                "props", Map.of("choices", List.of(values).stream().map(value -> Map.of("value", value, "label", value)).toList()));
    }

    private String publicForm(long survey) throws Exception {
        return API + "/public/f/" + JsonPath.read(text(send(get(API + "/surveys/" + survey), null)), "$.fillCode");
    }

    private static String token() {
        return UUID.randomUUID().toString();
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
