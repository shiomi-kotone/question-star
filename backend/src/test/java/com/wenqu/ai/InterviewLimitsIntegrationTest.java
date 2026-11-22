package com.wenqu.ai;

import static com.wenqu.ai.IntegrationApi.API;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI 全局关闭时访谈题退回普通文本题（NFR-09），以及追问接口按 IP 限流（SEC-01）。
 * 拦截器在进入接口前计数，所以 AI 关闭时也能测限流；用很小的阈值单独起一个上下文。
 */
@SpringBootTest(properties = {"wenqu.ai.enabled=false", "wenqu.public.rate-limit.interview.max-attempts=3"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class InterviewLimitsIntegrationTest {

    private static final Map<String, Object> SURVEY = Map.of(
            "protocolVersion", "1.0",
            "meta", Map.of("title", "访谈限流测试", "kind", "general", "language", "zh-CN"),
            "settings", Map.of(),
            "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                    Map.of("id", "q_worry", "code", "担忧", "type", "ai.interview", "title", "你最担心什么？",
                            "props", Map.of("goal", "了解担忧", "maxFollowUps", 2))))),
            "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
            "endings", List.of(Map.of("id", "end_ok", "title", "结束")));

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private IntegrationApi api;

    @BeforeEach
    void setUp() {
        api = new IntegrationApi(mvc, json);
    }

    @Test
    void globalOffFallsBackAndAskIsLimitedPerAddress() throws Exception {
        long id = api.published(SURVEY);
        String code = api.fillCode(id);
        api.send(get(API + "/public/f/" + code)).andExpect(jsonPath("$.interviewEnabled").value(false));
        Map<String, Object> session = api.start(code);
        String body = json.writeValueAsString(Map.of("itemId", "q_worry", "text", "担心", "turns", List.of()));
        for (int i = 0; i < 3; i++) {
            mvc.perform(post(API + "/public/sessions/" + session.get("sessionId") + "/interview").with(remote("10.77.0.1"))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.done").value(true));
        }
        mvc.perform(post(API + "/public/sessions/" + session.get("sessionId") + "/interview").with(remote("10.77.0.1"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(header().exists("Retry-After"));
        // 别的地址不受影响。
        mvc.perform(post(API + "/public/sessions/" + session.get("sessionId") + "/interview").with(remote("10.77.0.2"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        // 预览接口在 AI 关闭时同样退回，不报错。
        api.send(post(API + "/ai/surveys/" + id + "/interview-preview"), Map.of("itemId", "q_worry", "text", "担心", "turns", List.of()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.done").value(true));

        // 问卷照常能交。
        api.submit(session, Map.of("担忧", Map.of("text", "担心", "turns", List.of())), List.of("b1"));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor remote(String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }
}
