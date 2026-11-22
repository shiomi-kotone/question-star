package com.wenqu.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.jayway.jsonpath.JsonPath;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** 发布前空跑（CHK-18）的接口，需要真实 MySQL。问卷不发布，只存草稿；空跑不能写入任何答卷。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class DryRunIntegrationTest {

    private static final String API = "/api/v1";

    private static final String SURVEY = """
            {"protocolVersion": "1.0",
             "meta": {"title": "空跑接口测试", "kind": "survey", "language": "zh-CN"},
             "settings": {},
             "blocks": [
               {"id": "b1", "title": "第一页", "items": [
                 {"id": "i1", "code": "同意", "type": "consent", "title": "我同意参加", "required": true,
                  "jumps": [{"when": "{同意} = false", "to": {"kind": "ending", "id": "end_no"}}]},
                 {"id": "i2", "code": "年级", "type": "single_choice", "title": "年级", "required": true,
                  "props": {"choices": [{"value": "1", "label": "大一"}, {"value": "2", "label": "大二"}]}}]},
               {"id": "b2", "title": "甲", "items": [{"id": "i3", "code": "感受", "type": "likert", "title": "感受", "required": true, "props": {"levels": 5}}]},
               {"id": "b3", "title": "乙", "items": [{"id": "i4", "code": "感受乙", "type": "likert", "title": "感受", "required": true, "props": {"levels": 5}}]},
               {"id": "b4", "title": "结尾", "items": [{"id": "i5", "code": "推荐", "type": "nps", "title": "推荐", "required": true}]}],
             "flow": [{"type": "block", "block": "b1"},
               {"type": "randomizer", "id": "f_group", "mode": "assign", "saveAs": "分组", "arms": [
                 {"value": "A", "label": "甲组", "flow": [{"type": "block", "block": "b2"}]},
                 {"value": "B", "label": "乙组", "flow": [{"type": "block", "block": "b3"}]}]},
               {"type": "block", "block": "b4"},
               {"type": "end", "ending": "end_ok"}],
             "endings": [{"id": "end_ok", "title": "谢谢"}, {"id": "end_no", "title": "感谢阅读"}]}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private ResponseMapper responses;

    @Test
    void reportComesFromTheDraftAndWritesNothing() throws Exception {
        long id = draft(SURVEY);

        String body = text(send(post(API + "/surveys/" + id + "/dry-run"), Map.of("count", 80, "seed", "20261120"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seed").value("20261120"))
                .andExpect(jsonPath("$.count").value(80))
                .andExpect(jsonPath("$.draftRevision").value(1))
                .andExpect(jsonPath("$.analysis.ok").value(true))
                .andExpect(jsonPath("$.export.ok").value(true))
                .andExpect(jsonPath("$.groups[0].code").value("分组"))
                .andExpect(jsonPath("$.groups[0].arms[0].label").value("甲组"))
                .andExpect(jsonPath("$.comparisons[?(@.outcome == '推荐')].testable").value(true)));
        int submitted = JsonPath.read(body, "$.outcomes.submitted");
        int flagged = JsonPath.read(body, "$.outcomes.flagged");
        int declined = JsonPath.read(body, "$.outcomes.declined");
        int stuck = JsonPath.read(body, "$.outcomes.stuck");
        assertThat(submitted + flagged + declined + stuck).isEqualTo(80);
        assertThat(stuck).isZero();
        assertThat((int) JsonPath.read(body, "$.export.rows")).isEqualTo(submitted + flagged);
        assertThat((List<String>) JsonPath.read(body, "$.export.columns")).contains("同意", "年级", "感受", "感受乙", "推荐", "分组");

        // 同一个种子，同样的报告
        String again = text(send(post(API + "/surveys/" + id + "/dry-run"), Map.of("count", 80, "seed", "20261120")).andExpect(status().isOk()));
        assertThat(json.readValue(again, Map.class)).isEqualTo(json.readValue(body, Map.class));

        // 下载的模拟数据和报告对得上：表头加完成的份数
        MockHttpServletResponse csv = send(get(API + "/surveys/" + id + "/dry-run/export").param("count", "80").param("seed", "20261120"))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(csv.getContentType()).startsWith("text/csv");
        assertThat(csv.getHeader("Content-Disposition")).contains("filename*=UTF-8''").contains("20261120").contains(".csv");
        byte[] bytes = csv.getContentAsByteArray();
        assertThat(Arrays.copyOf(bytes, 3)).containsExactly(0xEF, 0xBB, 0xBF);
        String[] lines = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8).split("\r\n");
        assertThat(lines).hasSize(submitted + flagged + 1);
        assertThat(lines[1]).contains(",空跑,");

        assertThat(responses.selectCount(Wrappers.<ResponseRow>lambdaQuery().eq(ResponseRow::getSurveyId, id))).isZero();
    }

    @Test
    void seedIsGeneratedWhenMissing() throws Exception {
        long id = draft(SURVEY);
        String body = text(send(post(API + "/surveys/" + id + "/dry-run"), null).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(100)));
        String seed = JsonPath.read(body, "$.seed");
        assertThat(seed).matches("\\d+");
    }

    @Test
    void draftWithErrorsAndBadParametersAreRejected() throws Exception {
        // 流程引用了不存在的题组 b9，编译报错
        long broken = draft(SURVEY.replace("\"block\": \"b4\"", "\"block\": \"b9\""));
        send(post(API + "/surveys/" + broken + "/dry-run"), Map.of())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SURVEY_CHECK_FAILED"));

        long id = draft(SURVEY);
        send(post(API + "/surveys/" + id + "/dry-run"), Map.of("count", 501))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("DRY_RUN_INVALID"));
        send(post(API + "/surveys/" + id + "/dry-run"), Map.of("seed", "abc"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("DRY_RUN_INVALID"));
        send(get(API + "/surveys/" + id + "/dry-run/export").param("format", "pdf"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("EXPORT_INVALID"));
    }

    private long draft(String definition) throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", "空跑测试", "kind", "survey")).andExpect(status().isCreated()));
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", json.readValue(definition, Map.class))).andExpect(status().isOk());
        return id;
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        if (body == null) {
            return mvc.perform(request);
        }
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
