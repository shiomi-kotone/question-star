package com.wenqu.fill;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.wenqu.core.runtime.ProofOfWork;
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

/** 人机验证（SEC-02）。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class HumanCheckIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private static Map<String, Object> definition(boolean humanCheck) {
        return Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "人机验证测试", "kind", "survey", "language", "zh-CN"),
                "settings", Map.of("anonymity", "anonymous", "humanCheck", humanCheck),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        Map.of("id", "i1", "code", "name", "type", "short_text", "title", "昵称", "required", true)))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
    }

    private String published(boolean humanCheck) throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "人机验证测试", "kind", "survey")).andExpect(status().isCreated())), "$.id"))
                .longValue();
        String draft = text(send(get(API + "/surveys/" + id + "/draft"), null));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", JsonPath.<Integer>read(draft, "$.revision"), "definition", definition(humanCheck)))
                .andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
    }

    private String start(String code) throws Exception {
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        return token;
    }

    private static String solve(String challenge, int difficulty) {
        for (long nonce = 0; ; nonce++) {
            if (ProofOfWork.solved(challenge, Long.toString(nonce), difficulty)) {
                return Long.toString(nonce);
            }
        }
    }

    @Test
    void submitNeedsASolvedChallengeForThisSession() throws Exception {
        String code = published(true);
        String session = start(code);
        Map<String, Object> answers = Map.of("name", "小王");
        // 不带验证：拒绝
        send(post(API + "/public/sessions/" + session + "/submit"), Map.of("answers", answers, "durationMs", 60000))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("HUMAN_CHECK_FAILED"));
        String body = text(send(get(API + "/public/sessions/" + session + "/challenge"), null).andExpect(status().isOk()));
        String challenge = JsonPath.read(body, "$.challenge");
        int difficulty = JsonPath.read(body, "$.difficulty");
        String nonce = solve(challenge, difficulty);
        // 别的会话拿这道题来交：签名对不上
        String other = start(code);
        send(post(API + "/public/sessions/" + other + "/submit"), Map.of("answers", answers, "durationMs", 60000,
                "humanCheck", Map.of("challenge", challenge, "nonce", nonce))).andExpect(status().isUnprocessableEntity());
        // 本会话：通过
        send(post(API + "/public/sessions/" + session + "/submit"), Map.of("answers", answers, "durationMs", 60000,
                "humanCheck", Map.of("challenge", challenge, "nonce", nonce))).andExpect(status().isOk());
    }

    @Test
    void surveysWithoutTheSettingDoNotAsk() throws Exception {
        String session = start(published(false));
        send(get(API + "/public/sessions/" + session + "/challenge"), null).andExpect(jsonPath("$.required").value(false));
        send(post(API + "/public/sessions/" + session + "/submit"), Map.of("answers", Map.of("name", "小李"), "durationMs", 60000)).andExpect(status().isOk());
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
