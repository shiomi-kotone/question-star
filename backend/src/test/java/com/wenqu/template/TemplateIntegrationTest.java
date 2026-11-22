package com.wenqu.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

/** 模板中心（MGT-13）和存为模板（MGT-14）。需要真实 MySQL，请求默认带本机用户（管理员）的测试会话。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class TemplateIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @SuppressWarnings("unchecked")
    void builtInTemplatesCreateCleanSurveys() throws Exception {
        String list = text(send(get(API + "/templates"), null).andExpect(status().isOk()));
        assertThat((List<String>) JsonPath.read(list, "$[?(@.source == 'builtin')].key"))
                .containsExactly("builtin:course-feedback", "builtin:framing-experiment", "builtin:sus");
        assertThat((List<Object>) JsonPath.read(list, "$[?(@.key == 'builtin:framing-experiment')].facts.features[*]"))
                .containsExactly("知情同意", "随机分组", "研究问题 1 个", "计算变量 1 个");
        assertThat((List<Object>) JsonPath.read(list, "$[?(@.key == 'builtin:sus')].facts.questions")).containsExactly(11);

        // 量表模板的题目是锁定的原题
        send(get(API + "/templates/builtin:sus"), null)
                .andExpect(jsonPath("$.outline[1].items.length()").value(10))
                .andExpect(jsonPath("$.outline[1].items[0].locked").value(true));

        // 用模板新建：类型以模板为准，标题换成这次填的，编译没有错误和警告
        long id = create("我的框架实验", "survey", "builtin:framing-experiment");
        send(get(API + "/surveys/" + id), null).andExpect(jsonPath("$.kind").value("research"));
        send(get(API + "/surveys/" + id + "/draft"), null)
                .andExpect(jsonPath("$.definition.meta.title").value("我的框架实验"))
                .andExpect(jsonPath("$.definition.flow[2].type").value("randomizer"));
        String report = text(send(post(API + "/surveys/" + id + "/check"), null));
        assertThat((List<String>) JsonPath.read(report, "$.diagnostics[?(@.severity != 'hint')].code")).isEmpty();
        send(get(API + "/surveys/" + id + "/events"), null)
                .andExpect(jsonPath("$[0].type").value("survey.created"))
                .andExpect(jsonPath("$[0].data.template").value("框架效应实验（随机分组）"));

        long sus = create("某系统可用性", "survey", "builtin:sus");
        send(post(API + "/surveys/" + sus + "/check"), null).andExpect(jsonPath("$.scales[0].status").value("intact"));

        send(post(API + "/surveys"), Map.of("title", "没有这个模板", "kind", "survey", "template", "builtin:none"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TEMPLATE_NOT_FOUND"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void savingSanitizesAndRespectsOwnership() throws Exception {
        long id = create("课程反馈 2026 秋", "survey", "builtin:course-feedback");
        String draft = text(send(get(API + "/surveys/" + id + "/draft"), null));
        Map<String, Object> definition = (Map<String, Object>) json.readValue(draft, Map.class).get("definition");
        Map<String, Object> ending = ((List<Map<String, Object>>) definition.get("endings")).get(0);
        ending.put("redirectUrl", "https://lab.example.edu.cn/thanks");
        ending.put("body", "有问题请打 13812345678");
        int revision = JsonPath.read(draft, "$.revision");
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", revision, "definition", definition)).andExpect(status().isOk());

        Map<String, Object> request = Map.of("name", "我的课程反馈", "description", "按我的课改过", "source", "draft", "shared", false);
        send(post(API + "/surveys/" + id + "/template/check"), request)
                .andExpect(jsonPath("$.report.removed[0]").value("结束页“感谢你的反馈”的跳转地址"))
                .andExpect(jsonPath("$.report.findings[0].kind").value("手机号"))
                .andExpect(jsonPath("$.report.findings[0].masked").value("138****5678"))
                .andExpect(jsonPath("$.facts.questions").value(9));
        String saved = text(send(post(API + "/surveys/" + id + "/template"), request).andExpect(status().isCreated()));
        String key = JsonPath.read(saved, "$.key");
        assertThat((String) JsonPath.read(saved, "$.source")).isEqualTo("mine");
        send(get(API + "/templates/" + key), null).andExpect(jsonPath("$.card.name").value("我的课程反馈"));
        // 跳转地址去掉了，个人信息只提醒、不自动删
        long fromTemplate = create("再用一次", "survey", key);
        send(get(API + "/surveys/" + fromTemplate + "/draft"), null)
                .andExpect(jsonPath("$.definition.endings[0].redirectUrl").doesNotExist())
                .andExpect(jsonPath("$.definition.endings[0].body").value("有问题请打 13812345678"));

        // 换成别人的模板：不共享时看不到，共享后能看到但不能改；管理员可以删共享的
        jdbc.update("INSERT IGNORE INTO user_account (username, password_hash, display_name, role) VALUES ('tpl_other', '!', '别的老师', 'creator')");
        Long other = jdbc.queryForObject("SELECT id FROM user_account WHERE username = 'tpl_other'", Long.class);
        jdbc.update("UPDATE survey_template SET owner_id = ? WHERE id = ?", other, Long.parseLong(key));
        send(get(API + "/templates/" + key), null).andExpect(status().isNotFound());
        assertThat((List<String>) JsonPath.read(text(send(get(API + "/templates"), null)), "$[*].key")).doesNotContain(key);
        jdbc.update("UPDATE survey_template SET shared = TRUE WHERE id = ?", Long.parseLong(key));
        send(get(API + "/templates/" + key), null)
                .andExpect(jsonPath("$.card.source").value("shared"))
                .andExpect(jsonPath("$.card.owner").value("别的老师"));
        send(patch(API + "/templates/" + key), Map.of("name", "改名")).andExpect(status().isForbidden());
        send(delete(API + "/templates/" + key), null).andExpect(status().isNoContent());
        send(get(API + "/templates/" + key), null).andExpect(status().isNotFound());
    }

    @Test
    void draftsWithErrorsCannotBecomeTemplates() throws Exception {
        long id = create("有错误的问卷", "survey", null);
        Map<String, Object> broken = Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "有错误的问卷", "kind", "survey", "language", "zh-CN"),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of())),
                "flow", List.of(Map.of("type", "block", "block", "b_missing"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", broken)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/template"), Map.of("name", "坏模板", "source", "draft"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TEMPLATE_HAS_ERRORS"));
        send(post(API + "/surveys/" + id + "/template"), Map.of("name", "坏模板", "source", "published"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_NOT_PUBLISHED"));
    }

    private long create(String title, String kind, String template) throws Exception {
        Map<String, Object> body = template == null ? Map.of("title", title, "kind", kind) : Map.of("title", title, "kind", kind, "template", template);
        String created = text(send(post(API + "/surveys"), body).andExpect(status().isCreated()));
        return ((Number) JsonPath.read(created, "$.id")).longValue();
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
