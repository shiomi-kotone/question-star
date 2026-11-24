package com.wenqu.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

/** 分析和导出合并可比的版本（MGT-10）：兼容的改动合并，破坏性改动之后分开。需要真实 MySQL。（覆盖功能：RSP-08 跨版本合并） */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class VersionMergeIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private static Map<String, Object> definition(String title, String middle, boolean suggestion) {
        List<Object> items = new ArrayList<>(List.of(Map.of("id", "i_sat", "code", "满意", "type", "single_choice", "title", title, "required", true,
                "props", Map.of("choices", List.of(Map.of("value", "3", "label", "满意"), Map.of("value", "2", "label", middle), Map.of("value", "1", "label", "不满意"))))));
        if (suggestion) {
            items.add(Map.of("id", "i_more", "code", "建议", "type", "short_text", "title", "还有什么建议？"));
        }
        Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("protocolVersion", "1.0");
        definition.put("meta", Map.of("title", "合并统计测试", "kind", "survey", "language", "zh-CN"));
        definition.put("settings", Map.of());
        definition.put("blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", items)));
        definition.put("flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")));
        definition.put("endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        return definition;
    }

    @Test
    @SuppressWarnings("unchecked")
    void compatibleVersionsAreMergedAndBreakingOnesAreKeptApart() throws Exception {
        long id = create();
        int revision = save(id, 0, definition("你对这门课满意吗？", "一般", false));
        publish(id, false);
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        submit(code, Map.of("满意", "2"));
        submit(code, Map.of("满意", "3"));

        // v2：改错字、加一道题，都不是破坏性改动
        revision = save(id, revision, definition("你对这门课满意么？", "一般", true));
        publish(id, false);
        submit(code, Map.of("满意", "1", "建议", "多讲例子"));

        String merged = text(send(get(API + "/surveys/" + id + "/analysis/summary"), null).andExpect(status().isOk()));
        assertThat((Integer) JsonPath.read(merged, "$.n")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(merged, "$.versionNumber")).isEqualTo(2);
        assertThat((List<Integer>) JsonPath.read(merged, "$.versions[*].number")).containsExactly(2, 1);
        assertThat((List<Boolean>) JsonPath.read(merged, "$.versions[*].included")).containsExactly(true, true);
        assertThat((List<Integer>) JsonPath.read(merged, "$.versions[*].responses")).containsExactly(1, 2);
        assertThat((String) JsonPath.read(merged, "$.versions[1].level")).isEqualTo("attention");
        assertThat((List<String>) JsonPath.read(merged, "$.versions[1].attention")).containsExactly("新增题目“还有什么建议？”");
        // 三个选项各 1 份；旧答卷在新题上为空，“建议”只有 1 份回答
        assertThat((List<Integer>) JsonPath.read(merged, "$.results[?(@.id == 'summary:满意')].options[*].count")).containsExactly(1, 1, 1);
        assertThat((List<Integer>) JsonPath.read(merged, "$.results[?(@.id == 'summary:建议')].answered")).containsExactly(1);

        // 指定版本时只看这一版
        long v1 = versionId(id, 1);
        send(get(API + "/surveys/" + id + "/analysis/summary").param("versionId", String.valueOf(v1)), null)
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.n").value(2))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.versions.length()").value(1));

        // 合并导出：多一列“版本”
        String csv = text(send(get(API + "/surveys/" + id + "/exports").param("format", "csv"), null).andExpect(status().isOk()));
        List<String> lines = csv.replace("﻿", "").lines().toList();
        assertThat(lines).hasSize(4);
        assertThat(lines.get(0)).startsWith("答卷编号,版本,状态");
        assertThat(lines.subList(1, 4)).extracting(line -> line.split(",")[1]).containsExactly("1", "1", "2");

        // v3：同一个选项值换了含义，破坏性改动
        save(id, revision, definition("你对这门课满意么？", "比较满意", true));
        publish(id, true);
        submit(code, Map.of("满意", "2"));
        String apart = text(send(get(API + "/surveys/" + id + "/analysis/summary"), null).andExpect(status().isOk()));
        assertThat((Integer) JsonPath.read(apart, "$.n")).isEqualTo(1);
        assertThat((List<Boolean>) JsonPath.read(apart, "$.versions[*].included")).containsExactly(true, false, false);
        assertThat((List<Integer>) JsonPath.read(apart, "$.versions[*].responses")).containsExactly(1, 1, 2);
        assertThat((List<String>) JsonPath.read(apart, "$.versions[1].breaking")).containsExactly("“你对这门课满意么？”的选项“一般”改成了“比较满意”（值都是 2）");

        // 单版本导出不加“版本”列
        String single = text(send(get(API + "/surveys/" + id + "/exports").param("format", "csv"), null).andExpect(status().isOk()));
        assertThat(single.replace("﻿", "").lines().findFirst().orElseThrow()).startsWith("答卷编号,状态");
    }

    private long versionId(long id, int number) throws Exception {
        List<Integer> ids = JsonPath.read(text(send(get(API + "/surveys/" + id + "/versions"), null)), "$[?(@.number == " + number + ")].id");
        return ids.get(0);
    }

    private void submit(String code, Map<String, Object> answers) throws Exception {
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
        send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", answers, "durationMs", 600000)).andExpect(status().isOk());
    }

    private void publish(long id, boolean breaking) throws Exception {
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true, "acknowledgeBreaking", breaking)).andExpect(status().isOk());
    }

    private long create() throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", "合并统计测试", "kind", "survey")).andExpect(status().isCreated()));
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private int save(long id, int revision, Map<String, Object> definition) throws Exception {
        String body = text(send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", revision, "definition", definition)).andExpect(status().isOk()));
        return JsonPath.read(body, "$.revision");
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
