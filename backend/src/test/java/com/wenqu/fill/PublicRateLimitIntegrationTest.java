package com.wenqu.fill;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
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
 * 公开接口限流（SEC-01）。用很小的阈值单独起一个 Spring 上下文，每个测试一个来源 IP。
 * 正式阈值见 application.yml 的 wenqu.public.rate-limit。
 */
@SpringBootTest(properties = {
        "wenqu.public.rate-limit.start.max-attempts=3",
        "wenqu.public.rate-limit.autosave.max-attempts=2",
        "wenqu.public.rate-limit.submit.max-attempts=2",
        "wenqu.public.rate-limit.verify-failures.max-attempts=2",
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class PublicRateLimitIntegrationTest {

    private static final String API = "/api/v1";
    private static final String PUBLIC = API + "/public";
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    private static final String SURVEY = """
            {
              "protocolVersion": "1.0",
              "meta": {"title": "限流测试", "kind": "general", "language": "zh-CN"},
              "settings": {},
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

    private String ip;

    @BeforeEach
    void pickAddress() {
        ip = "10.88.0." + NEXT_IP.getAndIncrement();
    }

    @Test
    void startIsLimitedPerAddress() throws Exception {
        String code = fillCode(published());
        for (int i = 0; i < 3; i++) {
            start(code).andExpect(status().isOk());
        }
        start(code)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.message").value("操作太频繁了，请稍后再试"))
                .andExpect(header().string("Retry-After", matchesPattern("[1-9]\\d*")));
        // 换一个 IP 不受影响；打开问卷不限流。
        String mine = ip;
        ip = "10.88.1." + NEXT_IP.getAndIncrement();
        start(code).andExpect(status().isOk());
        ip = mine;
        send(get(PUBLIC + "/f/" + code)).andExpect(status().isOk());
    }

    @Test
    void autosaveAndSubmitAreLimited() throws Exception {
        String code = fillCode(published());
        String first = JsonPath.read(text(start(code).andExpect(status().isOk())), "$.sessionId");
        String second = JsonPath.read(text(start(code).andExpect(status().isOk())), "$.sessionId");

        send(put(PUBLIC + "/sessions/" + first), Map.of("answers", Map.of())).andExpect(status().isNoContent());
        send(put(PUBLIC + "/sessions/" + first), Map.of("answers", Map.of())).andExpect(status().isNoContent());
        send(put(PUBLIC + "/sessions/" + first), Map.of("answers", Map.of()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        // 取回会话（GET）不计数。
        send(get(PUBLIC + "/sessions/" + first)).andExpect(status().isOk());

        submit(first).andExpect(status().isOk());
        submit(second).andExpect(status().isOk());
        submit(first).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void verifyCountsOnlyFailures() throws Exception {
        long id = published();
        String code = fillCode(id);
        long linkId = ((Number) JsonPath.read(text(send(get(API + "/surveys/" + id + "/distributions"))), "$[0].id")).longValue();
        send(patch(API + "/distributions/" + linkId), Map.of("password", "清如许1")).andExpect(status().isOk());

        // 输对的不占名额。
        for (int i = 0; i < 4; i++) {
            verify(code, "清如许1").andExpect(status().isOk());
        }
        verify(code, "错的1").andExpect(status().isUnauthorized());
        verify(code, "错的2").andExpect(status().isUnauthorized());
        // 失败次数用完后，密码对了也返回 429，否则猜中的那一次仍会成功。
        verify(code, "清如许1")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.message").value("密码错误次数太多，请稍后再试"));
    }

    private long published() throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", "限流测试", "kind", "survey")).andExpect(status().isCreated()));
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", json.readValue(SURVEY, Map.class))).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return id;
    }

    private String fillCode(long id) throws Exception {
        return JsonPath.read(text(send(get(API + "/surveys/" + id))), "$.fillCode");
    }

    private ResultActions start(String code) throws Exception {
        return send(post(PUBLIC + "/f/" + code + "/sessions"), Map.of("clientToken", UUID.randomUUID().toString(), "hidden", Map.of()));
    }

    private ResultActions submit(String sessionId) throws Exception {
        return send(post(PUBLIC + "/sessions/" + sessionId + "/submit"), Map.of("answers", Map.of("q1", "a"), "path", List.of("b1"), "durationMs", 600000));
    }

    private ResultActions verify(String code, String password) throws Exception {
        return send(post(PUBLIC + "/f/" + code + "/verify"), Map.of("password", password));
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
