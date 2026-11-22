package com.wenqu.fill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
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
 * 回执码（FIL-14、FIL-15）的端到端测试，需要真实 MySQL，用法同 SurveyFlowIntegrationTest。
 * 每个测试用自己的问卷，并用不同的来源 IP，免得互相触发限流。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ReceiptIntegrationTest {

    private static final Path SAMPLE = Path.of("..", "protocol", "samples", "survey-ai-study.json");
    private static final String API = "/api/v1";
    private static final String PUBLIC = API + "/public";
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private DataSource dataSource;

    private String ip;

    @BeforeEach
    void pickAddress() {
        // 每个测试一个 IP，和其他测试类用的 127.0.0.1 也分开。限流只在内存里，换一次 JVM 就清零。
        ip = "10.77.0." + NEXT_IP.getAndIncrement();
    }

    @Test
    void resumeSubmitLookupAndWithdraw() throws Exception {
        long id = publish(sample());
        String form = fillCode(id);
        Map<String, Object> session = start(form);
        String sid = (String) session.get("sessionId");

        String first = issue(sid);
        String second = issue(sid);
        assertThat(second).isNotEqualTo(first);
        // 重新获取后旧码失效。
        send(post(PUBLIC + "/receipts/lookup"), Map.of("code", first))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECEIPT_NOT_FOUND"));

        send(post(PUBLIC + "/receipts/lookup"), Map.of("code", second))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("in_progress"))
                .andExpect(jsonPath("$.canResume").value(true))
                .andExpect(jsonPath("$.formCode").value(form))
                .andExpect(jsonPath("$.canWithdraw").value(false))
                .andExpect(jsonPath("$.submittedAt").value(nullValue()));
        // 换一台设备：凭码拿回同一个会话，写法不带分隔符也可以。
        send(post(PUBLIC + "/sessions/resume"), Map.of("code", second.replace("-", "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(sid))
                .andExpect(jsonPath("$.formCode").value(form));

        // 已经领过码：提交时不再发新码。
        submit(session, "4")
                .andExpect(jsonPath("$.state").value("submitted"))
                .andExpect(jsonPath("$.receipt").value(nullValue()))
                .andExpect(jsonPath("$.receiptIssued").value(true));
        // 另一份没领过码的答卷：提交时发码。
        Map<String, Object> other = reach(start(form));
        String issued = JsonPath.read(text(submit(other, "4")
                .andExpect(jsonPath("$.receiptIssued").value(true))
                .andExpect(jsonPath("$.receipt").value(matchesPattern("\\p{IsHan}{2}-\\p{IsHan}{2}-\\p{IsHan}{2}-\\d{2}")))), "$.receipt");
        // 重复提交不会再发码，也不会把码再显示一次。
        submit(other, "4")
                .andExpect(jsonPath("$.receipt").value(nullValue()))
                .andExpect(jsonPath("$.receiptIssued").value(true));
        assertThat(issued).isNotEqualTo(second);
        send(get(API + "/surveys/" + id + "/analysis/summary")).andExpect(jsonPath("$.n").value(2));

        send(post(PUBLIC + "/receipts/lookup"), Map.of("code", second))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surveyTitle").isNotEmpty())
                .andExpect(jsonPath("$.status").value("received"))
                .andExpect(jsonPath("$.submittedAt").value(matchesPattern(".*Z$")))
                .andExpect(jsonPath("$.canResume").value(false))
                .andExpect(jsonPath("$.formCode").value(nullValue()))
                .andExpect(jsonPath("$.canWithdraw").value(true))
                .andExpect(jsonPath("$.withdrawDeadline").value(matchesPattern(".*Z$")));
        send(post(PUBLIC + "/sessions/resume"), Map.of("code", second))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RECEIPT_NOT_RESUMABLE"));
        send(post(PUBLIC + "/sessions/" + sid + "/receipt"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SESSION_CLOSED"));

        long responseId = responseIdOf(sid);
        send(post(PUBLIC + "/receipts/withdraw"), Map.of("code", " " + second.replace("-", " ") + " "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("withdrawn"))
                .andExpect(jsonPath("$.canWithdraw").value(false));
        send(get(API + "/responses/" + responseId))
                .andExpect(jsonPath("$.state").value("withdrawn"))
                .andExpect(jsonPath("$.answers.length()").value(0))
                .andExpect(jsonPath("$.computed.length()").value(0))
                .andExpect(jsonPath("$.hiddenFields.length()").value(0));
        Map<String, Object> row = jdbc().queryForMap(
                "select answers, computed, hidden_fields, device_hash, quality_flags, path, receipt_hash, assignments from response where id = ?", responseId);
        assertThat(row.get("computed")).isNull();
        assertThat(row.get("hidden_fields")).isNull();
        assertThat(row.get("device_hash")).isNull();
        assertThat(row.get("quality_flags")).isNull();
        assertThat(row.get("path")).isNull();
        assertThat(row.get("receipt_hash")).isNotNull();
        assertThat(row.get("assignments")).isNotNull();
        // 一共提交了 2 份，撤回 1 份后分析只算剩下的 1 份。
        send(get(API + "/surveys/" + id + "/analysis/summary")).andExpect(jsonPath("$.n").value(1));

        send(post(PUBLIC + "/receipts/withdraw"), Map.of("code", second))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RECEIPT_ALREADY_WITHDRAWN"));
        send(post(PUBLIC + "/receipts/lookup"), Map.of("code", second))
                .andExpect(jsonPath("$.status").value("withdrawn"));
    }

    @Test
    void withdrawAfterTheDeadlineIsRefused() throws Exception {
        long id = publish(sample());
        Map<String, Object> session = start(fillCode(id));
        String code = JsonPath.read(text(submit(session, "4")), "$.receipt");
        // 样例的期限是 7 天，把提交时间改到 8 天前。
        jdbc().update("update response set submitted_at = date_sub(now(3), interval 8 day) where client_token = ?", session.get("sessionId"));

        send(post(PUBLIC + "/receipts/lookup"), Map.of("code", code))
                .andExpect(jsonPath("$.status").value("received"))
                .andExpect(jsonPath("$.canWithdraw").value(false));
        send(post(PUBLIC + "/receipts/withdraw"), Map.of("code", code))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RECEIPT_WITHDRAW_EXPIRED"));
    }

    @Test
    void withdrawCanBeTurnedOff() throws Exception {
        Map<String, Object> definition = sample();
        receipt(definition).put("allowWithdraw", false);
        long id = publish(definition);
        String code = JsonPath.read(text(submit(start(fillCode(id)), "4")), "$.receipt");

        send(post(PUBLIC + "/receipts/lookup"), Map.of("code", code))
                .andExpect(jsonPath("$.status").value("received"))
                .andExpect(jsonPath("$.canWithdraw").value(false))
                .andExpect(jsonPath("$.withdrawDeadline").value(nullValue()));
        send(post(PUBLIC + "/receipts/withdraw"), Map.of("code", code))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RECEIPT_WITHDRAW_NOT_ALLOWED"));
    }

    @Test
    void disabledReceiptIssuesNothing() throws Exception {
        Map<String, Object> definition = sample();
        settings(definition).remove("receipt");
        long id = publish(definition);
        Map<String, Object> session = start(fillCode(id));

        send(post(PUBLIC + "/sessions/" + session.get("sessionId") + "/receipt"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RECEIPT_DISABLED"));
        submit(session, "4")
                .andExpect(jsonPath("$.receipt").value(nullValue()))
                .andExpect(jsonPath("$.receiptIssued").value(false));
    }

    @Test
    void flaggedResponsesStillShowAsReceived() throws Exception {
        long id = publish(sample());
        // 注意力检验答错会被标记可疑（SEC-05），填写者看到的仍然是“已收到”。
        String code = JsonPath.read(text(submit(start(fillCode(id)), "2").andExpect(jsonPath("$.state").value("flagged"))), "$.receipt");
        send(post(PUBLIC + "/receipts/lookup"), Map.of("code", code))
                .andExpect(jsonPath("$.status").value("received"))
                .andExpect(jsonPath("$.canWithdraw").value(true));
    }

    @Test
    void decliningConsentDropsTheReceipt() throws Exception {
        long id = publish(sample());
        Map<String, Object> session = start(fillCode(id));
        String code = issue((String) session.get("sessionId"));
        send(post(PUBLIC + "/sessions/" + session.get("sessionId") + "/submit"),
                Map.of("answers", Map.of("知情同意", false), "path", List.of("b_consent"), "durationMs", 3000))
                .andExpect(jsonPath("$.state").value("abandoned"))
                .andExpect(jsonPath("$.receiptIssued").value(false))
                .andExpect(jsonPath("$.receipt").value(nullValue()));
        send(post(PUBLIC + "/receipts/lookup"), Map.of("code", code)).andExpect(status().isNotFound());
    }

    @Test
    void trashedSurveyHidesItsReceipts() throws Exception {
        long id = publish(sample());
        String code = JsonPath.read(text(submit(start(fillCode(id)), "4")), "$.receipt");
        send(post(API + "/surveys/" + id + "/end")).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/archive")).andExpect(status().isOk());
        send(delete(API + "/surveys/" + id)).andExpect(status().isNoContent());

        String notFound = text(send(post(PUBLIC + "/receipts/lookup"), Map.of("code", code)).andExpect(status().isNotFound()));
        String malformed = text(send(post(PUBLIC + "/receipts/lookup"), Map.of("code", "不是回执码")).andExpect(status().isNotFound()));
        // 三种情况的错误码和消息完全相同。
        assertThat((String) JsonPath.read(notFound, "$.message")).isEqualTo(JsonPath.read(malformed, "$.message"));
        send(post(PUBLIC + "/receipts/lookup"), Map.of()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RECEIPT_NOT_FOUND"));
    }

    @Test
    void tooManyAttemptsAreRateLimited() throws Exception {
        for (int i = 0; i < 20; i++) {
            send(post(PUBLIC + "/receipts/lookup"), Map.of("code", "清泉-远山-明月-" + String.format("%02d", i)))
                    .andExpect(status().isNotFound());
        }
        send(post(PUBLIC + "/receipts/withdraw"), Map.of("code", "清泉-远山-明月-99"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.message").value("尝试次数太多，请稍后再试"))
                .andExpect(header().string("Retry-After", matchesPattern("[1-9]\\d*")));
        // 填写本身不受限流影响。
        send(get(PUBLIC + "/f/no-such-code")).andExpect(status().isNotFound());
    }

    private String issue(String sessionId) throws Exception {
        return JsonPath.read(text(send(post(PUBLIC + "/sessions/" + sessionId + "/receipt")).andExpect(status().isOk())), "$.code");
    }

    private long publish(Map<String, Object> definition) throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", "回执码测试", "kind", "survey")).andExpect(status().isCreated()));
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return id;
    }

    private String fillCode(long id) throws Exception {
        return JsonPath.read(text(send(get(API + "/surveys/" + id))), "$.fillCode");
    }

    private Map<String, Object> start(String code) throws Exception {
        String body = text(send(post(PUBLIC + "/f/" + code + "/sessions"), Map.of("clientToken", UUID.randomUUID().toString(), "hidden", Map.of()))
                .andExpect(status().isOk()));
        return JsonPath.read(body, "$");
    }

    private ResultActions submit(Map<String, Object> started, String attention) throws Exception {
        Map<String, Object> session = group(started) == null ? reach(started) : started;
        return send(post(PUBLIC + "/sessions/" + session.get("sessionId") + "/submit"),
                Map.of("answers", answers(session, attention), "path", path(session), "durationMs", 600000))
                .andExpect(status().isOk());
    }

    @SuppressWarnings("unchecked")
    private static String group(Map<String, Object> session) {
        return (String) ((Map<String, Object>) session.get("assignments")).get("f_group");
    }

    /** 走到随机分组时才分配（LOG-15）：像填写端一样，答完前两页后请服务端分配，返回带分配结果的会话。 */
    private Map<String, Object> reach(Map<String, Object> session) throws Exception {
        String body = text(send(post(PUBLIC + "/sessions/" + session.get("sessionId") + "/assign"),
                Map.of("answers", Map.of("知情同意", true, "年级", "3", "用过AI", true))).andExpect(status().isOk()));
        Map<String, Object> reached = new LinkedHashMap<>(session);
        reached.put("assignments", JsonPath.read(body, "$.assignments"));
        return reached;
    }

    private static Map<String, Object> answers(Map<String, Object> session, String attention) {
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("知情同意", true);
        answers.put("年级", "3");
        answers.put("用过AI", true);
        answers.put("A".equals(group(session)) ? "场景感受A" : "场景感受B", 4);
        answers.put("使用场景", List.of("code"));
        answers.put("依赖度", Map.of("a", "4", "b", "2", "c", "3"));
        answers.put("注意力检验", attention);
        answers.put("推荐度", 8);
        return answers;
    }

    private static List<String> path(Map<String, Object> session) {
        return List.of("b_consent", "b_profile", "A".equals(group(session)) ? "b_frame_a" : "b_frame_b", "b_usage", "b_end");
    }

    private long responseIdOf(String sessionId) {
        return jdbc().queryForObject("select id from response where client_token = ?", Long.class, sessionId);
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sample() throws IOException {
        return json.readValue(Files.readString(SAMPLE, StandardCharsets.UTF_8), Map.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> settings(Map<String, Object> definition) {
        return (Map<String, Object>) definition.get("settings");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> receipt(Map<String, Object> definition) {
        return (Map<String, Object>) settings(definition).get("receipt");
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(from(request));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(from(request).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder request) {
        String address = ip;
        return request.with(r -> {
            r.setRemoteAddr(address);
            return r;
        });
    }

    private static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
