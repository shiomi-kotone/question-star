package com.wenqu.distribution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.wenqu.core.export.ResponseTable;
import com.wenqu.core.export.SpssSyntax;
import com.wenqu.core.importing.RosterImport;
import com.wenqu.core.survey.SurveyReader;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * 外部审查（docs/外部审查任务.md，2026-11-23）发现的问题的回归测试。复现代码来自审查报告，
 * 编号对应报告里的条目；修法改变了接口行为的地方，按修好以后的行为写（注释里说明）。需要真实 MySQL。
 * <p>覆盖功能：ACC-05 填写者身份认证、QT-24 隐藏字段、LOG-08 题组逻辑。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ExternalReviewRegressionTest {

    private static final String API = "/api/v1";
    private static final String WOMAN = "{性别} = \"女\"";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    /** 01：用链接名称做分支时，填写端拿到服务端定下的隐藏字段，按它走出和服务端相同的路径。 */
    @Test
    void sessionCarriesTheHiddenValuesUsedByServerLogic() throws Exception {
        var definition = new LinkedHashMap<>(definition());
        var blocks = new ArrayList<Object>((List<?>) definition.get("blocks"));
        blocks.add(Map.of("id", "b2", "title", "渠道专页", "visibleIf", "{渠道} = \"审查名单\"", "items", List.of(
                Map.of("id", "i2", "code", "感想", "type", "short_text", "title", "感想", "required", false))));
        definition.put("blocks", blocks);
        definition.put("flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "block", "block", "b2"),
                Map.of("type", "end", "ending", "end_ok")));
        long survey = published(definition);
        Roster roster = roster(survey, List.of("样本甲"));
        String token = token();
        send(post(roster.form() + "/sessions"), Map.of("clientToken", token, "invite", roster.invites().getFirst()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hidden.渠道").value("审查名单"));
        // 填写端按会话里的值走，路径是 [b1, b2]，和服务端重放一致。
        send(post(API + "/public/sessions/" + token + "/submit"),
                Map.of("answers", Map.of("性别", "女"), "path", List.of("b1", "b2"), "durationMs", 90000))
                .andExpect(status().isOk());
    }

    /** 02：名单的人凭回执码换设备：填写页带着会话打开表单，按续答规则放行；不带会话仍要个人码。 */
    @Test
    void rosterReceiptLeadsToAnOpenFillPage() throws Exception {
        var definition = new LinkedHashMap<>(definition());
        definition.put("settings", Map.of("anonymity", "confidential", "receipt", Map.of("enabled", true)));
        long survey = published(definition);
        Roster roster = roster(survey, List.of("样本甲"));
        String session = start(roster.form(), roster.invites().getFirst());
        String receipt = JsonPath.read(text(send(post(API + "/public/sessions/" + session + "/receipt"), null)
                .andExpect(status().isOk())), "$.code");
        String resume = text(send(post(API + "/public/sessions/resume"), Map.of("code", receipt))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sessionId").value(session)));
        String formCode = JsonPath.read(resume, "$.formCode");
        send(get(API + "/public/f/" + formCode).param("session", session), null).andExpect(jsonPath("$.status").value("open"));
        send(get(API + "/public/f/" + formCode), null).andExpect(jsonPath("$.status").value("invite_required"));
        // 别的投放的会话、不存在的会话不算数。
        send(get(API + "/public/f/" + formCode).param("session", token()), null).andExpect(jsonPath("$.status").value("invite_required"));
    }

    /** 05：不要求排完时，“至少排几个”超过选项数的必答排序题不能发布。 */
    @Test
    void compilerRejectsRequiredRankingWithUnreachableMinimum() throws Exception {
        var definition = new LinkedHashMap<>(definition());
        definition.put("blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                Map.of("id", "i1", "code", "排序", "type", "ranking", "title", "偏好排序", "required", true,
                        "props", Map.of("rankAll", false, "minRanked", 3, "choices", List.of(
                                Map.of("value", "a", "label", "甲"), Map.of("value", "b", "label", "乙"))))))));
        long survey = saveDraft(definition);
        send(post(survey(survey) + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isUnprocessableEntity());
    }

    /** 06：入口被配额筛掉的人留下记录：名单上算填完、不能再进，概览算到这个人。 */
    @Test
    void entryScreenOutFinishesTheInviteeAndCountsInOverview() throws Exception {
        long survey = published();
        Roster roster = roster(survey, List.of("样本甲", "样本乙"));
        quota(survey, "{渠道} = \"审查名单\"", 1).andExpect(status().isCreated());
        submit(start(roster.form(), roster.invites().get(0)), "女").andExpect(status().isOk());
        send(post(roster.form() + "/sessions"), Map.of("clientToken", token(), "invite", roster.invites().get(1)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_FULL"));

        assertAll(
                () -> send(get(roster.form()).param("invite", roster.invites().get(1)), null)
                        .andExpect(jsonPath("$.status").value("invite_used")),
                () -> send(get(survey(survey) + "/overview"), null)
                        .andExpect(jsonPath("$.screened").value(1)).andExpect(jsonPath("$.started").value(2)),
                () -> send(get(survey(survey) + "/quotas"), null).andExpect(jsonPath("$[0].screened").value(1)));
    }

    /** 07：用到题目的配额等题答了再判断，not ({性别} = "女") 不会在开始时就拦人。 */
    @Test
    void unansweredGenderDoesNotScreenOutAtStart() throws Exception {
        long survey = published();
        quota(survey, "not ({性别} = \"女\")", 1).andExpect(status().isCreated());
        submit(start(publicForm(survey), null), "男").andExpect(status().isOk());

        String session = start(publicForm(survey), null);
        // 翻页时性别还没答也不判断；答了男以后才筛掉。
        send(post(API + "/public/sessions/" + session + "/quota"), Map.of("answers", Map.of())).andExpect(jsonPath("$.screened").value(false));
        send(post(API + "/public/sessions/" + session + "/quota"), Map.of("answers", Map.of("性别", "男"))).andExpect(jsonPath("$.screened").value(true));
    }

    /** 08：作废期间新建的配额，答卷恢复后计入。 */
    @Test
    void restoredAnswerCountsForQuotaCreatedWhileInvalid() throws Exception {
        long survey = published();
        String session = start(publicForm(survey), null);
        submit(session, "女").andExpect(status().isOk());
        long id = jdbc.queryForObject("SELECT id FROM response WHERE client_token = ?", Long.class, session);
        send(post(API + "/responses/" + id + "/invalidate"), null).andExpect(status().isOk());
        quota(survey, WOMAN, 1).andExpect(status().isCreated()).andExpect(jsonPath("$.filled").value(0));
        send(post(API + "/responses/" + id + "/restore"), null).andExpect(status().isOk());

        send(get(survey(survey) + "/quotas"), null).andExpect(jsonPath("$[0].filled").value(1));
    }

    /** 09：结果不是真假值、两边类型对不上的条件不能保存。 */
    @Test
    void nonBooleanAndIllTypedQuotaConditionsAreRejected() throws Exception {
        long survey = published();
        assertAll(
                () -> quota(survey, "{性别}", 1).andExpect(status().isUnprocessableEntity()),
                () -> quota(survey, "{性别} = 2", 1).andExpect(status().isUnprocessableEntity()),
                () -> quota(survey, WOMAN, 1).andExpect(status().isCreated()));
    }

    /** 10：改了配额条件，作答中按旧条件拿到的放行资格作废。 */
    @Test
    void changingTheConditionRevokesOldAdmissions() throws Exception {
        long survey = published();
        long quota = JsonPath.<Number>read(text(quota(survey, WOMAN, 5).andExpect(status().isCreated())), "$.id").longValue();
        String session = start(publicForm(survey), null);
        send(post(API + "/public/sessions/" + session + "/quota"), Map.of("answers", Map.of("性别", "女"))).andExpect(jsonPath("$.screened").value(false));
        assertThat(jdbc.queryForObject("SELECT quota_admitted FROM response WHERE client_token = ?", String.class, session)).contains(String.valueOf(quota));

        send(patch(API + "/quotas/" + quota), Map.of("condition", "{性别} = \"男\"")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT quota_admitted FROM response WHERE client_token = ?", String.class, session)).isNull();
    }

    /** 15：和已有名单只差大小写的名字按已在名单里跳过，不报 500。 */
    @Test
    void caseEquivalentParticipantIsSkipped() throws Exception {
        Roster roster = roster(published(), List.of("StudentA"));
        send(post(API + "/distributions/" + roster.id() + "/invitees/text"), Map.of("text", "学号\nstudenta"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.added").value(0)).andExpect(jsonPath("$.skipped[0]").value("studenta"));
    }

    /** 16：填完的人不能停用；回复率的分子分母同一口径，不超过 100%。（报告的复现先停用填完的人，修好后这一步返回 409。） */
    @Test
    void finishedInviteeCannotBeRevokedAndRateStaysWithinBounds() throws Exception {
        long survey = published();
        Roster roster = roster(survey, List.of("样本甲", "样本乙"));
        for (String invite : roster.invites()) {
            submit(start(roster.form(), invite), "女").andExpect(status().isOk());
        }
        send(post(API + "/invitees/" + roster.ids().get(0) + "/revoke"), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVITE_FINISHED"));
        // 就算库里有“填完后又停用”的旧数据，也照样算在分母里。
        jdbc.update("UPDATE invitee SET revoked_at = NOW(3) WHERE id = ?", roster.ids().get(0));
        send(get(survey(survey) + "/distributions/compare"), null).andExpect(jsonPath("$.channels[1].responseRate").value(100.0));
    }

    /** 03：匿名问卷只把至少 5 人共有的名单取值带进答卷，一人一个的学号不带。 */
    @Test
    void anonymousRosterCarriesOnlyGroupLevelAttributes() throws Exception {
        var definition = new LinkedHashMap<>(definition());
        definition.put("settings", Map.of("anonymity", "anonymous"));
        definition.put("hiddenFields", List.of(Map.of("name", "班级", "source", "invite", "default", "未知"),
                Map.of("name", "学号", "source", "invite", "default", "未知")));
        long survey = published(definition);
        String created = text(send(post(survey(survey) + "/distributions"), Map.of("name", "匿名名单", "channel", "roster")));
        long id = JsonPath.<Number>read(created, "$.id").longValue();
        StringBuilder text = new StringBuilder("姓名\t班级\t学号\n");
        for (int i = 1; i <= 5; i++) {
            text.append("一班").append(i).append("\t一班\t2024").append(i).append('\n');
        }
        text.append("二班1\t二班\t20246\n");
        String imported = text(send(post(API + "/distributions/" + id + "/invitees/text"), Map.of("text", text.toString())));
        List<String> codes = JsonPath.read(imported, "$.roster.invitees[*].code");
        String form = API + "/public/f/" + JsonPath.read(created, "$.code");

        String inGroup = token();
        send(post(form + "/sessions"), Map.of("clientToken", inGroup, "invite", codes.getFirst()))
                .andExpect(jsonPath("$.hidden.班级").value("一班")).andExpect(jsonPath("$.hidden.学号").value("未知"));
        String alone = token();
        send(post(form + "/sessions"), Map.of("clientToken", alone, "invite", codes.getLast()))
                .andExpect(jsonPath("$.hidden.班级").value("未知"));
    }

    /** 21：CSV 引号里的中文逗号原样保留。 */
    @Test
    void quotedChineseCommaRemainsInTheAttribute() {
        var parsed = RosterImport.parseText("姓名,备注\n样本甲,\"甲，乙\"");
        assertThat(parsed.problems()).isEmpty();
        assertThat(parsed.rows().getFirst().attributes()).containsEntry("备注", "甲，乙");
    }

    /** 20：SPSS 值标签不在全角分号处切断。 */
    @Test
    void spssValueLabelKeepsFullWidthSemicolon() {
        var described = new ResponseTable.Table(List.of(new ResponseTable.Column("choice", "题目", "a=满意；但偏贵；b=不满意")),
                List.of(List.of("a"), List.of("b")));
        assertThat(SpssSyntax.write(described, "sample.csv", "审查").syntax()).contains("'a' '满意；但偏贵'").contains("'b' '不满意'");
        var structured = new ResponseTable.Table(List.of(new ResponseTable.Column("choice", "题目", "看不懂的说明", Map.of("a", "满意；但=偏贵"))),
                List.of(List.of("a")));
        assertThat(SpssSyntax.write(structured, "sample.csv", "审查").syntax()).contains("'a' '满意；但=偏贵'");
    }

    /** 18：和系统列同名的题目得到不同的 SPSS 变量名。 */
    @Test
    void spssAssignsDifferentNamesToMetadataAndAnIdenticallyNamedQuestion() {
        var definition = new LinkedHashMap<>(definition());
        definition.put("blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                Map.of("id", "i1", "code", "状态", "type", "short_text", "title", "当前状态")))));
        var table = ResponseTable.build(SurveyReader.read(definition), List.of(), List.of(), false);
        String syntax = SpssSyntax.write(table, "sample.csv", "审查").syntax();
        String variableList = syntax.substring(syntax.indexOf("/VARIABLES=\n"), syntax.indexOf("CACHE."));
        var statusNames = variableList.lines().map(String::strip).filter(line -> line.startsWith("状态"))
                .map(line -> line.split(" ")[0]).toList();
        assertThat(statusNames).hasSize(2).doesNotHaveDuplicates();
    }

    private record Roster(long id, String form, List<String> invites, List<Integer> ids) {}

    private Roster roster(long survey, List<String> names) throws Exception {
        String created = text(send(post(survey(survey) + "/distributions"), Map.of("name", "审查名单", "channel", "roster"))
                .andExpect(status().isCreated()));
        long id = JsonPath.<Number>read(created, "$.id").longValue();
        String imported = text(send(post(API + "/distributions/" + id + "/invitees/text"),
                Map.of("text", "姓名\n" + String.join("\n", names))).andExpect(status().isOk()));
        return new Roster(id, API + "/public/f/" + JsonPath.read(created, "$.code"),
                JsonPath.read(imported, "$.roster.invitees[*].code"), JsonPath.read(imported, "$.roster.invitees[*].id"));
    }

    private long published() throws Exception {
        return published(definition());
    }

    private static Map<String, Object> definition() {
        return Map.of("protocolVersion", "1.0", "meta", Map.of("title", "外审样本", "kind", "survey", "language", "zh-CN"),
                "settings", Map.of("anonymity", "confidential"), "hiddenFields", List.of(Map.of("name", "渠道", "source", "distribution")),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(Map.of("id", "i1", "code", "性别",
                        "type", "single_choice", "title", "性别", "required", true, "props", Map.of("choices",
                                List.of(Map.of("value", "女", "label", "女"), Map.of("value", "男", "label", "男"))))))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
    }

    private long saveDraft(Map<String, Object> definition) throws Exception {
        String created = text(send(post(API + "/surveys"), Map.of("title", "外审样本", "kind", "survey")).andExpect(status().isCreated()));
        long id = JsonPath.<Number>read(created, "$.id").longValue();
        String draft = text(send(get(survey(id) + "/draft"), null));
        send(put(survey(id) + "/draft"), Map.of("revision", JsonPath.<Integer>read(draft, "$.revision"), "definition", definition))
                .andExpect(status().isOk());
        return id;
    }

    private long published(Map<String, Object> definition) throws Exception {
        long id = saveDraft(definition);
        send(post(survey(id) + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        return id;
    }

    private ResultActions quota(long survey, String condition, int limit) throws Exception {
        return send(post(survey(survey) + "/quotas"), Map.of("name", "外审配额", "condition", condition, "limit", limit));
    }

    private ResultActions submit(String session, String gender) throws Exception {
        return send(post(API + "/public/sessions/" + session + "/submit"), Map.of("answers", Map.of("性别", gender), "durationMs", 90000));
    }

    private String publicForm(long survey) throws Exception {
        return API + "/public/f/" + JsonPath.read(text(send(get(survey(survey)), null)), "$.fillCode");
    }

    private String start(String form, String invite) throws Exception {
        String token = token();
        send(post(form + "/sessions"), invite == null ? Map.of("clientToken", token) : Map.of("clientToken", token, "invite", invite))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sessionId").value(token));
        return token;
    }

    private static String token() {
        return UUID.randomUUID().toString();
    }

    private static String survey(long id) {
        return API + "/surveys/" + id;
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
