package com.wenqu.distribution;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** 投放模块：配额（DST-10）、名单和一人一码（DST-11、12）、催答记录（DST-14）、渠道分析（DST-16）。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class DistributionModuleIntegrationTest {

    private static final String API = "/api/v1";
    private static final String WOMAN = "{性别} = \"女\"";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    private record Survey(long id, String code) {}

    private static Map<String, Object> definition(String anonymity) {
        return Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "投放模块测试", "kind", "survey", "language", "zh-CN"),
                "settings", Map.of("anonymity", anonymity),
                "hiddenFields", List.of(Map.of("name", "班级", "source", "invite", "default", "未知"),
                        Map.of("name", "渠道", "source", "distribution")),
                "blocks", List.of(
                        Map.of("id", "b1", "title", "第一页", "items", List.of(Map.of("id", "i1", "code", "性别", "type", "single_choice", "title", "性别",
                                "required", true, "props", Map.of("choices", List.of(Map.of("value", "男", "label", "男"), Map.of("value", "女", "label", "女")))))),
                        Map.of("id", "b2", "title", "第二页", "items", List.of(Map.of("id", "i2", "code", "感想", "type", "short_text", "title", "感想",
                                "required", true)))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "block", "block", "b2"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
    }

    private Survey published(String anonymity) throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "投放模块测试", "kind", "survey")).andExpect(status().isCreated())), "$.id"))
                .longValue();
        String draft = text(send(get(API + "/surveys/" + id + "/draft"), null));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", JsonPath.<Integer>read(draft, "$.revision"), "definition", definition(anonymity)))
                .andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return new Survey(id, JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode"));
    }

    private String start(String code) throws Exception {
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        return token;
    }

    private ResultActions quota(String session, String gender) throws Exception {
        return send(post(API + "/public/sessions/" + session + "/quota"), Map.of("answers", Map.of("性别", gender))).andExpect(status().isOk());
    }

    private ResultActions submit(String session, String gender) throws Exception {
        return send(post(API + "/public/sessions/" + session + "/submit"), Map.of("answers", Map.of("性别", gender, "感想", "还行"), "durationMs", 90000));
    }

    @Test
    void quotasScreenPeopleAndKeepThoseAlreadyAdmitted() throws Exception {
        Survey survey = published("confidential");
        String quotas = API + "/surveys/" + survey.id() + "/quotas";
        send(post(quotas), Map.of("name", "写错", "condition", "{不存在} = 1", "limit", 1))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("QUOTA_CONDITION_INVALID"));
        send(post(quotas), Map.of("name", "写错", "condition", "nope({性别})", "limit", 1)).andExpect(status().isUnprocessableEntity());
        long woman = ((Number) JsonPath.read(text(send(post(quotas), Map.of("name", "女生", "condition", WOMAN, "limit", 1))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.filled").value(0))), "$.id")).longValue();
        send(get(API + "/public/f/" + survey.code()), null).andExpect(jsonPath("$.quota.codes[0]").value("性别"))
                .andExpect(jsonPath("$.quota.everyPage").value(false));

        // A、E 在名额满之前都被放行，先后交上来都收下，最终比上限多一份。
        String a = start(survey.code());
        String e = start(survey.code());
        quota(a, "女").andExpect(jsonPath("$.screened").value(false));
        quota(e, "女").andExpect(jsonPath("$.screened").value(false));
        submit(a, "女").andExpect(status().isOk()).andExpect(jsonPath("$.screened").value(false));
        submit(e, "女").andExpect(status().isOk()).andExpect(jsonPath("$.state").value("submitted"));

        // B 翻页前被拦下；重复提交拿到同样的结果。
        String b = start(survey.code());
        quota(b, "女").andExpect(jsonPath("$.screened").value(true));
        submit(b, "女").andExpect(status().isOk()).andExpect(jsonPath("$.screened").value(true));
        // D 没问过（配额题在最后一页），提交时拦下，答案不保留。
        String d = start(survey.code());
        submit(d, "女").andExpect(status().isOk()).andExpect(jsonPath("$.screened").value(true)).andExpect(jsonPath("$.state").value("abandoned"));
        assertThat(jdbc.queryForObject("SELECT answers FROM response WHERE client_token = ?", String.class, d)).isEqualTo("{}");
        // C 是男生，不受影响。
        String c = start(survey.code());
        submit(c, "男").andExpect(status().isOk()).andExpect(jsonPath("$.state").value("submitted"));

        send(get(quotas), null).andExpect(jsonPath("$[0].filled").value(2)).andExpect(jsonPath("$[0].screened").value(2))
                .andExpect(jsonPath("$[0].status").value("full"));
        send(get(API + "/surveys/" + survey.id() + "/overview"), null).andExpect(jsonPath("$.screened").value(2))
                .andExpect(jsonPath("$.started").value(5));

        // 筛掉过人的配额不能删，只能停用；停用后不再拦人。
        send(delete(API + "/quotas/" + woman), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_IN_USE"));
        send(patch(API + "/quotas/" + woman), Map.of("active", false)).andExpect(jsonPath("$.status").value("inactive"));
        String f = start(survey.code());
        quota(f, "女").andExpect(jsonPath("$.screened").value(false));

        // 中途新建的配额把已经收到的答卷算进去。
        send(post(quotas), Map.of("name", "男生", "condition", "{性别} = \"男\"", "limit", 10)).andExpect(jsonPath("$.filled").value(1));
        // 渠道分析：配额筛掉的单独计数。
        send(get(API + "/surveys/" + survey.id() + "/distributions/compare"), null)
                .andExpect(jsonPath("$.channels[0].overview.screened").value(2));
    }

    @Test
    void rosterGivesEachPersonOneCode() throws Exception {
        Survey survey = published("confidential");
        String publicLink = JsonPath.read(text(send(get(API + "/surveys/" + survey.id() + "/distributions"), null)), "$[0].id").toString();
        send(post(API + "/distributions/" + publicLink + "/invitees/text"), Map.of("text", "姓名\n张三")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_ROSTER"));

        String created = text(send(post(API + "/surveys/" + survey.id() + "/distributions"), Map.of("name", "班级名单", "channel", "roster"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.channel").value("roster")));
        long rosterId = ((Number) JsonPath.read(created, "$.id")).longValue();
        String rosterCode = JsonPath.read(created, "$.code");
        String invitees = API + "/distributions/" + rosterId + "/invitees";
        send(post(invitees + "/text"), Map.of("text", "姓名\t班级\t邮箱\n张三\t一班\tz@example.com\n张三\t二班\t\n"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.details[0].line").value(3));
        send(post(invitees + "/text"), Map.of("text", "姓名\t班级\t邮箱\n张三\t一班\tz@example.com\n李四\t二班\t\n"))
                .andExpect(jsonPath("$.added").value(2)).andExpect(jsonPath("$.unusedColumns").isEmpty());
        String roster = text(send(post(invitees + "/text"), Map.of("text", "姓名,备注\n张三,\n王五,转专业"))
                .andExpect(jsonPath("$.added").value(1)).andExpect(jsonPath("$.skipped[0]").value("张三"))
                .andExpect(jsonPath("$.unusedColumns[0]").value("备注")));
        String zhang = JsonPath.read(roster, "$.roster.invitees[0].code");
        long zhangId = ((Number) JsonPath.read(roster, "$.roster.invitees[0].id")).longValue();
        long liId = ((Number) JsonPath.read(roster, "$.roster.invitees[1].id")).longValue();
        long wangId = ((Number) JsonPath.read(roster, "$.roster.invitees[2].id")).longValue();
        String wang = JsonPath.read(roster, "$.roster.invitees[2].code");

        String form = API + "/public/f/" + rosterCode;
        send(get(form), null).andExpect(jsonPath("$.status").value("invite_required")).andExpect(jsonPath("$.definition").doesNotExist());
        send(get(form).param("invite", "aaaaaaaaaa"), null).andExpect(jsonPath("$.status").value("invite_required"));
        send(get(form).param("invite", zhang), null).andExpect(jsonPath("$.status").value("open")).andExpect(jsonPath("$.roster").value("linked"));
        send(get(invitees), null).andExpect(jsonPath("$.invitees[0].status").value("opened"));

        String first = UUID.randomUUID().toString();
        send(post(form + "/sessions"), Map.of("clientToken", first, "invite", zhang)).andExpect(status().isOk());
        // 换一台设备打开个人链接：接着那一份填。
        send(post(form + "/sessions"), Map.of("clientToken", UUID.randomUUID().toString(), "invite", zhang))
                .andExpect(jsonPath("$.sessionId").value(first));
        assertThat(jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(hidden_fields, '$.\"班级\"')) FROM response WHERE client_token = ?", String.class, first))
                .isEqualTo("一班");
        assertThat(jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(hidden_fields, '$.\"渠道\"')) FROM response WHERE client_token = ?", String.class, first))
                .isEqualTo("班级名单");
        // 没开始的人不能拿别人的会话：没带个人码时开始不了。
        send(post(form + "/sessions"), Map.of("clientToken", UUID.randomUUID().toString())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.details[0].status").value("invite_required"));

        submit(first, "男").andExpect(status().isOk());
        send(get(form).param("invite", zhang), null).andExpect(jsonPath("$.status").value("invite_used"));
        send(post(form + "/sessions"), Map.of("clientToken", UUID.randomUUID().toString(), "invite", zhang)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.details[0].status").value("invite_used"));
        send(get(invitees), null).andExpect(jsonPath("$.invitees[0].status").value("finished"))
                .andExpect(jsonPath("$.invitees[0].outcome").value("submitted"))
                .andExpect(jsonPath("$.summary.finished").value(1));

        // 催答只记没填完的人。
        send(post(invitees + "/remind"), Map.of("ids", List.of(zhangId, liId))).andExpect(jsonPath("$.invitees[0].reminders").value(0))
                .andExpect(jsonPath("$.invitees[1].reminders").value(1));
        // 停用后个人链接不能用；换码后旧码失效；没开始的人能删，开始过的不能删。
        send(post(API + "/invitees/" + wangId + "/revoke"), null).andExpect(jsonPath("$.status").value("revoked"));
        send(get(form).param("invite", wang), null).andExpect(jsonPath("$.status").value("invite_required"));
        String renewed = JsonPath.read(text(send(post(API + "/invitees/" + wangId + "/reset-code"), null)), "$.code");
        assertThat(renewed).isNotEqualTo(wang).hasSize(10);
        send(delete(API + "/invitees/" + liId), null).andExpect(status().isNoContent());
        send(delete(API + "/invitees/" + zhangId), null).andExpect(status().isConflict());

        // 渠道分析：名单人数不含停用的人，回复率 = 完成 / 名单人数。
        String compare = text(send(get(API + "/surveys/" + survey.id() + "/distributions/compare"), null));
        assertThat(JsonPath.<Integer>read(compare, "$.channels[1].invited")).isEqualTo(1);
        assertThat(JsonPath.<Double>read(compare, "$.channels[1].responseRate")).isEqualTo(100.0);
        assertThat(JsonPath.<Boolean>read(compare, "$.channels[0].roster")).isFalse();
    }

    @Test
    void anonymousRosterOnlyKnowsWhoFinished() throws Exception {
        Survey survey = published("anonymous");
        String created = text(send(post(API + "/surveys/" + survey.id() + "/distributions"), Map.of("name", "匿名名单", "channel", "roster")));
        long rosterId = ((Number) JsonPath.read(created, "$.id")).longValue();
        String roster = text(send(post(API + "/distributions/" + rosterId + "/invitees/text"), Map.of("text", "学号\n2024001")));
        String code = JsonPath.read(roster, "$.roster.invitees[0].code");
        String form = API + "/public/f/" + JsonPath.read(created, "$.code");
        send(get(form).param("invite", code), null).andExpect(jsonPath("$.roster").value("anonymous"));
        String session = UUID.randomUUID().toString();
        send(post(form + "/sessions"), Map.of("clientToken", session, "invite", code)).andExpect(status().isOk());
        submit(session, "女").andExpect(status().isOk());

        // 提交后答卷和名单断开；名单上的时间只到天，没有结局。
        assertThat(jdbc.queryForObject("SELECT invitee_id FROM response WHERE client_token = ?", Long.class, session)).isNull();
        Map<String, Object> row = jdbc.queryForMap("SELECT finished_at, started_at, outcome FROM invitee WHERE code = ?", code);
        assertThat(((LocalDateTime) row.get("finished_at")).toLocalTime().toSecondOfDay()).isZero();
        assertThat(((LocalDateTime) row.get("started_at")).toLocalTime().toSecondOfDay()).isZero();
        assertThat(row.get("outcome")).isNull();
        send(get(API + "/distributions/" + rosterId + "/invitees"), null).andExpect(jsonPath("$.anonymous").value(true))
                .andExpect(jsonPath("$.invitees[0].status").value("finished"));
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
