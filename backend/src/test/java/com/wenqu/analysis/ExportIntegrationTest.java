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
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** 导出（RPT-01）和回收趋势（ANA-01）的接口，需要真实 MySQL，用法同 StreamIntegrationTest。只建自己的问卷和答卷。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ExportIntegrationTest {

    private static final String API = "/api/v1";

    private static final String SURVEY = """
            {
              "protocolVersion": "1.0",
              "meta": {"title": "导出接口测试", "kind": "general", "language": "zh-CN"},
              "settings": {},
              "hiddenFields": [{"name": "来源", "source": "url"}],
              "blocks": [
                {"id": "b1", "title": "第一页", "items": [
                  {"id": "q1", "code": "q1", "type": "single_choice", "title": "一二三四五六",
                   "props": {"choices": [{"value": "a", "label": "甲"}, {"value": "b", "label": "乙"}]}},
                  {"id": "q2", "code": "q2", "type": "multiple_choice", "title": "一二三四五六",
                   "props": {"choices": [{"value": "x", "label": "子"}, {"value": "y", "label": "丑"}]}},
                  {"id": "q3", "code": "q3", "type": "short_text", "title": "一二三四五六"}
                ]}
              ],
              "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_ok"}],
              "endings": [{"id": "end_ok", "title": "结束"}]
            }""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private ResponseMapper responseRows;

    @Autowired
    private SurveyMapper surveyRows;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void exportsCsvAndXlsx() throws Exception {
        long id = publish();
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id))), "$.fillCode");
        submit(start(code, Map.of("来源", "wx")), Map.of("q1", "a", "q2", List.of("x", "y"), "q3", "=1+1"));
        submit(start(code, Map.of()), Map.of("q1", "b", "q2", List.of("y"), "q3", "好,的"));
        start(code, Map.of());

        MockHttpServletResponse csv = send(get(API + "/surveys/" + id + "/exports").param("format", "csv"))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(csv.getContentType()).startsWith("text/csv");
        String disposition = csv.getHeader("Content-Disposition");
        String today = LocalDate.now().toString().replace("-", "");
        assertThat(disposition).startsWith("attachment;").contains("filename*=UTF-8''").contains(today).contains(".csv");
        byte[] bytes = csv.getContentAsByteArray();
        assertThat(Arrays.copyOf(bytes, 3)).containsExactly(0xEF, 0xBB, 0xBF);
        List<String> lines = List.of(new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8).split("\r\n"));
        // 表头加两份已提交的答卷；填写中的那份缺省不导出。
        assertThat(lines).hasSize(3);
        assertThat(lines.get(0)).isEqualTo("答卷编号,状态,开始时间,提交时间,用时（秒）,投放链接,来源,q1,q2,q3,质量标记");
        assertThat(lines.get(1)).contains(",submitted,").endsWith(",wx,a,x;y,'=1+1,");
        assertThat(lines.get(2)).endsWith(",,b,y,\"好,的\",");

        String labelled = new String(send(get(API + "/surveys/" + id + "/exports").param("format", "csv").param("labels", "true"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(labelled).contains(",已提交,").contains(",wx,甲,子;丑,'=1+1,");

        String withProgress = new String(send(get(API + "/surveys/" + id + "/exports").param("states", "submitted,flagged,in_progress"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(withProgress.split("\r\n")).hasSize(4);

        byte[] xlsx = send(get(API + "/surveys/" + id + "/exports").param("format", "xlsx"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            Sheet sheet = book.getSheet("答卷");
            assertThat(sheet.getLastRowNum()).isEqualTo(2);
            Row header = sheet.getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("答卷编号");
            assertThat(header.getCell(9).getStringCellValue()).isEqualTo("q3");
            assertThat(sheet.getPaneInformation().isFreezePane()).isTrue();
            Row first = sheet.getRow(1);
            assertThat(first.getCell(1).getStringCellValue()).isEqualTo("submitted");
            assertThat(first.getCell(9).getStringCellValue()).isEqualTo("'=1+1");
            assertThat(first.getCell(2).getLocalDateTimeCellValue()).isNotNull();
            assertThat(book.getSheet("变量说明").getRow(10).getCell(0).getStringCellValue()).isEqualTo("q3");
        }
    }

    @Test
    void rejectsBadParametersAndOtherUsersSurveys() throws Exception {
        long id = publish();
        send(get(API + "/surveys/" + id + "/exports").param("format", "pdf"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("EXPORT_INVALID"));
        send(get(API + "/surveys/" + id + "/exports").param("states", "submitted,withdrawn"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("EXPORT_INVALID"));
        send(get(API + "/surveys/" + id + "/exports").param("versionId", "0"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VERSION_NOT_FOUND"));

        long draft = create();
        send(get(API + "/surveys/" + draft + "/exports"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_NOT_PUBLISHED"));

        SurveyRow other = new SurveyRow();
        other.setOwnerId(2L);
        other.setTitle("别人的问卷");
        other.setKind("survey");
        other.setState("draft");
        surveyRows.insert(other);
        send(get(API + "/surveys/" + other.getId() + "/exports"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SURVEY_NOT_FOUND"));
        send(get(API + "/surveys/" + other.getId() + "/analysis/trend"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SURVEY_NOT_FOUND"));
    }

    @Test
    void trendFillsDaysWithoutResponses() throws Exception {
        long id = publish();
        send(get(API + "/surveys/" + id + "/analysis/trend")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        String code = JsonPath.read(text(send(get(API + "/surveys/" + id))), "$.fillCode");
        String old = start(code, Map.of());
        submit(old, Map.of("q1", "a"));
        start(code, Map.of());
        // 把第一份挪到三天前（数据库日期），中间两天没有答卷。
        LocalDateTime now = jdbc.queryForObject("SELECT NOW()", LocalDateTime.class);
        responseRows.update(Wrappers.<ResponseRow>lambdaUpdate()
                .eq(ResponseRow::getClientToken, old)
                .set(ResponseRow::getStartedAt, now.minusDays(3))
                .set(ResponseRow::getSubmittedAt, now.minusDays(3).plusMinutes(5)));
        LocalDate today = now.toLocalDate();

        String body = text(send(get(API + "/surveys/" + id + "/analysis/trend")).andExpect(status().isOk()));
        List<Map<String, Object>> days = JsonPath.read(body, "$");
        assertThat(days).containsExactly(
                Map.of("date", today.minusDays(3).toString(), "started", 1, "completed", 1),
                Map.of("date", today.minusDays(2).toString(), "started", 0, "completed", 0),
                Map.of("date", today.minusDays(1).toString(), "started", 0, "completed", 0),
                Map.of("date", today.toString(), "started", 1, "completed", 0));

        List<Map<String, Object>> lastTwo = JsonPath.read(text(send(get(API + "/surveys/" + id + "/analysis/trend").param("days", "2"))), "$");
        assertThat(lastTwo).extracting(day -> day.get("date")).containsExactly(today.minusDays(1).toString(), today.toString());
    }

    @SuppressWarnings("unchecked")
    private long publish() throws Exception {
        long id = create();
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", json.readValue(SURVEY, Map.class))).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return id;
    }

    private long create() throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", "导出/测试", "kind", "survey")).andExpect(status().isCreated()));
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private String start(String code, Map<String, Object> hidden) throws Exception {
        String token = UUID.randomUUID().toString();
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", hidden)).andExpect(status().isOk());
        return token;
    }

    private void submit(String token, Map<String, Object> answers) throws Exception {
        send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", answers, "path", List.of("b1"), "durationMs", 600000))
                .andExpect(status().isOk());
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
