package com.wenqu.distribution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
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

/** 投放模块（DST-01～08）的端到端测试，需要真实 MySQL，用法同 SurveyFlowIntegrationTest。每个测试用自己的问卷。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class DistributionIntegrationTest {

    private static final String API = "/api/v1";
    private static final String PUBLIC = API + "/public";
    private static final String PASS = "X-Pass-Token";

    private static final String SURVEY = """
            {
              "protocolVersion": "1.0",
              "meta": {"title": "投放测试", "kind": "general", "language": "zh-CN"},
              "settings": {"anonymity": "%s"},
              "blocks": [
                {"id": "b1", "title": "第一页", "items": [
                  {"id": "q1", "code": "q1", "type": "single_choice", "title": "你最常用哪一种？", "required": true,
                   "props": {"choices": [{"value": "a", "label": "甲"}, {"value": "b", "label": "乙"}]}}
                ]}
              ],
              "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_ok"}],
              "endings": [{"id": "end_ok", "title": "结束"}]
            }""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private DataSource dataSource;

    @Test
    void createListAndConfigure() throws Exception {
        long draftOnly = draft("confidential");
        send(post(API + "/surveys/" + draftOnly + "/distributions"), Map.of("name", "班级群"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_NOT_PUBLISHED"));

        long id = published("confidential");
        String defaultCode = fillCode(id);
        send(post(API + "/surveys/" + id + "/distributions"), Map.of("name", "  "))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NAME_REQUIRED"));
        send(post(API + "/surveys/" + id + "/distributions"), Map.of("name", "名".repeat(101)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NAME_TOO_LONG"));
        String created = text(send(post(API + "/surveys/" + id + "/distributions"), Map.of("name", " 班级群 "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("班级群"))
                .andExpect(jsonPath("$.channel").value("link"))
                .andExpect(jsonPath("$.code").value(matchesPattern("[a-km-np-z2-9]{8}")))
                .andExpect(jsonPath("$.state").value("open"))
                .andExpect(jsonPath("$.status").value("open"))
                .andExpect(jsonPath("$.repeatLimit").value("none"))
                .andExpect(jsonPath("$.hasPassword").value(false))
                .andExpect(jsonPath("$.deviceLimitAvailable").value(true))
                .andExpect(jsonPath("$.collected").value(0))
                .andExpect(jsonPath("$.started").value(0))
                .andExpect(jsonPath("$.createdAt").value(matchesPattern(".*Z$"))));
        long linkId = ((Number) JsonPath.read(created, "$.id")).longValue();
        String code = JsonPath.read(created, "$.code");
        assertThat(code).isNotEqualTo(defaultCode);

        send(get(API + "/surveys/" + id + "/distributions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("默认链接"))
                .andExpect(jsonPath("$[0].code").value(defaultCode))
                .andExpect(jsonPath("$[1].id").value(linkId))
                .andExpect(jsonPath("$[1]", not(hasKey("passwordHash"))));

        // 新链接能填，答卷记在这个投放上（分析和体检按投放 id 取名称，新链接自然出现在“投放链接”渠道里）。
        Map<String, Object> session = object(text(start(code, null, null).andExpect(status().isOk())));
        submit(session).andExpect(status().isOk());
        assertThat(jdbc().queryForObject("select distribution_id from response where client_token = ?", Long.class, session.get("sessionId")))
                .isEqualTo(linkId);
        send(get(API + "/distributions/" + linkId))
                .andExpect(jsonPath("$.collected").value(1))
                .andExpect(jsonPath("$.started").value(1));

        // 校验。
        update(linkId, Map.of("maxResponses", 0)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MAX_RESPONSES_INVALID"));
        update(linkId, Map.of("maxResponses", 2.5)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MAX_RESPONSES_INVALID"));
        update(linkId, Map.of("repeatLimit", "account")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REPEAT_LIMIT_UNSUPPORTED"));
        update(linkId, Map.of("repeatLimit", "ip")).andExpect(status().isBadRequest());
        update(linkId, Map.of("unknown", 1)).andExpect(status().isBadRequest());
        update(linkId, Map.of("opensAt", "明天")).andExpect(status().isBadRequest());
        update(linkId, Map.of("opensAt", "2026-12-02T00:00:00Z", "closesAt", "2026-12-01T00:00:00Z"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SCHEDULE_INVALID"));

        update(linkId, Map.of("name", "第二轮", "opensAt", "2026-01-01T00:00:00Z", "closesAt", "2099-01-01T00:00:00Z", "maxResponses", 50))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("第二轮"))
                .andExpect(jsonPath("$.opensAt").value("2026-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.closesAt").value("2099-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.maxResponses").value(50))
                .andExpect(jsonPath("$.status").value("open"));
        // 只改出现的字段；传 null 清除。
        Map<String, Object> clear = new HashMap<>();
        clear.put("maxResponses", null);
        clear.put("opensAt", null);
        update(linkId, clear)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("第二轮"))
                .andExpect(jsonPath("$.maxResponses").value(nullValue()))
                .andExpect(jsonPath("$.opensAt").value(nullValue()))
                .andExpect(jsonPath("$.closesAt").value("2099-01-01T00:00:00Z"));

        send(get(API + "/distributions/999999999")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DISTRIBUTION_NOT_FOUND"));
    }

    @Test
    void anonymousSurveysCannotLimitByDevice() throws Exception {
        long id = published("anonymous");
        long linkId = defaultLink(id);
        send(get(API + "/surveys/" + id + "/distributions")).andExpect(jsonPath("$[0].deviceLimitAvailable").value(false));
        update(linkId, Map.of("repeatLimit", "device"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REPEAT_LIMIT_ANONYMOUS"))
                .andExpect(jsonPath("$.message").value("匿名问卷不记录设备，不能按设备限制"));
        update(linkId, Map.of("repeatLimit", "none")).andExpect(status().isOk());
    }

    @Test
    void scheduleAndPause() throws Exception {
        long id = published("confidential");
        long linkId = defaultLink(id);
        String code = fillCode(id);
        String future = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();

        update(linkId, Map.of("opensAt", future)).andExpect(jsonPath("$.status").value("not_started"));
        send(get(PUBLIC + "/f/" + code))
                .andExpect(jsonPath("$.status").value("not_started"))
                .andExpect(jsonPath("$.opensAt").value(future))
                .andExpect(jsonPath("$.definition").value(nullValue()));
        start(code, null, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORM_CLOSED"))
                .andExpect(jsonPath("$.details[0].status").value("not_started"));

        Map<String, Object> reset = new HashMap<>();
        reset.put("opensAt", null);
        update(linkId, reset).andExpect(jsonPath("$.status").value("open"));
        Map<String, Object> session = object(text(start(code, null, null).andExpect(status().isOk())));

        // 暂停：和问卷整体暂停一样，不收新的作答，已经在填的人能提交。
        send(post(API + "/distributions/" + linkId + "/pause")).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("paused"))
                .andExpect(jsonPath("$.status").value("paused"));
        send(post(API + "/distributions/" + linkId + "/pause")).andExpect(status().isOk());
        send(get(PUBLIC + "/f/" + code)).andExpect(jsonPath("$.status").value("paused"));
        start(code, null, null).andExpect(status().isConflict()).andExpect(jsonPath("$.details[0].status").value("paused"));
        submit(session).andExpect(status().isOk()).andExpect(jsonPath("$.state").value(matchesPattern("submitted|flagged")));
        send(post(API + "/distributions/" + linkId + "/resume")).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("open"));

        // 过了截止时间：已经在填的人也不能再提交。
        Map<String, Object> late = object(text(start(code, null, null).andExpect(status().isOk())));
        String past = Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS).toString();
        update(linkId, Map.of("closesAt", past)).andExpect(jsonPath("$.status").value("ended"));
        send(get(PUBLIC + "/f/" + code)).andExpect(jsonPath("$.status").value("ended")).andExpect(jsonPath("$.closesAt").value(past));
        submit(late).andExpect(status().isConflict()).andExpect(jsonPath("$.details[0].status").value("ended"));
    }

    @Test
    void capStopsNewSessionsButNotThoseAlreadyFilling() throws Exception {
        long id = published("confidential");
        long linkId = defaultLink(id);
        String code = fillCode(id);
        update(linkId, Map.of("maxResponses", 1)).andExpect(status().isOk());

        Map<String, Object> first = object(text(start(code, null, null).andExpect(status().isOk())));
        Map<String, Object> second = object(text(start(code, null, null).andExpect(status().isOk())));
        submit(first).andExpect(status().isOk());

        send(get(PUBLIC + "/f/" + code)).andExpect(jsonPath("$.status").value("full")).andExpect(jsonPath("$.definition").value(nullValue()));
        start(code, null, null).andExpect(status().isConflict()).andExpect(jsonPath("$.details[0].status").value("full"));
        // 续答已有会话不受上限影响，提交也不检查上限。
        start(code, (String) second.get("sessionId"), null).andExpect(status().isOk()).andExpect(jsonPath("$.sessionId").value(second.get("sessionId")));
        submit(second).andExpect(status().isOk());
        send(get(API + "/distributions/" + linkId)).andExpect(jsonPath("$.collected").value(2)).andExpect(jsonPath("$.status").value("full"));
    }

    @Test
    void passwordGatesContentAndSessions() throws Exception {
        long id = published("confidential");
        long linkId = defaultLink(id);
        String code = fillCode(id);

        update(linkId, Map.of("password", "abc")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PASSWORD_INVALID"));
        update(linkId, Map.of("password", "abcd", "clearPassword", true)).andExpect(status().isBadRequest());
        send(post(PUBLIC + "/f/" + code + "/verify"), Map.of("password", "abcd"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PASSWORD_NOT_REQUIRED"));

        update(linkId, Map.of("password", "清如许1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasPassword").value(true))
                .andExpect(jsonPath("$", not(hasKey("passwordHash"))))
                .andExpect(jsonPath("$.status").value("open"));
        String stored = jdbc().queryForObject("select password_hash from distribution where id = ?", String.class, linkId);
        assertThat(stored).startsWith("pbkdf2-sha256$").doesNotContain("清如许1");

        send(get(PUBLIC + "/f/" + code))
                .andExpect(jsonPath("$.status").value("password_required"))
                .andExpect(jsonPath("$.title").value("投放测试"))
                .andExpect(jsonPath("$.definition").value(nullValue()))
                .andExpect(jsonPath("$.compiled").value(nullValue()));
        start(code, null, null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PASSWORD_REQUIRED"));
        start(code, null, "123.forged").andExpect(status().isForbidden());

        send(post(PUBLIC + "/f/" + code + "/verify"), Map.of("password", "清如许2"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("PASSWORD_WRONG"));
        String verified = text(send(post(PUBLIC + "/f/" + code + "/verify"), Map.of("password", "清如许1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value(notNullValue()))
                .andExpect(jsonPath("$.expiresAt").value(matchesPattern(".*Z$"))));
        String token = JsonPath.read(verified, "$.token");

        send(get(PUBLIC + "/f/" + code).header(PASS, token))
                .andExpect(jsonPath("$.status").value("open"))
                .andExpect(jsonPath("$.definition.meta.title").value("投放测试"));
        Map<String, Object> session = object(text(start(code, null, token).andExpect(status().isOk())));
        // 令牌只对这个链接有效。
        String other = JsonPath.read(text(send(post(API + "/surveys/" + id + "/distributions"), Map.of("name", "另一个"))), "$.code");
        long otherId = ((Number) JsonPath.read(text(send(get(API + "/surveys/" + id + "/distributions"))), "$[1].id")).longValue();
        update(otherId, Map.of("password", "清如许1")).andExpect(status().isOk());
        send(get(PUBLIC + "/f/" + other).header(PASS, token)).andExpect(jsonPath("$.status").value("password_required"));

        // 改密码后旧令牌失效；已经开始的作答仍能提交。
        update(linkId, Map.of("password", "新的密码")).andExpect(status().isOk());
        send(get(PUBLIC + "/f/" + code).header(PASS, token)).andExpect(jsonPath("$.status").value("password_required"));
        submit(session).andExpect(status().isOk());

        update(linkId, Map.of("clearPassword", true)).andExpect(jsonPath("$.hasPassword").value(false));
        send(get(PUBLIC + "/f/" + code)).andExpect(jsonPath("$.status").value("open"));
        assertThat(jdbc().queryForObject("select password_hash from distribution where id = ?", String.class, linkId)).isNull();
    }

    @Test
    void deviceLimitRejectsSecondSubmissionFromTheSameDevice() throws Exception {
        long id = published("confidential");
        long linkId = defaultLink(id);
        String code = fillCode(id);
        update(linkId, Map.of("repeatLimit", "device")).andExpect(jsonPath("$.repeatLimit").value("device"));
        String device = UUID.randomUUID().toString();

        Map<String, Object> first = object(text(startWithDevice(code, device).andExpect(status().isOk())));
        // 还没提交时可以再开一次（比如换了浏览器标签），提交过才拦。
        startWithDevice(code, device).andExpect(status().isOk());
        submit(first).andExpect(status().isOk());
        startWithDevice(code, device)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_SUBMITTED"));
        startWithDevice(code, UUID.randomUUID().toString()).andExpect(status().isOk());
        // 限制按投放算：另一个不限设备的链接照常能填。
        String other = JsonPath.read(text(send(post(API + "/surveys/" + id + "/distributions"), Map.of("name", "另一个"))), "$.code");
        startWithDevice(other, device).andExpect(status().isOk());
    }

    // ---- 工具 ----

    private long draft(String anonymity) throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", "投放测试", "kind", "survey")).andExpect(status().isCreated()));
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", object(SURVEY.formatted(anonymity)))).andExpect(status().isOk());
        return id;
    }

    private long published(String anonymity) throws Exception {
        long id = draft(anonymity);
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return id;
    }

    private String fillCode(long id) throws Exception {
        return JsonPath.read(text(send(get(API + "/surveys/" + id))), "$.fillCode");
    }

    private long defaultLink(long id) throws Exception {
        return ((Number) JsonPath.read(text(send(get(API + "/surveys/" + id + "/distributions"))), "$[0].id")).longValue();
    }

    private ResultActions update(long linkId, Map<String, Object> body) throws Exception {
        return send(patch(API + "/distributions/" + linkId), body);
    }

    private ResultActions start(String code, String clientToken, String pass) throws Exception {
        MockHttpServletRequestBuilder request = post(PUBLIC + "/f/" + code + "/sessions");
        if (pass != null) {
            request.header(PASS, pass);
        }
        return send(request, Map.of("clientToken", clientToken == null ? UUID.randomUUID().toString() : clientToken, "hidden", Map.of()));
    }

    private ResultActions startWithDevice(String code, String device) throws Exception {
        return send(post(PUBLIC + "/f/" + code + "/sessions"),
                Map.of("clientToken", UUID.randomUUID().toString(), "hidden", Map.of(), "deviceId", device));
    }

    private ResultActions submit(Map<String, Object> session) throws Exception {
        return send(post(PUBLIC + "/sessions/" + session.get("sessionId") + "/submit"),
                Map.of("answers", Map.of("q1", "a"), "path", List.of("b1"), "durationMs", 600000));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> object(String text) {
        return json.readValue(text, Map.class);
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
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
