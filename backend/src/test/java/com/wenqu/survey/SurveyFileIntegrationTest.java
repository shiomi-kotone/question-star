package com.wenqu.survey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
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

/** 问卷文件的导出和导入（MGT-15）。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class SurveyFileIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Test
    @SuppressWarnings("unchecked")
    void exportedFileImportsBackAsANewDraft() throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"),
                Map.of("title", "导出测试", "kind", "survey", "template", "builtin:sus")).andExpect(status().isCreated())), "$.id")).longValue();
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());

        // 导出第 1 版：文件名带版本，外壳里有来源、量表状态和校验和
        ResultActions exported = send(get(API + "/surveys/" + id + "/file").param("version", "1"), null)
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", Matchers.containsString("filename*=UTF-8''")))
                .andExpect(header().string("Content-Disposition", Matchers.containsString("-v1.wenqu.json")))
                .andExpect(jsonPath("$.format").value("wenqu.survey"))
                .andExpect(jsonPath("$.source.version").value("第 1 版"))
                .andExpect(jsonPath("$.scales[0].status").value("intact"))
                .andExpect(jsonPath("$.checksum").value(Matchers.startsWith("sha256:")));
        Map<String, Object> file = json.readValue(text(exported), Map.class);
        send(get(API + "/surveys/" + id + "/file"), null)
                .andExpect(header().string("Content-Disposition", Matchers.containsString(".wenqu.json")))
                .andExpect(jsonPath("$.source.version").value("草稿"));

        // 原样检查：校验和对得上，量表仍是完整原题，没有警告
        send(post(API + "/surveys/import/check"), Map.of("file", file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.integrity").value("verified"))
                .andExpect(jsonPath("$.title").value("导出测试"))
                // SUS 模板：基本信息 1 题 + SUS 原题 10 题
                .andExpect(jsonPath("$.facts.questions").value(11))
                .andExpect(jsonPath("$.facts.scales[0]").value(Matchers.not(Matchers.containsString("降级"))))
                .andExpect(jsonPath("$.notes[?(@.level == 'warning')]").isEmpty());

        // 手动改了一道原题：校验和对不上，量表降级要明确说出来
        Map<String, Object> definition = (Map<String, Object>) file.get("definition");
        Map<String, Object> block = ((List<Map<String, Object>>) definition.get("blocks")).stream()
                .filter(candidate -> ((List<Map<String, Object>>) candidate.get("items")).stream().anyMatch(item -> item.containsKey("origin")))
                .findFirst().orElseThrow();
        Map<String, Object> first = ((List<Map<String, Object>>) block.get("items")).stream()
                .filter(item -> item.containsKey("origin")).findFirst().orElseThrow();
        first.put("title", first.get("title") + "（改）");
        String edited = text(send(post(API + "/surveys/import/check"), Map.of("file", file)).andExpect(status().isOk()));
        assertThat((String) JsonPath.read(edited, "$.integrity")).isEqualTo("modified");
        assertThat((List<String>) JsonPath.read(edited, "$.notes[*].text"))
                .anyMatch(note -> note.contains("被改过"))
                .anyMatch(note -> note.contains("导出时是完整原题") && note.contains("题干被修改了"));

        // 导入：新问卷的草稿，标题用这次填的，事件写明来源
        String created = text(send(post(API + "/surveys/import"), Map.of("file", file, "title", "导入的副本")).andExpect(status().isCreated()));
        long copy = ((Number) JsonPath.read(created, "$.id")).longValue();
        assertThat(copy).isNotEqualTo(id);
        assertThat((String) JsonPath.read(created, "$.state")).isEqualTo("draft");
        send(get(API + "/surveys/" + copy + "/draft"), null)
                .andExpect(jsonPath("$.definition.meta.title").value("导入的副本"))
                .andExpect(jsonPath("$.definition.meta.kind").value("survey"));
        send(get(API + "/surveys/" + copy + "/events"), null)
                .andExpect(jsonPath("$[0].type").value("survey.created"))
                .andExpect(jsonPath("$[0].data.imported.title").value("导出测试"))
                .andExpect(jsonPath("$[0].data.imported.version").value("第 1 版"))
                .andExpect(jsonPath("$[0].data.imported.integrity").value("modified"));
    }

    @Test
    void bareDefinitionsAndUnknownKindsImportWithNotes() throws Exception {
        Map<String, Object> definition = Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "别处写的问卷", "kind", "election", "language", "zh-CN"),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        Map.of("id", "i1", "code", "满意", "type", "likert", "title", "总体满意吗", "required", true)))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        send(post(API + "/surveys/import/check"), Map.of("file", definition))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.integrity").value("none"))
                .andExpect(jsonPath("$.source").doesNotExist())
                .andExpect(jsonPath("$.kind").value("survey"))
                .andExpect(jsonPath("$.notes[0].level").value("warning"))
                .andExpect(jsonPath("$.notes[0].text").value(Matchers.containsString("“election”")));
        String created = text(send(post(API + "/surveys/import"), Map.of("file", definition)).andExpect(status().isCreated()));
        assertThat((String) JsonPath.read(created, "$.title")).isEqualTo("别处写的问卷");
        assertThat((String) JsonPath.read(created, "$.kind")).isEqualTo("survey");
    }

    @Test
    void unusableFilesAreRejected() throws Exception {
        send(post(API + "/surveys/import/check"), Map.of("file", List.of(1, 2)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IMPORT_INVALID"))
                .andExpect(jsonPath("$.message").value("文件内容不是 JSON 对象"));
        send(post(API + "/surveys/import/check"), Map.of("file", Map.of("format", "wenqu.survey", "formatVersion", 9, "definition", Map.of())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("更新版本")));
        // 不符合协议：blocks 不是数组。写明位置
        send(post(API + "/surveys/import"), Map.of("file", Map.of("protocolVersion", "1.0", "meta", Map.of("title", "坏的"), "blocks", "不是数组")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IMPORT_INVALID"))
                .andExpect(jsonPath("$.details").isNotEmpty());
        send(post(API + "/surveys/import/check"), Map.of("title", "没有文件"))
                .andExpect(status().isBadRequest());
        // 没有这个版本
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "没发布", "kind", "survey"))), "$.id")).longValue();
        send(get(API + "/surveys/" + id + "/file").param("version", "published"), null).andExpect(status().isConflict());
        send(get(API + "/surveys/" + id + "/file").param("version", "7"), null).andExpect(status().isNotFound());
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
