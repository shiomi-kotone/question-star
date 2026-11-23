package com.wenqu.share;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/** 只读分享链接（RPT-05）。需要真实 MySQL。公开读取用不带登录 Cookie 的请求。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ShareIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JsonMapper json;

    @Test
    @SuppressWarnings("unchecked")
    void shareLinkShowsTheReportWithoutLoginUntilRevoked() throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "分享测试", "kind", "survey", "template", "builtin:sus"))
                .andExpect(status().isCreated())), "$.id")).longValue();
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        List<String> codes = JsonPath.read(text(send(get(API + "/surveys/" + id + "/draft"), null)), "$.definition.blocks[1].items[?(@.origin.type == 'scale')].code");
        Map<String, Object> answers = new LinkedHashMap<>(Map.of("评价对象", "这是私人回答，不能出现在分享里"));
        for (int j = 0; j < codes.size(); j++) {
            answers.put(codes.get(j), j % 2 == 0 ? "4" : "2");
        }
        String session = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", session, "hidden", Map.of())).andExpect(status().isOk());
        send(post(API + "/public/sessions/" + session + "/submit"), Map.of("answers", answers, "durationMs", 600000)).andExpect(status().isOk());

        String created = text(send(post(API + "/surveys/" + id + "/shares"), Map.of("excludeFlagged", false)).andExpect(status().isCreated()));
        String token = JsonPath.read(created, "$.token");
        long shareId = ((Number) JsonPath.read(created, "$.id")).longValue();

        // 不登录也能看；内容是统计结果，没有原始答卷里的文字
        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).build();
        String report = anonymous.perform(get(API + "/public/shares/" + token)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<String>read(report, "$.title")).isEqualTo("分享测试");
        assertThat(JsonPath.<Integer>read(report, "$.n")).isEqualTo(1);
        assertThat(JsonPath.<Boolean>read(report, "$.shared")).isTrue();
        assertThat(report).doesNotContain("这是私人回答").doesNotContain("plannedRequests");
        // 不认识的令牌、改一个字符的令牌都打不开
        anonymous.perform(get(API + "/public/shares/nope")).andExpect(status().isNotFound());
        anonymous.perform(get(API + "/public/shares/" + token.substring(1) + "x")).andExpect(status().isNotFound());
        // 管理接口要登录
        anonymous.perform(get(API + "/surveys/" + id + "/shares")).andExpect(status().isUnauthorized());

        send(get(API + "/surveys/" + id + "/shares"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].views").value(1))
                .andExpect(jsonPath("$[0].token").doesNotExist());
        send(delete(API + "/surveys/" + id + "/shares/" + shareId), null).andExpect(status().isNoContent());
        anonymous.perform(get(API + "/public/shares/" + token)).andExpect(status().isNotFound());
        send(delete(API + "/surveys/" + id + "/shares/" + shareId), null).andExpect(status().isNotFound());

        // 问卷移入回收站后，其他链接也失效
        String second = JsonPath.read(text(send(post(API + "/surveys/" + id + "/shares"), null).andExpect(status().isCreated())), "$.token");
        anonymous.perform(get(API + "/public/shares/" + second)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/end"), null).andExpect(status().isOk());
        send(delete(API + "/surveys/" + id), null).andExpect(status().is2xxSuccessful());
        anonymous.perform(get(API + "/public/shares/" + second)).andExpect(status().isNotFound());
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
