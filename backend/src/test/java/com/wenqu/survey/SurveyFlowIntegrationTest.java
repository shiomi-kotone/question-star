package com.wenqu.survey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * 问卷从创建、发布、填写到分析的端到端测试，需要真实 MySQL，用法同 ScaleApiIntegrationTest。
 * 每个测试创建自己的问卷，不依赖表里已有的数据。统计的期望值都是手算的，算式写在注释里。
 * <p>覆盖功能：NFR-04 可测试、ACC-03 匿名填写、EDT-16 编辑冲突提示。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class SurveyFlowIntegrationTest {

    private static final Path SAMPLE = Path.of("..", "protocol", "samples", "survey-ai-study.json");
    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private SurveyMapper surveyRows;

    @Test
    void draftIsVersionedCheckedAndPublished() throws Exception {
        long id = create("空白问卷");
        send(get(API + "/surveys/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("draft"))
                .andExpect(jsonPath("$.publishedVersion").value(nullValue()))
                .andExpect(jsonPath("$.fillCode").value(nullValue()))
                .andExpect(jsonPath("$.actions[0]").value("publish"));
        send(get(API + "/surveys/" + id + "/draft"))
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.definition.blocks[0].id").value("b_1"))
                .andExpect(jsonPath("$.definition.endings[0].id").value("end_done"));

        Map<String, Object> definition = sample();
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_CONFLICT"));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 1, "definition", List.of(1)))
                .andExpect(status().isBadRequest());
        send(get(API + "/surveys/" + id))
                .andExpect(jsonPath("$.title").value("大学生使用生成式 AI 学习情况调查"))
                .andExpect(jsonPath("$.kind").value("research"));

        send(post(API + "/surveys/" + id + "/check"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canPublish").value(true))
                .andExpect(jsonPath("$.paths[0].id").exists());
        send(get(API + "/surveys/" + id + "/preview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.definition.researchQuestions").exists())
                .andExpect(jsonPath("$.compiled.entry").exists());

        send(post(API + "/surveys/" + id + "/publish"), Map.of())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_WARNINGS_UNCONFIRMED"))
                .andExpect(jsonPath("$.details[0].severity").value("warning"));
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("collecting"))
                .andExpect(jsonPath("$.publishedVersion").value(1))
                .andExpect(jsonPath("$.fillCode").value(matchesPattern("[a-km-np-z2-9]{8}")))
                .andExpect(jsonPath("$.actions").value(hasItem("pause")));
        String code = fillCode(id);

        // 再发布一次：快照递增，状态和投放短码不变。
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publishedVersion").value(2))
                .andExpect(jsonPath("$.fillCode").value(code));
        send(get(API + "/surveys/" + id + "/versions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].number").value(2))
                .andExpect(jsonPath("$[1].number").value(1))
                .andExpect(jsonPath("$[0].publishedAt").value(matchesPattern(".*Z$")))
                .andExpect(jsonPath("$[0].responseCount").value(0));
    }

    @Test
    void schemaErrorsBlockPreviewAndPublish() throws Exception {
        long id = create("结构错误");
        Map<String, Object> broken = sample();
        broken.remove("flow");
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", broken)).andExpect(status().isOk());

        send(post(API + "/surveys/" + id + "/check"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canPublish").value(false))
                .andExpect(jsonPath("$.diagnostics[0].code").value("CHK-01"))
                .andExpect(jsonPath("$.diagnostics[0].severity").value("error"))
                .andExpect(jsonPath("$.diagnostics[0].location.kind").value("survey"))
                .andExpect(jsonPath("$.paths.length()").value(0))
                .andExpect(jsonPath("$.pathsTruncated").value(false));
        send(get(API + "/surveys/" + id + "/preview"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SURVEY_CHECK_FAILED"));
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SURVEY_CHECK_FAILED"))
                .andExpect(jsonPath("$.message").value(matchesPattern("问卷存在 \\d+ 个错误，暂时无法发布")))
                .andExpect(jsonPath("$.details[0].code").value("CHK-01"));
    }

    @Test
    void publicFormHidesResearchDetails() throws Exception {
        String code = fillCode(publishedSample());

        send(get(API + "/public/f/" + code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("open"))
                .andExpect(jsonPath("$.versionId").isNumber())
                .andExpect(jsonPath("$.compiled.entry").exists())
                .andExpect(jsonPath("$.definition.researchQuestions").doesNotExist())
                .andExpect(jsonPath("$.definition.extensions").doesNotExist())
                .andExpect(jsonPath("$.definition.blocks[?(@.id == 'b_usage')].items[*].origin").isEmpty())
                .andExpect(jsonPath("$.definition.blocks[?(@.id == 'b_usage')].items[*].rq").isEmpty())
                .andExpect(jsonPath("$.definition.blocks[?(@.id == 'b_usage')].items[*].tags").isEmpty())
                .andExpect(jsonPath("$.definition.blocks[?(@.id == 'b_usage')].items[*].props.expected").isEmpty())
                .andExpect(jsonPath("$.definition.blocks[?(@.id == 'b_profile')].items[0].whyAsked").exists());
        send(get(API + "/public/f/no-such-code"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FORM_NOT_FOUND"));
    }

    @Test
    void sameTokenResumesTheSameSession() throws Exception {
        String code = fillCode(publishedSample());
        String token = UUID.randomUUID().toString();

        Map<String, Object> first = start(code, token, Map.of("来源", "微信", "没有声明", "x"));
        send(put(API + "/public/sessions/" + token), Map.of("answers", Map.of("年级", "3")))
                .andExpect(status().isNoContent());
        Map<String, Object> second = start(code, token, Map.of());

        assertThat(second.get("sessionId")).isEqualTo(token);
        assertThat(second.get("assignments")).isEqualTo(first.get("assignments"));
        assertThat(second.get("answers")).isEqualTo(Map.of("年级", "3"));
        send(get(API + "/public/sessions/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("in_progress"))
                .andExpect(jsonPath("$.answers['年级']").value("3"));
        send(get(API + "/public/sessions/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SESSION_NOT_FOUND"));
    }

    @Test
    void evenGroupsStayBalanced() throws Exception {
        String code = fillCode(publishedSample());
        int a = 0;
        int b = 0;
        for (int i = 0; i < 6; i++) {
            if ("A".equals(group(reach(start(code, UUID.randomUUID().toString(), Map.of()))))) {
                a++;
            } else {
                b++;
            }
        }
        assertThat(a).isEqualTo(3);
        assertThat(b).isEqualTo(3);
    }

    /** LOG-15：开始作答时不分组，走到随机分组才分；没走到的人不分；已分的不再改；没请求过分配直接提交时由提交补上。 */
    @Test
    @SuppressWarnings("unchecked")
    void groupsAreAssignedOnlyWhenReached() throws Exception {
        String code = fillCode(publishedSample());
        Map<String, Object> session = start(code, UUID.randomUUID().toString(), Map.of());
        assertThat((Map<String, Object>) session.get("assignments")).doesNotContainKey("f_group");
        String assign = API + "/public/sessions/" + session.get("sessionId") + "/assign";

        send(post(assign), Map.of("answers", Map.of("知情同意", true, "年级", "3", "用过AI", false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignments.f_group").doesNotExist());
        String first = JsonPath.read(text(send(post(assign), Map.of("answers", Map.of("知情同意", true, "年级", "3", "用过AI", true)))
                .andExpect(status().isOk())), "$.assignments.f_group");
        assertThat(first).isIn("A", "B");
        send(post(assign), Map.of("answers", Map.of("知情同意", true, "年级", "3", "用过AI", true)))
                .andExpect(jsonPath("$.assignments.f_group").value(first));
        send(get(API + "/public/sessions/" + session.get("sessionId")))
                .andExpect(jsonPath("$.assignments.f_group").value(first));

        Map<String, Object> direct = start(code, UUID.randomUUID().toString(), Map.of());
        Map<String, Object> answers = new LinkedHashMap<>(usedAnswers(direct, "3", 9, "4"));
        answers.put("场景感受A", 4);
        answers.put("场景感受B", 4);
        send(post(API + "/public/sessions/" + direct.get("sessionId") + "/submit"), Map.of("answers", answers, "durationMs", 600000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("submitted"));
        send(get(API + "/public/sessions/" + direct.get("sessionId")))
                .andExpect(jsonPath("$.assignments.f_group").exists());

        send(post(assign.replace(String.valueOf(session.get("sessionId")), UUID.randomUUID().toString())), Map.of("answers", Map.of()))
                .andExpect(status().isNotFound());
        send(post(API + "/public/sessions/" + direct.get("sessionId") + "/assign"), Map.of("answers", Map.of()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SESSION_CLOSED"));
    }

    @Test
    void submitIsReplayedByTheServer() throws Exception {
        long id = publishedSample();
        String code = fillCode(id);
        String token = UUID.randomUUID().toString();
        Map<String, Object> session = reach(start(code, token, Map.of("来源", "微信", "没有声明", "x")));
        String submit = API + "/public/sessions/" + token + "/submit";

        Map<String, Object> missing = usedAnswers(session, "3", 9, "4");
        missing.remove("年级");
        send(post(submit), Map.of("answers", missing, "durationMs", 600000))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ANSWER_INVALID"))
                .andExpect(jsonPath("$.details[0].itemId").value("i_grade"));

        Map<String, Object> answers = usedAnswers(session, "3", 9, "4");
        send(post(submit), Map.of("answers", answers, "path", List.of("b_consent", "b_end"), "durationMs", 600000))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOGIC_MISMATCH"));

        // 没走到的题带着答案提交：会被丢弃。
        answers.put("未使用原因", "不应该保存");
        send(post(submit), Map.of("answers", answers, "path", usedPath(session), "durationMs", 600000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ending").value("end_done"))
                .andExpect(jsonPath("$.state").value("submitted"));

        // 重复提交返回第一次的结果，内容不同也不覆盖。
        send(post(submit), Map.of("answers", Map.of(), "durationMs", 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ending").value("end_done"))
                .andExpect(jsonPath("$.state").value("submitted"));
        send(put(API + "/public/sessions/" + token), Map.of("answers", Map.of()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SESSION_CLOSED"));

        long responseId = latestResponseId(id);
        send(get(API + "/responses/" + responseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers['年级']").value("3"))
                .andExpect(jsonPath("$.answers['未使用原因']").doesNotExist())
                .andExpect(jsonPath("$.hiddenFields['来源']").value("微信"))
                .andExpect(jsonPath("$.hiddenFields['没有声明']").doesNotExist())
                .andExpect(jsonPath("$.computed['实验分组']").value(group(session)))
                // (4 + 2 + (6 - 3)) / 3 = 3
                .andExpect(jsonPath("$.computed['依赖度得分']").value(3.0))
                .andExpect(jsonPath("$.ending").value("end_done"))
                .andExpect(jsonPath("$.path[0]").value("b_consent"))
                .andExpect(jsonPath("$.assignments.f_group").value(group(session)))
                .andExpect(jsonPath("$.versionNumber").value(1));
        send(get(API + "/surveys/" + id))
                .andExpect(jsonPath("$.responseCount").value(1));
    }

    @Test
    void wrongAttentionAnswerIsFlagged() throws Exception {
        long id = publishedSample();
        submitUsed(fillCode(id), "3", 8, "2", Map.of());

        send(get(API + "/surveys/" + id + "/responses"))
                .andExpect(jsonPath("$.items[0].state").value("flagged"))
                .andExpect(jsonPath("$.items[0].flags[0].code").value("SEC-05"));
    }

    @Test
    void decliningConsentStoresNoAnswers() throws Exception {
        long id = publishedSample();
        String code = fillCode(id);
        String token = UUID.randomUUID().toString();
        start(code, token, Map.of("来源", "微信"));
        send(put(API + "/public/sessions/" + token), Map.of("answers", Map.of("年级", "3")))
                .andExpect(status().isNoContent());

        send(post(API + "/public/sessions/" + token + "/submit"),
                Map.of("answers", Map.of("知情同意", false, "年级", "3"), "path", List.of("b_consent"), "durationMs", 3000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ending").value("end_declined"))
                .andExpect(jsonPath("$.state").value("abandoned"));

        long responseId = latestResponseId(id);
        send(get(API + "/responses/" + responseId))
                .andExpect(jsonPath("$.state").value("abandoned"))
                .andExpect(jsonPath("$.answers.length()").value(0))
                .andExpect(jsonPath("$.computed.length()").value(0))
                .andExpect(jsonPath("$.hiddenFields.length()").value(0));
        send(get(API + "/surveys/" + id + "/analysis/summary"))
                .andExpect(jsonPath("$.n").value(0));
    }

    @Test
    void statisticsMatchHandCalculation() throws Exception {
        long id = publishedSample();
        String code = fillCode(id);
        Map<String, Object> group3a = submitUsed(code, "3", 9, "4", Map.of("来源", "微信"));
        Map<String, Object> group3b = submitUsed(code, "3", 7, "4", Map.of());
        Map<String, Object> group4a = submitUsed(code, "4", 3, "4", Map.of());
        Map<String, Object> group4b = submitUsed(code, "4", 10, "4", Map.of());
        submitNotUsed(code, "1", 5);

        // 推荐度 9、7、3、10、5：均值 34/5 = 6.8，中位数 7；
        // 离差平方和 4.84 + 0.04 + 14.44 + 10.24 + 3.24 = 32.8，标准差 sqrt(32.8/4) = 2.86；
        // 推荐者 2（9、10），中立 1（7），贬损者 2（3、5），NPS = 0。
        send(get(API + "/surveys/" + id + "/analysis/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(5))
                .andExpect(jsonPath("$.versionNumber").value(1))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].numeric.mean").value(hasItem(6.8)))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].numeric.median").value(hasItem(7.0)))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].numeric.sd").value(hasItem(2.86)))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].nps.promoters").value(hasItem(2)))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].nps.passives").value(hasItem(1)))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].nps.detractors").value(hasItem(2)))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].nps.score").value(hasItem(0.0)))
                // 年级：大三 2/5 = 40%。
                .andExpect(jsonPath("$.results[?(@.code == '年级')].options[?(@.value == '3')].count").value(hasItem(2)))
                .andExpect(jsonPath("$.results[?(@.code == '年级')].options[?(@.value == '3')].percent").value(hasItem(40.0)))
                // 使用场景：回答过的 4 人都选了 code。
                .andExpect(jsonPath("$.results[?(@.code == '使用场景')].answered").value(hasItem(4)))
                .andExpect(jsonPath("$.results[?(@.code == '使用场景')].skipped").value(hasItem(1)))
                .andExpect(jsonPath("$.results[?(@.code == '使用场景')].options[?(@.value == 'code')].percent").value(hasItem(100.0)));

        // 年级 × 用过AI，去掉全零的行后是 [[2,0],[2,0],[0,1]]，n = 5。
        // 期望频数 [[1.6,0.4],[1.6,0.4],[0.8,0.2]]，
        // 卡方 = 0.1 + 0.4 + 0.1 + 0.4 + 0.8 + 3.2 = 5.0，df = 2，p = exp(-5/2) = 0.082085。
        String body = text(send(post(API + "/surveys/" + id + "/analysis/crosstab"), Map.of("row", "年级", "column", "用过AI"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("crosstab:年级:用过AI"))
                .andExpect(jsonPath("$.n").value(5))
                .andExpect(jsonPath("$.chiSquare").value(5.0))
                .andExpect(jsonPath("$.df").value(2))
                .andExpect(jsonPath("$.significant").value(false))
                .andExpect(jsonPath("$.lowExpected").value(true))
                .andExpect(jsonPath("$.cells[?(@.row == '3' && @.column == 'true')].count").value(hasItem(2)))
                .andExpect(jsonPath("$.cells[?(@.row == '3' && @.column == 'true')].rowPercent").value(hasItem(100.0))));
        assertThat(JsonPath.<Number>read(body, "$.pValue").doubleValue()).isCloseTo(Math.exp(-2.5), within(1e-9));

        // 分组的 saveAs 变量可以做交叉，人数按实际分配的结果算。
        long inA = List.of(group3a, group3b, group4a, group4b).stream().filter(session -> "A".equals(group(session))).count();
        String groups = text(send(post(API + "/surveys/" + id + "/analysis/crosstab"), Map.of("row", "实验分组", "column", "用过AI"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(4)));
        assertThat(JsonPath.<List<Integer>>read(groups, "$.cells[?(@.row == 'A' && @.column == 'true')].count")).containsExactly((int) inA);

        // 隐藏字段可以做交叉，没传的人用默认值。
        send(post(API + "/surveys/" + id + "/analysis/crosstab"), Map.of("row", "来源", "column", "用过AI"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cells[?(@.row == '微信' && @.column == 'true')].count").value(hasItem(1)))
                .andExpect(jsonPath("$.cells[?(@.row == '未知' && @.column == 'true')].count").value(hasItem(3)));

        for (String invalid : List.of("使用场景", "依赖度", "担忧", "依赖度得分", "不存在")) {
            send(post(API + "/surveys/" + id + "/analysis/crosstab"), Map.of("row", invalid, "column", "年级"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("CROSSTAB_INVALID"));
        }

        // 只看大三：推荐度 9、7，均值 8。
        send(get(API + "/surveys/" + id + "/analysis/summary").param("filter", "{年级} = \"3\""))
                .andExpect(jsonPath("$.n").value(2))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].numeric.mean").value(hasItem(8.0)));
        // 矩阵题按分值取值：依赖度.a 都是 4。
        send(get(API + "/surveys/" + id + "/analysis/summary").param("filter", "{依赖度.a} = 4 and {用过AI} = true"))
                .andExpect(jsonPath("$.n").value(4));
        send(post(API + "/surveys/" + id + "/analysis/crosstab"),
                Map.of("row", "年级", "column", "用过AI", "filter", "{年级} = \"4\""))
                .andExpect(jsonPath("$.n").value(2));
        send(get(API + "/surveys/" + id + "/analysis/summary").param("filter", "{年级} ="))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FILTER_INVALID"));
        send(get(API + "/surveys/" + id + "/responses").param("filter", "{年级} = \"4\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].versionNumber").value(1))
                .andExpect(jsonPath("$.items[0].answers['年级']").value("4"));

        // 把推荐度为 3 的答卷标记无效：9、7、10、5，均值 31/4 = 7.75。
        long invalidated = responseIdWithNps(id, 3);
        send(post(API + "/responses/" + invalidated + "/invalidate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("invalid"));
        send(post(API + "/responses/" + invalidated + "/invalidate"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESPONSE_INVALID_STATE"));
        send(get(API + "/surveys/" + id + "/analysis/summary"))
                .andExpect(jsonPath("$.n").value(4))
                .andExpect(jsonPath("$.results[?(@.code == '推荐度')].numeric.mean").value(hasItem(7.75)));
        send(post(API + "/responses/" + invalidated + "/restore"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("submitted"));
        send(post(API + "/responses/" + invalidated + "/restore"))
                .andExpect(status().isConflict());

        // 一份可疑答卷：默认计入，排除后不计入，恢复时回到可疑。
        submitUsed(code, "2", 6, "1", Map.of());
        send(get(API + "/surveys/" + id + "/analysis/summary")).andExpect(jsonPath("$.n").value(6));
        send(get(API + "/surveys/" + id + "/analysis/summary").param("excludeFlagged", "true")).andExpect(jsonPath("$.n").value(5));
        long flagged = responseIdWithNps(id, 6);
        send(post(API + "/responses/" + flagged + "/invalidate")).andExpect(status().isOk());
        send(post(API + "/responses/" + flagged + "/restore"))
                .andExpect(jsonPath("$.state").value("flagged"));

        // 再开始一份不提交：刚保存过，算填写中。完成 6，开始 7，6/7 = 85.7%。用时都是 600000。
        start(code, UUID.randomUUID().toString(), Map.of());
        send(get(API + "/surveys/" + id + "/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.started").value(7))
                .andExpect(jsonPath("$.submitted").value(5))
                .andExpect(jsonPath("$.flagged").value(1))
                .andExpect(jsonPath("$.active").value(1))
                .andExpect(jsonPath("$.dropped").value(0))
                .andExpect(jsonPath("$.declined").value(0))
                .andExpect(jsonPath("$.invalid").value(0))
                .andExpect(jsonPath("$.completionRate").value(85.7))
                .andExpect(jsonPath("$.medianDurationMs").value(600000))
                .andExpect(jsonPath("$.activeWindowMinutes").value(30));
        send(get(API + "/surveys/" + id + "/versions"))
                .andExpect(jsonPath("$[0].responseCount").value(6));
        send(get(API + "/surveys/" + id + "/responses").param("state", "in_progress"))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void repeatedDeviceIsFlaggedOnlyWhenNotAnonymous() throws Exception {
        Map<String, Object> confidential = sample();
        settings(confidential).put("anonymity", "confidential");
        long id = publish(confidential);
        String device = UUID.randomUUID().toString();

        Map<String, Object> first = startWithDevice(fillCode(id), device);
        finishUsed(first, "3", 9, "4").andExpect(jsonPath("$.state").value("submitted"));
        Map<String, Object> second = startWithDevice(fillCode(id), device);
        finishUsed(second, "3", 9, "4").andExpect(jsonPath("$.state").value("flagged"));
        send(get(API + "/surveys/" + id + "/responses"))
                .andExpect(jsonPath("$.items[0].flags[0].code").value("SEC-12"));

        long anonymous = publishedSample();
        finishUsed(startWithDevice(fillCode(anonymous), device), "3", 9, "4").andExpect(jsonPath("$.state").value("submitted"));
        finishUsed(startWithDevice(fillCode(anonymous), device), "3", 9, "4").andExpect(jsonPath("$.state").value("submitted"));
    }

    @Test
    void pausedSurveyKeepsStartedSessions() throws Exception {
        long id = publishedSample();
        String code = fillCode(id);
        Map<String, Object> started = start(code, UUID.randomUUID().toString(), Map.of());

        send(post(API + "/surveys/" + id + "/resume"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_INVALID_STATE"));
        send(post(API + "/surveys/" + id + "/pause"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("paused"))
                .andExpect(jsonPath("$.actions").value(hasItem("resume")))
                .andExpect(jsonPath("$.actions").value(not(hasItem("pause"))));
        send(get(API + "/public/f/" + code))
                .andExpect(jsonPath("$.status").value("paused"))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.definition").value(nullValue()))
                .andExpect(jsonPath("$.compiled").value(nullValue()))
                .andExpect(jsonPath("$.versionId").value(nullValue()));
        send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", UUID.randomUUID().toString(), "hidden", Map.of()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FORM_CLOSED"));
        finishUsed(started, "3", 9, "4").andExpect(status().isOk()).andExpect(jsonPath("$.state").value("submitted"));
        // 已经开始的会话在暂停时也能取回。
        start(code, (String) started.get("sessionId"), Map.of());

        send(post(API + "/surveys/" + id + "/resume")).andExpect(jsonPath("$.state").value("collecting"));
        send(post(API + "/surveys/" + id + "/end")).andExpect(jsonPath("$.state").value("ended"));
        send(get(API + "/public/f/" + code)).andExpect(jsonPath("$.status").value("ended"));
        send(post(API + "/surveys/" + id + "/reopen")).andExpect(jsonPath("$.state").value("collecting"));
    }

    @Test
    void trashFollowsTheStateDiagram() throws Exception {
        long id = publishedSample();
        String code = fillCode(id);
        String title = "回收站" + UUID.randomUUID();
        send(delete(API + "/surveys/" + id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_INVALID_STATE"));
        send(post(API + "/surveys/" + id + "/end")).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/archive")).andExpect(jsonPath("$.state").value("archived"));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", sample()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_INVALID_STATE"));

        send(delete(API + "/surveys/" + id)).andExpect(status().isNoContent());
        send(get(API + "/surveys/" + id)).andExpect(status().isNotFound());
        send(get(API + "/public/f/" + code)).andExpect(status().isNotFound());
        assertThat(ids(false)).doesNotContain(id);
        assertThat(ids(true)).contains(id);

        // 发布过的问卷恢复后是已结束。
        send(post(API + "/surveys/" + id + "/restore"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("ended"));
        send(post(API + "/surveys/" + id + "/restore")).andExpect(status().isConflict());
        assertThat(ids(false)).contains(id);

        long draft = create(title);
        send(delete(API + "/surveys/" + draft)).andExpect(status().isNoContent());
        send(post(API + "/surveys/" + draft + "/restore")).andExpect(jsonPath("$.state").value("draft"));
    }

    @Test
    void duplicateCopiesTheDraftOnly() throws Exception {
        long id = publishedSample();
        submitUsed(fillCode(id), "3", 9, "4", Map.of());

        String body = text(send(post(API + "/surveys/" + id + "/duplicate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("大学生使用生成式 AI 学习情况调查（副本）"))
                .andExpect(jsonPath("$.state").value("draft"))
                .andExpect(jsonPath("$.responseCount").value(0))
                .andExpect(jsonPath("$.fillCode").value(nullValue())));
        long copy = ((Number) JsonPath.read(body, "$.id")).longValue();
        send(get(API + "/surveys/" + copy + "/draft"))
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.definition.meta.title").value("大学生使用生成式 AI 学习情况调查（副本）"))
                .andExpect(jsonPath("$.definition.blocks[0].id").value("b_consent"));
    }

    @Test
    void otherUsersSurveysAreInvisible() throws Exception {
        SurveyRow row = new SurveyRow();
        row.setOwnerId(2L);
        row.setTitle("别人的问卷");
        row.setKind("survey");
        row.setState("draft");
        surveyRows.insert(row);

        send(get(API + "/surveys/" + row.getId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SURVEY_NOT_FOUND"));
        send(post(API + "/surveys/" + row.getId() + "/publish"), Map.of()).andExpect(status().isNotFound());
        send(get(API + "/surveys/" + row.getId() + "/responses")).andExpect(status().isNotFound());
        assertThat(ids(false)).doesNotContain(row.getId());
    }

    @Test
    void analysisNeedsAPublishedVersion() throws Exception {
        long id = create("没有发布");
        send(get(API + "/surveys/" + id + "/analysis/summary"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SURVEY_NOT_PUBLISHED"));
        send(get(API + "/surveys/" + id + "/analysis/summary").param("versionId", "999999999"))
                .andExpect(status().isNotFound());
        send(get(API + "/surveys/" + id + "/overview"))
                .andExpect(jsonPath("$.completionRate").value(nullValue()))
                .andExpect(jsonPath("$.medianDurationMs").value(nullValue()));
    }

    private long create(String title) throws Exception {
        String body = text(send(post(API + "/surveys"), Map.of("title", title, "kind", "survey"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value(title)));
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private long publishedSample() throws Exception {
        return publish(sample());
    }

    private long publish(Map<String, Object> definition) throws Exception {
        long id = create("待发布");
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return id;
    }

    private String fillCode(long id) throws Exception {
        return JsonPath.read(text(send(get(API + "/surveys/" + id))), "$.fillCode");
    }

    private Map<String, Object> start(String code, String token, Map<String, Object> hidden) throws Exception {
        return startBody(code, Map.of("clientToken", token, "hidden", hidden));
    }

    private Map<String, Object> startWithDevice(String code, String device) throws Exception {
        return startBody(code, Map.of("clientToken", UUID.randomUUID().toString(), "hidden", Map.of(), "deviceId", device));
    }

    private Map<String, Object> startBody(String code, Map<String, Object> request) throws Exception {
        String body = text(send(post(API + "/public/f/" + code + "/sessions"), request).andExpect(status().isOk()));
        return JsonPath.read(body, "$");
    }

    @SuppressWarnings("unchecked")
    private static String group(Map<String, Object> session) {
        return (String) ((Map<String, Object>) session.get("assignments")).get("f_group");
    }

    /** 走到随机分组时才分配（LOG-15）：像填写端一样，答完前两页后请服务端分配，返回带分配结果的会话。 */
    private Map<String, Object> reach(Map<String, Object> session) throws Exception {
        Map<String, Object> answers = Map.of("知情同意", true, "年级", "3", "用过AI", true);
        String body = text(send(post(API + "/public/sessions/" + session.get("sessionId") + "/assign"), Map.of("answers", answers))
                .andExpect(status().isOk()));
        Map<String, Object> reached = new LinkedHashMap<>(session);
        reached.put("assignments", JsonPath.read(body, "$.assignments"));
        return reached;
    }

    private static Map<String, Object> usedAnswers(Map<String, Object> session, String grade, int nps, String attention) {
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("知情同意", true);
        answers.put("年级", grade);
        answers.put("用过AI", true);
        answers.put("A".equals(group(session)) ? "场景感受A" : "场景感受B", 4);
        answers.put("使用场景", List.of("code"));
        answers.put("依赖度", Map.of("a", "4", "b", "2", "c", "3"));
        answers.put("注意力检验", attention);
        answers.put("推荐度", nps);
        return answers;
    }

    private static List<String> usedPath(Map<String, Object> session) {
        return List.of("b_consent", "b_profile", "A".equals(group(session)) ? "b_frame_a" : "b_frame_b", "b_usage", "b_end");
    }

    private Map<String, Object> submitUsed(String code, String grade, int nps, String attention, Map<String, Object> hidden) throws Exception {
        Map<String, Object> session = reach(start(code, UUID.randomUUID().toString(), hidden));
        finishUsed(session, grade, nps, attention).andExpect(status().isOk());
        return session;
    }

    private ResultActions finishUsed(Map<String, Object> started, String grade, int nps, String attention) throws Exception {
        Map<String, Object> session = group(started) == null ? reach(started) : started;
        return send(post(API + "/public/sessions/" + session.get("sessionId") + "/submit"),
                Map.of("answers", usedAnswers(session, grade, nps, attention), "path", usedPath(session), "durationMs", 600000));
    }

    private void submitNotUsed(String code, String grade, int nps) throws Exception {
        Map<String, Object> session = start(code, UUID.randomUUID().toString(), Map.of());
        Map<String, Object> answers = Map.of("知情同意", true, "年级", grade, "用过AI", false, "推荐度", nps);
        send(post(API + "/public/sessions/" + session.get("sessionId") + "/submit"),
                Map.of("answers", answers, "path", List.of("b_consent", "b_profile", "b_reason", "b_end"), "durationMs", 600000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("submitted"));
    }

    private long latestResponseId(long surveyId) throws Exception {
        return ((Number) JsonPath.read(text(send(get(API + "/surveys/" + surveyId + "/responses"))), "$.items[0].id")).longValue();
    }

    private long responseIdWithNps(long surveyId, int nps) throws Exception {
        List<Number> found = JsonPath.read(text(send(get(API + "/surveys/" + surveyId + "/responses"))), "$.items[?(@.answers['推荐度'] == " + nps + ")].id");
        assertThat(found).hasSize(1);
        return found.get(0).longValue();
    }

    private List<Long> ids(boolean trashed) throws Exception {
        List<Number> found = JsonPath.read(text(send(get(API + "/surveys").param("trashed", String.valueOf(trashed)).param("pageSize", "100"))), "$.items[*].id");
        return found.stream().map(Number::longValue).toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sample() throws IOException {
        return json.readValue(Files.readString(SAMPLE, StandardCharsets.UTF_8), Map.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> settings(Map<String, Object> definition) {
        return (Map<String, Object>) definition.get("settings");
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
