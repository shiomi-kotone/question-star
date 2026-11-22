package com.wenqu.survey;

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

/** 版本对比（MGT-10）和回滚（MGT-11）。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class VersionIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private static Map<String, Object> definition(String title, String middleLabel, boolean extraItem) {
        List<Object> items = new ArrayList<>(List.of(Map.of("id", "i_sat", "code", "满意", "type", "single_choice", "title", title, "required", true,
                "props", Map.of("choices", List.of(Map.of("value", "3", "label", "满意"), Map.of("value", "2", "label", middleLabel), Map.of("value", "1", "label", "不满意"))))));
        if (extraItem) {
            items.add(Map.of("id", "i_more", "code", "建议", "type", "short_text", "title", "还有什么建议"));
        }
        Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("protocolVersion", "1.0");
        definition.put("meta", Map.of("title", "版本对比测试", "kind", "survey", "language", "zh-CN"));
        definition.put("settings", Map.of());
        definition.put("blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", items)));
        definition.put("flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")));
        definition.put("endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        return definition;
    }

    @Test
    void diffBreakingConfirmationAndRollback() throws Exception {
        long id = create();
        int revision = save(id, 0, definition("你对这门课满意吗？", "一般", false));
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", Map.of("满意", "2"), "durationMs", 600000)).andExpect(status().isOk());

        // 改错字（安全）、同一个值换了含义（破坏）、加一道题（注意）
        revision = save(id, revision, definition("你对这门课满意么？", "比较满意", true));
        String diff = text(send(get(API + "/surveys/" + id + "/versions/published/diff/draft"), null).andExpect(status().isOk()));
        assertThat((String) JsonPath.read(diff, "$.level")).isEqualTo("breaking");
        assertThat((Map<String, Object>) JsonPath.read(diff, "$.counts")).containsEntry("safe", 1).containsEntry("attention", 1).containsEntry("breaking", 1);
        assertThat((String) JsonPath.read(diff, "$.from.label")).isEqualTo("v1");
        assertThat((Integer) JsonPath.read(diff, "$.from.responseCount")).isEqualTo(1);
        assertThat((String) JsonPath.read(diff, "$.to.key")).isEqualTo("draft");
        assertThat((List<String>) JsonPath.read(diff, "$.changes[?(@.level == 'breaking')].summary"))
                .containsExactly("“你对这门课满意么？”的选项“一般”改成了“比较满意”（值都是 2）");

        // 破坏性改动要单独确认
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_BREAKING_UNCONFIRMED"))
                .andExpect(jsonPath("$.details[0].level").value("breaking"))
                .andExpect(jsonPath("$.details.length()").value(1));
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true, "acknowledgeBreaking", true)).andExpect(status().isOk());
        send(get(API + "/surveys/" + id + "/versions/1/diff/2"), null)
                .andExpect(jsonPath("$.level").value("breaking"))
                .andExpect(jsonPath("$.to.label").value("v2"))
                .andExpect(jsonPath("$.to.responseCount").value(0));
        // 动态里记下这次发布改了几处
        send(get(API + "/surveys/" + id + "/events"), null)
                .andExpect(jsonPath("$[0].type").value("survey.published"))
                .andExpect(jsonPath("$[0].data.changes.breaking").value(1))
                .andExpect(jsonPath("$[0].data.changes.attention").value(1));
        // 内容没变时再发布不用确认
        send(get(API + "/surveys/" + id + "/versions/published/diff/draft"), null).andExpect(jsonPath("$.changes.length()").value(0));

        // 回滚：把 v1 恢复成草稿；发布版本不动
        String rolled = text(send(post(API + "/surveys/" + id + "/versions/1/rollback"), Map.of("revision", revision)).andExpect(status().isOk()));
        assertThat((Integer) JsonPath.read(rolled, "$.revision")).isEqualTo(revision + 1);
        send(get(API + "/surveys/" + id + "/draft"), null)
                .andExpect(jsonPath("$.definition.blocks[0].items.length()").value(1))
                .andExpect(jsonPath("$.definition.blocks[0].items[0].title").value("你对这门课满意吗？"));
        send(get(API + "/surveys/" + id + "/versions/1/diff/draft"), null).andExpect(jsonPath("$.changes.length()").value(0));
        send(get(API + "/surveys/" + id), null).andExpect(jsonPath("$.publishedVersion").value(2));
        send(get(API + "/surveys/" + id + "/events"), null)
                .andExpect(jsonPath("$[0].type").value("survey.rolled_back"))
                .andExpect(jsonPath("$[0].data.version").value(1));

        // 修订号过期、版本不存在
        send(post(API + "/surveys/" + id + "/versions/1/rollback"), Map.of("revision", revision))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_CONFLICT"));
        send(get(API + "/surveys/" + id + "/versions/9/diff/draft"), null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VERSION_NOT_FOUND"));
    }

    @Test
    void unpublishedSurveyHasNoPublishedSide() throws Exception {
        long id = create();
        send(get(API + "/surveys/" + id + "/versions/published/diff/draft"), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_NOT_PUBLISHED"));
    }

    private long create() throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", "版本对比测试", "kind", "survey")).andExpect(status().isCreated()));
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private int save(long id, int revision, Map<String, Object> definition) throws Exception {
        String body = text(send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", revision, "definition", definition)).andExpect(status().isOk()));
        return JsonPath.read(body, "$.revision");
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
