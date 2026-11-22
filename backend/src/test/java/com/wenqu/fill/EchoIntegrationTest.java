package com.wenqu.fill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import tools.jackson.databind.json.JsonMapper;

/** 回声（FIL-16）：不满门槛时只说还差多少，满了以后返回汇总，凭回执码也能看；没开回声的问卷没有。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class EchoIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private static Map<String, Object> definition(boolean echo) {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("receipt", Map.of("enabled", true, "allowWithdraw", true, "withdrawDays", 7));
        if (echo) {
            settings.put("echo", Map.of("enabled", true, "minResponses", 10, "items", List.of("满意")));
        }
        Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("protocolVersion", "1.0");
        definition.put("meta", Map.of("title", "回声测试", "kind", "survey", "language", "zh-CN"));
        definition.put("settings", settings);
        definition.put("blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                Map.of("id", "i_sat", "code", "满意", "type", "single_choice", "title", "你对这门课满意吗？", "required", true,
                        "props", Map.of("choices", List.of(Map.of("value", "3", "label", "满意"), Map.of("value", "2", "label", "一般"), Map.of("value", "1", "label", "不满意"))))))));
        definition.put("flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")));
        definition.put("endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        return definition;
    }

    @Test
    @SuppressWarnings("unchecked")
    void echoAppearsOnceEnoughResponsesArrive() throws Exception {
        String code = publish(definition(true));
        // 前 9 份：5 份选 3、4 份选 2
        String ninth = null;
        for (int i = 0; i < 9; i++) {
            ninth = submit(code, i < 5 ? "3" : "2");
        }
        assertThat((String) JsonPath.read(ninth, "$.echo.status")).isEqualTo("waiting");
        assertThat((Integer) JsonPath.read(ninth, "$.echo.n")).isEqualTo(9);
        assertThat((Integer) JsonPath.read(ninth, "$.echo.threshold")).isEqualTo(10);

        // 第 10 份选 2：选 3 和选 2 的各 5 人，没人选 1，没有小格子
        String tenth = submit(code, "2");
        assertThat((String) JsonPath.read(tenth, "$.echo.status")).isEqualTo("ready");
        assertThat((Integer) JsonPath.read(tenth, "$.echo.n")).isEqualTo(10);
        assertThat((List<Integer>) JsonPath.read(tenth, "$.echo.items[0].options[*].count")).containsExactly(5, 5, 0);
        assertThat((List<Integer>) JsonPath.read(tenth, "$.echo.items[0].options[*].percent")).containsExactly(50, 50, 0);
        assertThat((List<Boolean>) JsonPath.read(tenth, "$.echo.items[0].options[*].mine")).containsExactly(false, true, false);
        assertThat((List<String>) JsonPath.read(tenth, "$.echo.notes")).isEmpty();

        // 凭第 9 份的回执码回来看：现在已经满门槛了
        String receipt = JsonPath.read(ninth, "$.receipt");
        send(post(API + "/public/receipts/lookup"), Map.of("code", receipt))
                .andExpect(jsonPath("$.echo.status").value("ready"))
                .andExpect(jsonPath("$.echo.items[0].options[1].mine").value(true));
    }

    @Test
    void surveysWithoutEchoReturnNone() throws Exception {
        String code = publish(definition(false));
        String body = submit(code, "3");
        assertThat((Object) JsonPath.read(body, "$.echo")).isNull();
    }

    private String publish(Map<String, Object> definition) throws Exception {
        String created = text(send(post(API + "/surveys"), Map.of("title", "回声测试", "kind", "survey")).andExpect(status().isCreated()));
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
    }

    private String submit(String code, String answer) throws Exception {
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        return text(send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", Map.of("满意", answer), "durationMs", 600000)).andExpect(status().isOk()));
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
