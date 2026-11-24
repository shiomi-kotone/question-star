package com.wenqu.analysis;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

/** 答卷批量操作（RSP-06）和健康检查（OPS-06）。需要真实 MySQL。（覆盖功能：RSP-04 答卷状态） */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ResponseBatchIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Test
    void batchInvalidateAndRestoreSkipWhatCannotChange() throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "批量操作测试", "kind", "survey", "template", "builtin:sus"))
                .andExpect(status().isCreated())), "$.id")).longValue();
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String fillCode = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        String draft = text(send(get(API + "/surveys/" + id + "/draft"), null));
        List<String> codes = JsonPath.read(draft, "$.definition.blocks[1].items[?(@.origin.type == 'scale')].code");
        for (int i = 0; i < 3; i++) {
            Map<String, Object> answers = new java.util.LinkedHashMap<>(Map.of("评价对象", "教务系统"));
            for (int j = 0; j < codes.size(); j++) {
                answers.put(codes.get(j), j % 2 == 0 ? "4" : "2");
            }
            String token = UUID.randomUUID().toString();
            send(post(API + "/public/f/" + fillCode + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
            send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", answers, "durationMs", 600000)).andExpect(status().isOk());
        }
        List<Integer> ids = JsonPath.read(text(send(get(API + "/surveys/" + id + "/responses"), null)), "$.items[*].id");
        List<Long> chosen = new ArrayList<>(List.of(ids.get(0).longValue(), ids.get(1).longValue(), 999_999_999L));

        String base = API + "/surveys/" + id + "/responses/batch";
        // 两份改成无效，不存在的那份跳过
        send(post(base), Map.of("action", "invalidate", "ids", chosen)).andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(2)).andExpect(jsonPath("$.skipped").value(1));
        send(get(API + "/surveys/" + id + "/responses").param("state", "invalid"), null).andExpect(jsonPath("$.total").value(2));
        // 已经无效的再标一次：全部跳过
        send(post(base), Map.of("action", "invalidate", "ids", chosen.subList(0, 2))).andExpect(jsonPath("$.changed").value(0))
                .andExpect(jsonPath("$.skipped").value(2));
        // 恢复
        send(post(base), Map.of("action", "restore", "ids", chosen)).andExpect(jsonPath("$.changed").value(2));
        send(get(API + "/surveys/" + id + "/responses").param("state", "submitted"), null).andExpect(jsonPath("$.total").value(3));
        // 不认识的操作、空列表
        send(post(base), Map.of("action", "delete", "ids", chosen)).andExpect(status().isUnprocessableEntity());
        send(post(base), Map.of("action", "invalidate", "ids", List.of())).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void healthReportsDatabaseSchemaScalesAndAi() throws Exception {
        send(get(API + "/health"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database.status").value("UP"))
                .andExpect(jsonPath("$.database.schemaVersion").exists())
                .andExpect(jsonPath("$.scales.loaded").isNumber())
                .andExpect(jsonPath("$.ai.enabled").isBoolean())
                .andExpect(jsonPath("$.ai.model").doesNotExist())
                .andExpect(jsonPath("$.statistics.mode").value("in-process"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return send(request, null);
    }

    private static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
