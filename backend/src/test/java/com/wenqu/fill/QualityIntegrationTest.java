package com.wenqu.fill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

/**
 * 矛盾作答（SEC-06）和质量等级（SEC-07）。需要真实 MySQL。
 * 用内置的 SUS 模板：奇数题正向、偶数题反向，同一个维度，选项 1～5，发布时核对为完整原题。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class QualityIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Test
    void contradictoryAnswersAreFlaggedAndGraded() throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "质量等级测试", "kind", "survey", "template", "builtin:sus"))
                .andExpect(status().isCreated())), "$.id")).longValue();
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String draft = text(send(get(API + "/surveys/" + id + "/draft"), null));
        List<String> codes = JsonPath.read(draft, "$.definition.blocks[1].items[*].code");
        List<String> itemIds = JsonPath.read(draft, "$.definition.blocks[1].items[*].origin.itemId");
        String fillCode = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");

        // 第一份：正向题、反向题都选“非常同意”（5），意思相反却都同意
        Map<String, Object> contradictory = new LinkedHashMap<>(Map.of("评价对象", "学校教务系统"));
        codes.forEach(code -> contradictory.put(code, "5"));
        // 第二份：正向题 5、反向题 1，一致
        Map<String, Object> consistent = new LinkedHashMap<>(Map.of("评价对象", "学校教务系统"));
        for (int i = 0; i < codes.size(); i++) {
            consistent.put(codes.get(i), Integer.parseInt(itemIds.get(i).substring(1)) % 2 == 1 ? "5" : "1");
        }
        String bad = submit(fillCode, contradictory);
        String good = submit(fillCode, consistent);
        assertThat(bad).isEqualTo("flagged");
        assertThat(good).isEqualTo("submitted");

        String list = text(send(get(API + "/surveys/" + id + "/responses"), null).andExpect(status().isOk()));
        List<Map<String, Object>> items = JsonPath.read(list, "$.items");
        Map<String, Object> flagged = items.stream().filter(item -> "flagged".equals(item.get("state"))).findFirst().orElseThrow();
        Map<String, Object> clean = items.stream().filter(item -> "submitted".equals(item.get("state"))).findFirst().orElseThrow();
        @SuppressWarnings("unchecked")
        Map<String, Object> quality = (Map<String, Object>) flagged.get("quality");
        assertThat(quality).containsEntry("level", "doubtful").containsEntry("signals", 1);
        assertThat((List<String>) quality.get("reasons")).singleElement().asString().contains("系统可用性量表").contains("最高一档").contains("前后矛盾");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> flags = (List<Map<String, Object>>) flagged.get("flags");
        assertThat(flags).extracting(flag -> flag.get("code")).containsExactly("SEC-06");
        @SuppressWarnings("unchecked")
        Map<String, Object> cleanQuality = (Map<String, Object>) clean.get("quality");
        assertThat(cleanQuality).containsEntry("level", "ok").containsEntry("signals", 0);
    }

    private String submit(String fillCode, Map<String, Object> answers) throws Exception {
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + fillCode + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        return JsonPath.read(text(send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", answers, "durationMs", 600000))
                .andExpect(status().isOk())), "$.state");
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
