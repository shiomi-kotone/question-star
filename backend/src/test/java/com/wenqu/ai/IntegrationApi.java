package com.wenqu.ai;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** 这个包里的集成测试共用的接口调用：建问卷、发布、填写。 */
final class IntegrationApi {

    static final String API = "/api/v1";

    private final MockMvc mvc;
    private final JsonMapper json;

    IntegrationApi(MockMvc mvc, JsonMapper json) {
        this.mvc = mvc;
        this.json = json;
    }

    ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** 建问卷并保存第一版草稿。 */
    long draft(Map<String, Object> definition) throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", "集成测试", "kind", "survey")).andExpect(status().isCreated()));
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        return id;
    }

    long published(Map<String, Object> definition) throws Exception {
        long id = draft(definition);
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return id;
    }

    String fillCode(long id) throws Exception {
        return JsonPath.read(text(send(get(API + "/surveys/" + id))), "$.fillCode");
    }

    Map<String, Object> start(String code) throws Exception {
        String body = text(send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", UUID.randomUUID().toString(), "hidden", Map.of()))
                .andExpect(status().isOk()));
        return JsonPath.read(body, "$");
    }

    void submit(Map<String, Object> session, Map<String, Object> answers, List<String> path) throws Exception {
        send(post(API + "/public/sessions/" + session.get("sessionId") + "/submit"), Map.of("answers", answers, "path", path, "durationMs", 600000))
                .andExpect(status().isOk());
    }
}
