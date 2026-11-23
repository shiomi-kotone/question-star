package com.wenqu.survey;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** 批量建题（EDT-12、EDT-13）的接口。需要真实 MySQL（建一份问卷做权限检查）。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class QuestionImportIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Test
    void textAndExcelImportReturnSuggestionsOnly() throws Exception {
        String created = mvc.perform(post(API + "/surveys").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("title", "批量建题测试", "kind", "survey"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();
        String base = API + "/surveys/" + id + "/import-questions";

        mvc.perform(post(base + "/text").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("text", "1. 你的年级？\nA. 大一\nB. 大二\n2. 建议（简答）"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].type").value("single_choice"))
                .andExpect(jsonPath("$.items[1].type").value("multi_line_text"));
        mvc.perform(post(base + "/text").contentType(MediaType.APPLICATION_JSON).content("{\"text\": \"  \"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("IMPORT_INVALID"));

        // 下载模板，原样上传：三道示例题
        byte[] template = mvc.perform(get(base + "/template")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        mvc.perform(multipart(base + "/excel").file(new MockMultipartFile("file", "模板.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", template)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].code").value("grade"))
                .andExpect(jsonPath("$.items[1].type").value("multiple_choice"))
                .andExpect(jsonPath("$.items[1].props.choices[3].allowText").value(true))
                .andExpect(jsonPath("$.items[2].required").value(false));
        // 不是 Excel 的文件
        mvc.perform(multipart(base + "/excel").file(new MockMultipartFile("file", "a.xlsx", "application/octet-stream", "不是表格".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isUnprocessableEntity());
        // 问卷本身没被改动：草稿还是空白的第一页
        mvc.perform(get(API + "/surveys/" + id + "/draft")).andExpect(jsonPath("$.definition.blocks[0].items.length()").value(0));
    }
}
