package com.wenqu.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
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

/** 演示数据（OPS-02）：一次请求生成的演示问卷，分析、报告、水流图、渠道对比、名单和配额都有数字。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class DemoIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void oneRequestBuildsADemoSurveyWithData() throws Exception {
        String created = text(send(post(API + "/demo"), Map.of("count", 60, "seed", 7)).andExpect(status().isCreated()));
        long id = JsonPath.<Number>read(created, "$.surveyId").longValue();
        assertThat(JsonPath.<String>read(created, "$.title")).startsWith("演示：");
        assertThat(JsonPath.<List<Object>>read(created, "$.links")).hasSize(3);

        // 只写进新建的演示问卷，而且照常计入统计（不是测试答卷）。
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM response WHERE survey_id = ? AND is_test = TRUE", Integer.class, id)).isZero();
        String overview = text(send(get(API + "/surveys/" + id + "/overview"), null).andExpect(status().isOk()));
        int collected = JsonPath.<Integer>read(overview, "$.submitted") + JsonPath.<Integer>read(overview, "$.flagged");
        assertThat(collected).isGreaterThan(30);
        assertThat(JsonPath.<Integer>read(overview, "$.dropped")).isPositive();

        send(get(API + "/surveys/" + id + "/analysis/summary"), null).andExpect(status().isOk()).andExpect(jsonPath("$.n").value(collected));
        send(get(API + "/surveys/" + id + "/analysis/stream"), null).andExpect(status().isOk()).andExpect(jsonPath("$.totals.completed").value(collected));
        send(get(API + "/surveys/" + id + "/analysis/report"), null).andExpect(status().isOk());
        send(get(API + "/surveys/" + id + "/distributions/compare"), null).andExpect(jsonPath("$.channels.length()").value(3));
        send(get(API + "/surveys/" + id + "/quotas"), null).andExpect(jsonPath("$[0].name").value("大三大四"));

        long roster = jdbc.queryForObject("SELECT id FROM distribution WHERE survey_id = ? AND channel = 'roster'", Long.class, id);
        String invitees = text(send(get(API + "/distributions/" + roster + "/invitees"), null).andExpect(status().isOk()));
        assertThat(JsonPath.<Integer>read(invitees, "$.summary.total")).isEqualTo(30);
        assertThat(JsonPath.<Integer>read(invitees, "$.summary.pending")).isPositive();

        // 同一个种子生成同样的答卷。
        String again = text(send(post(API + "/demo"), Map.of("count", 60, "seed", 7)).andExpect(status().isCreated()));
        assertThat(JsonPath.<Map<String, Object>>read(again, "$.counts")).isEqualTo(JsonPath.<Map<String, Object>>read(created, "$.counts"));
    }

    @Test
    void countOutOfRangeIsRejected() throws Exception {
        send(post(API + "/demo"), Map.of("count", 5)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DEMO_COUNT_INVALID"));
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
