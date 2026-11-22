package com.wenqu.survey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** 彻底删除（MGT-16）。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class PurgeIntegrationTest {

    private static final String API = "/api/v1";
    private static final String TITLE = "彻底删除测试";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void purgeRemovesEverythingButLeavesARecordAndTellsReceiptHolders() throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", TITLE, "kind", "survey"))
                .andExpect(status().isCreated())), "$.id")).longValue();
        Map<String, Object> definition = Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", TITLE, "kind", "survey", "language", "zh-CN"),
                "settings", Map.of("anonymity", "anonymous", "receipt", Map.of("enabled", true, "allowWithdraw", true, "withdrawDays", 7)),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        Map.of("id", "i1", "code", "满意", "type", "likert", "title", "总体满意吗", "required", true)))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String fillCode = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        String receipt = null;
        for (int i = 0; i < 2; i++) {
            String token = UUID.randomUUID().toString();
            send(post(API + "/public/f/" + fillCode + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
            String submitted = text(send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", Map.of("满意", 4), "durationMs", 600000))
                    .andExpect(status().isOk()));
            receipt = JsonPath.read(submitted, "$.receipt");
        }
        send(post(API + "/surveys/" + id + "/template"), Map.of("name", "删除测试的模板", "source", "published", "shared", false))
                .andExpect(status().isCreated());
        long template = jdbc.queryForObject("select id from survey_template where source_survey_id = ?", Long.class, id);

        // 不在回收站：不能删
        send(get(API + "/surveys/" + id + "/purge"), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PURGE_NOT_IN_TRASH"));
        send(post(API + "/surveys/" + id + "/end"), null).andExpect(status().isOk());
        send(delete(API + "/surveys/" + id), null).andExpect(status().is2xxSuccessful());

        // 预览：两份有效答卷都领了回执码，一个模板会保留
        send(get(API + "/surveys/" + id + "/purge"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value(TITLE))
                .andExpect(jsonPath("$.counts.versions").value(1))
                .andExpect(jsonPath("$.counts.valid").value(2))
                .andExpect(jsonPath("$.counts.receipts").value(2))
                .andExpect(jsonPath("$.counts.templates").value(1))
                .andExpect(jsonPath("$.deleted[1]").value("答卷 2 份（有效 2）"))
                .andExpect(jsonPath("$.kept[0]").value(Matchers.containsString("1 个模板")))
                .andExpect(jsonPath("$.notes[0]").value(Matchers.startsWith("2 位填写者领了回执码")));

        // 标题对不上：不删
        send(post(API + "/surveys/" + id + "/purge"), Map.of("confirmTitle", "彻底删除"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PURGE_CONFIRM_MISMATCH"));
        assertThat(jdbc.queryForObject("select count(*) from response where survey_id = ?", Integer.class, id)).isEqualTo(2);

        String purged = text(send(post(API + "/surveys/" + id + "/purge"), Map.of("confirmTitle", " " + TITLE + " "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surveyId").value(id))
                .andExpect(jsonPath("$.title").value(TITLE))
                .andExpect(jsonPath("$.counts.valid").value(2)));
        long purgeId = ((Number) JsonPath.read(purged, "$.id")).longValue();

        // 问卷、版本、答卷、投放、动态都没了；模板还在但断开了来源
        for (String table : List.of("survey_version", "response", "distribution", "survey_event")) {
            assertThat(jdbc.queryForObject("select count(*) from " + table + " where survey_id = ?", Integer.class, id)).as(table).isZero();
        }
        assertThat(jdbc.queryForObject("select count(*) from survey where id = ?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select source_survey_id from survey_template where id = ?", Long.class, template)).isNull();
        assertThat(jdbc.queryForObject("select count(*) from purged_receipt where purge_id = ?", Integer.class, purgeId)).isEqualTo(2);
        send(get(API + "/surveys/" + id), null).andExpect(status().isNotFound());
        send(post(API + "/surveys/" + id + "/restore"), null).andExpect(status().isNotFound());
        send(post(API + "/surveys/" + id + "/purge"), Map.of("confirmTitle", TITLE)).andExpect(status().isNotFound());

        // 删除记录
        send(get(API + "/surveys/purges"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(purgeId))
                .andExpect(jsonPath("$[0].deleted[0]").value("问卷、草稿和 1 个发布版本"));

        // 填写者凭回执码查询：明确告诉他已经删了；撤回也一样
        send(post(API + "/public/receipts/lookup"), Map.of("code", receipt))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("RECEIPT_PURGED"))
                .andExpect(jsonPath("$.message").value(Matchers.allOf(Matchers.containsString("“" + TITLE + "”"), Matchers.containsString("彻底删除"))));
        send(post(API + "/public/receipts/withdraw"), Map.of("code", receipt)).andExpect(status().isGone());
        // 随便编的回执码仍然是 404
        send(post(API + "/public/receipts/lookup"), Map.of("code", "春风-夏雨-秋月-12")).andExpect(status().isNotFound());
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
