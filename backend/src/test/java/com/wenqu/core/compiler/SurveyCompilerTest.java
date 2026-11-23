package com.wenqu.core.compiler;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.compiler.CompileReport.PathSummary;
import com.wenqu.core.compiler.Diagnostic.Severity;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.core.survey.TimingModel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** 验收标准：埋了错误的问卷都能被查出来，每条规则都有反例和正例。 */
class SurveyCompilerTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String PLAIN_META = """
            {"title": "测试问卷"}""";
    private static final String RESEARCH = """
            {"title": "测试问卷", "kind": "research"}""";
    private static final String NO_SETTINGS = "{}";
    private static final String ANONYMOUS = """
            {"anonymity": "anonymous"}""";
    private static final String END_OK = """
            [{"id": "end_ok", "title": "结束"}]""";
    private static final String RQ1 = """
            "researchQuestions": [{"id": "rq1", "text": "问题一"}]""";
    private static final String HAS_RQ1 = """
            "rq": ["rq1"]""";
    private static final String TITLE = "普通题干";
    /** 题干长度是耗时估算的输入，用数字串便于数字数。 */
    private static final String SIX = "一二三四五六";
    private static final String TWELVE = SIX + SIX;

    // ---------- 构造问卷 ----------

    private static String seq(String... parts) {
        return "[" + String.join(", ", parts) + "]";
    }

    private static String extras(String... fields) {
        return fields.length == 0 ? "" : ", " + String.join(", ", fields);
    }

    /** code 和 id 相同的题。fields 是追加的 JSON 字段。 */
    private static String titled(String id, String type, String title, boolean required, String... fields) {
        return """
                {"id": "%s", "code": "%s", "type": "%s", "title": "%s", "required": %s%s}"""
                .formatted(id, id, type, title, required, extras(fields));
    }

    private static String item(String id, String type, boolean required, String... fields) {
        return titled(id, type, TITLE, required, fields);
    }

    private static String num(String id, String... fields) {
        return item(id, "number", true, fields);
    }

    private static String optNum(String id, String... fields) {
        return item(id, "number", false, fields);
    }

    private static String text(String id, String... fields) {
        return item(id, "short_text", true, fields);
    }

    private static String choice(String id, String... fields) {
        List<String> all = new ArrayList<>(List.of(choices("a", "b")));
        all.addAll(List.of(fields));
        return item(id, "single_choice", true, all.toArray(String[]::new));
    }

    private static String matrix(String id) {
        return item(id, "matrix_single", true, """
                "props": {
                  "rows": [{"value": "a", "label": "甲"}, {"value": "b", "label": "乙"}],
                  "columns": [{"value": "1", "label": "低", "score": 1}, {"value": "2", "label": "高", "score": 2}]
                }""");
    }

    private static String choiceList(String... values) {
        List<String> options = new ArrayList<>();
        for (String value : values) {
            options.add("""
                    {"value": "%s", "label": "%s"}""".formatted(value, value));
        }
        return seq(options.toArray(String[]::new));
    }

    private static String choices(String... values) {
        return "\"props\": {\"choices\": " + choiceList(values) + "}";
    }

    private static String field(String name, String expression) {
        return "\"" + name + "\": " + JSON.writeValueAsString(expression);
    }

    private static String visibleIf(String expression) {
        return field("visibleIf", expression);
    }

    private static String requiredIf(String expression) {
        return field("requiredIf", expression);
    }

    private static String validation(String expression) {
        return "\"validations\": [{\"expr\": " + JSON.writeValueAsString(expression) + ", \"message\": \"不对\"}]";
    }

    private static String jump(String when, String kind, String id) {
        return "\"jumps\": [{\"when\": " + JSON.writeValueAsString(when) + """
                , "to": {"kind": "%s", "id": "%s"}}]""".formatted(kind, id);
    }

    private static String block(String id, String... items) {
        return """
                {"id": "%s", "title": "题组", "items": %s}""".formatted(id, seq(items));
    }

    private static String blockWith(String id, String field, String... items) {
        return """
                {"id": "%s", "title": "题组", %s, "items": %s}""".formatted(id, field, seq(items));
    }

    private static String fBlock(String id) {
        return """
                {"type": "block", "block": "%s"}""".formatted(id);
    }

    private static String fEnd(String ending) {
        return """
                {"type": "end", "ending": "%s"}""".formatted(ending);
    }

    private static String fEnd() {
        return fEnd("end_ok");
    }

    private static String fSet(String id, String name, String value) {
        return """
                {"type": "set", "id": "%s", "name": "%s", "value": %s}""".formatted(id, name, JSON.writeValueAsString(value));
    }

    private static String fBranch(String id, String when, String then) {
        return """
                {"type": "branch", "id": "%s", "when": %s, "then": %s}""".formatted(id, JSON.writeValueAsString(when), then);
    }

    private static String fBranch(String id, String when, String then, String otherwise) {
        return """
                {"type": "branch", "id": "%s", "when": %s, "then": %s, "else": %s}""".formatted(id, JSON.writeValueAsString(when), then, otherwise);
    }

    private static String arm(String value, String... flow) {
        return """
                {"value": "%s", "label": "%s组", "flow": %s}""".formatted(value, value, seq(flow));
    }

    private static String weightedArm(String value, int weight, String... flow) {
        return """
                {"value": "%s", "label": "%s组", "weight": %d, "flow": %s}""".formatted(value, value, weight, seq(flow));
    }

    /** extra 是放进随机节点的 JSON 字段，如 saveAs、balance。 */
    private static String fRandom(String id, String mode, String extra, String... arms) {
        return """
                {"type": "randomizer", "id": "%s", "mode": "%s"%s, "arms": %s}""".formatted(id, mode, extra, seq(arms));
    }

    private static String fShuffle(String id, String... arms) {
        return fRandom(id, "shuffle", "", arms);
    }

    private static String survey(String meta, String settings, String extra, String blocks, String flow, String endings) {
        String top = extra.isEmpty() ? "" : extra + ",";
        return """
                {
                  "protocolVersion": "1.0",
                  "meta": %s,
                  "settings": %s,
                  %s
                  "blocks": %s,
                  "flow": %s,
                  "endings": %s
                }""".formatted(meta, settings, top, blocks, flow, endings);
    }

    private static String survey(String blocks, String flow) {
        return survey(PLAIN_META, NO_SETTINGS, "", blocks, flow, END_OK);
    }

    private static String survey(String extra, String blocks, String flow) {
        return survey(PLAIN_META, NO_SETTINGS, extra, blocks, flow, END_OK);
    }

    /** 单题组 + 结束页。 */
    private static String one(String... items) {
        return oneWith(PLAIN_META, NO_SETTINGS, "", items);
    }

    private static String oneWith(String meta, String settings, String extra, String... items) {
        return survey(meta, settings, extra, seq(block("b1", items)), seq(fBlock("b1"), fEnd()), END_OK);
    }

    private static String variables(String... definitions) {
        return "\"variables\": " + seq(definitions);
    }

    private static String variable(String name, String type, String expression) {
        return """
                {"name": "%s", "type": "%s", "expr": %s}""".formatted(name, type, JSON.writeValueAsString(expression));
    }

    // ---------- 编译和断言 ----------

    @SuppressWarnings("unchecked")
    private static SurveyDefinition parse(String source) {
        return SurveyReader.read((Map<String, Object>) JSON.readValue(source, Map.class));
    }

    private static SurveyCompiler.Result compile(String source) {
        return compile(source, CompileOptions.defaults());
    }

    private static SurveyCompiler.Result compile(String source, CompileOptions options) {
        return new SurveyCompiler().compile(parse(source), options);
    }

    private static List<String> codes(SurveyCompiler.Result result) {
        return result.report().diagnostics().stream().map(Diagnostic::code).toList();
    }

    /** 每条诊断写成“编号 级别 kind:id#field”，用例按这个形式断言。 */
    private static List<String> keys(SurveyCompiler.Result result) {
        return result.report().diagnostics().stream().map(SurveyCompilerTest::key).toList();
    }

    private static String key(Diagnostic d) {
        Diagnostic.Location at = d.location();
        return d.code() + " " + d.severity() + " " + at.kind() + ":" + at.id() + (at.field() == null ? "" : "#" + at.field());
    }

    private static Diagnostic find(SurveyCompiler.Result result, String key) {
        assertThat(keys(result)).contains(key);
        return result.report().diagnostics().stream().filter(d -> key(d).equals(key)).findFirst().orElseThrow();
    }

    private static void assertSpan(Diagnostic diagnostic, int offset, int length) {
        assertThat(diagnostic.location().offset()).isEqualTo(offset);
        assertThat(diagnostic.location().length()).isEqualTo(length);
    }

    // ---------- 基线 ----------

    @Test
    void minimalSurveyHasNoDiagnostics() {
        SurveyCompiler.Result result = compile(one(num("q1")));
        assertThat(keys(result)).isEmpty();
        assertThat(result.compiled()).isNotNull();
    }

    // ---------- CHK-01 结构 ----------

    @Test
    void unknownQuestionTypeIsReported() {
        assertThat(keys(compile(one(item("q1", "magic", true))))).contains("CHK-01 ERROR item:q1");
    }

    @Test
    void emptyChoicesAreReported() {
        assertThat(keys(compile(one(item("q1", "single_choice", true, choices()))))).contains("CHK-01 ERROR item:q1#props");
    }

    @Test
    void duplicateChoiceValuesAreReported() {
        assertThat(keys(compile(one(item("q1", "single_choice", true, choices("a", "a")))))).contains("CHK-01 ERROR item:q1#props");
    }

    @Test
    void validChoicesAreNotReported() {
        assertThat(codes(compile(one(choice("q1"))))).doesNotContain("CHK-01");
    }

    @Test
    void answerableQuestionWithoutCodeIsReported() {
        String noCode = """
                {"id": "q1", "type": "number", "title": "普通题干", "required": true}""";
        assertThat(keys(compile(one(noCode)))).contains("CHK-01 ERROR item:q1");
    }

    @Test
    void noteDoesNotNeedACode() {
        String note = """
                {"id": "n1", "type": "note", "title": "说明"}""";
        assertThat(codes(compile(one(note, num("q1"))))).doesNotContain("CHK-01");
    }

    @Test
    void pickItemsBeyondItemCountIsReported() {
        String source = survey(seq(blockWith("b1", "\"pickItems\": 3", num("q1"), num("q2"))), seq(fBlock("b1"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-01 ERROR block:b1#pickItems");
    }

    @Test
    void pickItemsWithinItemCountIsNotReported() {
        String source = survey(seq(blockWith("b1", "\"pickItems\": 2", num("q1"), num("q2"))), seq(fBlock("b1"), fEnd()));
        assertThat(codes(compile(source))).doesNotContain("CHK-01");
    }

    private static String multiple(int min, int max) {
        return item("q1", "multiple_choice", true, """
                "props": {"choices": %s, "minSelected": %d, "maxSelected": %d}""".formatted(choiceList("a", "b", "c"), min, max));
    }

    @Test
    void minSelectedAboveMaxSelectedIsReported() {
        assertThat(keys(compile(one(multiple(3, 2))))).contains("CHK-01 ERROR item:q1#props");
    }

    @Test
    void minSelectedBelowMaxSelectedIsNotReported() {
        assertThat(codes(compile(one(multiple(1, 2))))).doesNotContain("CHK-01");
    }

    // ---------- CHK-02 表达式 ----------

    @Test
    void syntaxErrorPointsToTheCharacters() {
        SurveyCompiler.Result result = compile(one(num("q1"), num("q2", visibleIf("{q1} == 1"))));
        assertSpan(find(result, "CHK-02 ERROR item:q2#visibleIf"), 5, 2);
    }

    @Test
    void validExpressionIsNotReported() {
        assertThat(codes(compile(one(num("q1"), num("q2", visibleIf("{q1} = 1")))))).doesNotContain("CHK-02");
    }

    @Test
    void typeErrorPointsToTheExpression() {
        SurveyCompiler.Result result = compile(one(text("q1"), num("q2", visibleIf("{q1} = 1"))));
        Diagnostic diagnostic = find(result, "CHK-02 ERROR item:q2#visibleIf");
        assertSpan(diagnostic, 0, 8);
        assertThat(diagnostic.message()).contains("加引号");
    }

    @Test
    void conditionMustBeBooleanOnItems() {
        assertThat(keys(compile(one(num("q1"), num("q2", visibleIf("{q1} + 1")))))).contains("CHK-02 ERROR item:q2#visibleIf");
    }

    @Test
    void conditionMustBeBooleanOnJumps() {
        assertThat(keys(compile(one(num("q1", jump("{q1} + 1", "ending", "end_ok")), num("q2")))))
                .contains("CHK-02 ERROR item:q1#jumps[0]");
    }

    @Test
    void conditionMustBeBooleanOnBranches() {
        String source = survey(seq(block("b1", num("q1")), block("b2", num("q2"))),
                seq(fBlock("b1"), fBranch("f1", "{q1} + 1", seq(fBlock("b2"))), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-02 ERROR flow:f1#when");
    }

    @Test
    void declaredVariableTypeMustMatchItsExpression() {
        String source = survey(variables(variable("v", "number", "{q1}")), seq(block("b1", text("q1"))), seq(fBlock("b1"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-02 ERROR variable:v#expr");
    }

    @Test
    void matchingVariableTypeIsNotReported() {
        String source = survey(variables(variable("v", "number", "{q1} + 1")), seq(block("b1", num("q1"))), seq(fBlock("b1"), fEnd()));
        assertThat(codes(compile(source))).doesNotContain("CHK-02");
    }

    @Test
    void setWithDifferentTypesIsReported() {
        String source = survey(seq(block("b1", num("q1"))),
                seq(fBlock("b1"), fSet("s1", "x", "1"), fSet("s2", "x", "\"a\""), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-02 ERROR flow:s2#value");
    }

    @Test
    void setWithSameTypeIsNotReported() {
        String source = survey(seq(block("b1", num("q1"))),
                seq(fBlock("b1"), fSet("s1", "x", "1"), fSet("s2", "x", "{q1} + 1"), fEnd()));
        assertThat(codes(compile(source))).doesNotContain("CHK-02");
    }

    /** 表达式写错时要报 CHK-02，不能在常量折叠时崩溃。 */
    @ParameterizedTest
    @ValueSource(strings = {"nope(1)", "isEmpty()", "contains(1)", "if(true)", "len()", "round()"})
    void badConstantCallIsReportedInsteadOfCrashing(String expression) {
        assertThat(keys(compile(one(num("q1", visibleIf(expression)))))).contains("CHK-02 ERROR item:q1#visibleIf");
    }

    /** 全角数字不能让编译器抛出语法错误以外的异常。 */
    @Test
    void fullWidthDigitIsReportedInsteadOfCrashing() {
        assertThat(keys(compile(one(num("q1"), num("q2", visibleIf("{q1} = １")))))).contains("CHK-02 ERROR item:q2#visibleIf");
    }

    // ---------- CHK-03 引用 ----------

    @Test
    void unknownVariableIsReported() {
        SurveyCompiler.Result result = compile(one(num("q1", visibleIf("{nope} = 1"))));
        assertSpan(find(result, "CHK-03 ERROR item:q1#visibleIf"), 0, 6);
    }

    @Test
    void missingMatrixRowIsReported() {
        SurveyCompiler.Result result = compile(one(matrix("m"), num("q2", visibleIf("{m.z} = 1"))));
        assertThat(find(result, "CHK-03 ERROR item:q2#visibleIf").message()).contains("没有", "z");
    }

    @Test
    void existingMatrixRowIsNotReported() {
        assertThat(codes(compile(one(matrix("m"), num("q2", visibleIf("{m.a} = 1")))))).doesNotContain("CHK-03");
    }

    @Test
    void dotOnNonMatrixIsReported() {
        SurveyCompiler.Result result = compile(one(num("q1"), num("q2", visibleIf("{q1.a} = 1"))));
        assertThat(find(result, "CHK-03 ERROR item:q2#visibleIf").message()).contains("不是矩阵题");
    }

    @Test
    void duplicateItemIdIsReported() {
        String a = """
                {"id": "q1", "code": "a", "type": "number", "title": "普通题干", "required": true}""";
        String b = """
                {"id": "q1", "code": "b", "type": "number", "title": "普通题干", "required": true}""";
        assertThat(keys(compile(one(a, b)))).contains("CHK-03 ERROR item:q1");
    }

    @Test
    void duplicateBlockIdIsReported() {
        String source = survey(seq(block("b1", num("q1")), block("b1", num("q2"))), seq(fBlock("b1"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-03 ERROR block:b1");
    }

    @Test
    void duplicateEndingIdIsReported() {
        String endings = """
                [{"id": "end_ok", "title": "一"}, {"id": "end_ok", "title": "二"}]""";
        String source = survey(PLAIN_META, NO_SETTINGS, "", seq(block("b1", num("q1"))), seq(fBlock("b1"), fEnd()), endings);
        assertThat(keys(compile(source))).contains("CHK-03 ERROR ending:end_ok");
    }

    @Test
    void duplicateResearchQuestionIdIsReported() {
        String extra = """
                "researchQuestions": [{"id": "rq1", "text": "一"}, {"id": "rq1", "text": "二"}]""";
        assertThat(keys(compile(oneWith(PLAIN_META, NO_SETTINGS, extra, num("q1"))))).contains("CHK-03 ERROR rq:rq1");
    }

    @Test
    void duplicateVariableNameIsReported() {
        String extra = variables(variable("v", "number", "1"), variable("v", "number", "2"));
        assertThat(keys(compile(oneWith(PLAIN_META, NO_SETTINGS, extra, num("q1"))))).contains("CHK-03 ERROR variable:v");
    }

    @Test
    void duplicateQuestionCodeIsReported() {
        String a = """
                {"id": "q1", "code": "same", "type": "number", "title": "普通题干", "required": true}""";
        String b = """
                {"id": "q2", "code": "same", "type": "number", "title": "普通题干", "required": true}""";
        assertThat(keys(compile(one(a, b)))).contains("CHK-03 ERROR item:q2");
    }

    @Test
    void questionCodeCollidingWithVariableIsReported() {
        String extra = variables(variable("q1", "number", "1"));
        assertThat(keys(compile(oneWith(PLAIN_META, NO_SETTINGS, extra, num("q1"))))).contains("CHK-03 ERROR item:q1");
    }

    @Test
    void setNameCollidingWithQuestionIsReported() {
        String source = survey(seq(block("b1", num("q1"))), seq(fBlock("b1"), fSet("s1", "q1", "1"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-03 ERROR flow:s1#name");
    }

    @Test
    void unknownJumpTargetIsReported() {
        SurveyCompiler.Result result = compile(one(num("q1", jump("{q1} = 1", "item", "nope")), num("q2")));
        assertThat(find(result, "CHK-03 ERROR item:q1#jumps[0]").message()).contains("不存在");
    }

    @Test
    void jumpTargetOutsideTheFlowIsReported() {
        String source = survey(seq(block("b1", num("q1", jump("{q1} = 1", "block", "b2")), num("q3")), block("b2", num("q2"))),
                seq(fBlock("b1"), fEnd()));
        assertThat(find(compile(source), "CHK-03 ERROR item:q1#jumps[0]").message()).contains("没有放进流程");
    }

    @Test
    void validJumpTargetIsNotReported() {
        assertThat(codes(compile(one(num("q1", jump("{q1} = 1", "ending", "end_ok")), num("q2"))))).doesNotContain("CHK-03");
    }

    @Test
    void flowReferencingUnknownBlockIsReported() {
        String source = survey(seq(block("b1", num("q1"))), seq(fBlock("nope"), fBlock("b1"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-03 ERROR block:nope");
    }

    @Test
    void flowReferencingUnknownEndingIsReported() {
        String source = survey(seq(block("b1", num("q1"))), seq(fBlock("b1"), fEnd("nope")));
        assertThat(keys(compile(source))).contains("CHK-03 ERROR ending:nope");
    }

    @Test
    void blockAppearingTwiceInTheFlowIsReported() {
        String source = survey(seq(block("b1", num("q1"))), seq(fBlock("b1"), fBlock("b1"), fEnd()));
        assertThat(find(compile(source), "CHK-03 ERROR block:b1").message()).contains("多次");
    }

    // ---------- CHK-04 前向引用 ----------

    @Test
    void referenceToALaterQuestionIsReported() {
        assertThat(keys(compile(one(num("q1", visibleIf("{q2} = 1")), num("q2"))))).contains("CHK-04 ERROR item:q1#visibleIf");
    }

    @Test
    void referenceToAnEarlierQuestionIsNotReported() {
        assertThat(codes(compile(one(num("q1"), num("q2", visibleIf("{q1} = 1")))))).doesNotContain("CHK-04");
    }

    @Test
    void visibleIfReferencingItsOwnQuestionIsReported() {
        assertThat(keys(compile(one(num("q1", visibleIf("{q1} = 1")))))).contains("CHK-04 ERROR item:q1#visibleIf");
    }

    @Test
    void jumpReferencingItsOwnQuestionIsNotReported() {
        assertThat(codes(compile(one(num("q1", jump("{q1} = 1", "ending", "end_ok")), num("q2"))))).doesNotContain("CHK-04");
    }

    @Test
    void blockConditionReferencingItsOwnQuestionIsReported() {
        String source = survey(seq(blockWith("b1", visibleIf("{q1} = 1"), num("q1"))), seq(fBlock("b1"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-04 ERROR block:b1#visibleIf");
    }

    @Test
    void branchReferencingALaterQuestionIsReported() {
        String source = survey(seq(block("b1", num("q1")), block("b2", num("q2"))),
                seq(fBranch("f1", "{q2} = 1", seq(fBlock("b1"))), fBlock("b2"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-04 ERROR flow:f1#when");
    }

    // ---------- CHK-05 可达性 ----------

    @Test
    void questionsInAnAlwaysFalseBranchAreUnreachable() {
        String source = survey(seq(block("b1", num("q1")), block("b2", num("q2"))),
                seq(fBlock("b1"), fBranch("f1", "1 = 2", seq(fBlock("b2"))), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-05 ERROR block:b2").doesNotContain("CHK-05 ERROR block:b1");
    }

    @Test
    void elseSideOfAnAlwaysTrueBranchIsUnreachable() {
        String source = survey(seq(block("b1", num("q1")), block("b2", num("q2")), block("b3", num("q3"))),
                seq(fBlock("b1"), fBranch("f1", "1 = 1", seq(fBlock("b2")), seq(fBlock("b3"))), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-05 ERROR block:b3").doesNotContain("CHK-05 ERROR block:b2");
    }

    @Test
    void blockOutsideTheFlowIsReported() {
        String source = survey(seq(block("b1", num("q1")), block("b2", num("q2"))), seq(fBlock("b1"), fEnd()));
        assertThat(find(compile(source), "CHK-05 ERROR block:b2").message()).contains("没有放进流程");
    }

    @Test
    void alwaysTrueJumpMakesFollowingQuestionsUnreachable() {
        SurveyCompiler.Result result = compile(one(num("q1", jump("1 = 1", "ending", "end_ok")), num("q2")));
        assertThat(keys(result)).contains("CHK-05 ERROR item:q2").doesNotContain("CHK-05 ERROR item:q1");
    }

    @Test
    void conditionalBranchAndJumpKeepEverythingReachable() {
        String source = survey(seq(block("b1", num("q1", jump("{q1} = 9", "ending", "end_ok"))), block("b2", num("q2"))),
                seq(fBlock("b1"), fBranch("f1", "{q1} = 1", seq(fBlock("b2"))), fEnd()));
        assertThat(codes(compile(source))).doesNotContain("CHK-05");
    }

    private static final String TWO_ENDINGS = """
            [{"id": "end_ok", "title": "结束"}, {"id": "end_x", "title": "另一个"}]""";

    @Test
    void unusedEndingIsAWarning() {
        String source = survey(PLAIN_META, NO_SETTINGS, "", seq(block("b1", num("q1"))), seq(fBlock("b1"), fEnd()), TWO_ENDINGS);
        assertThat(keys(compile(source))).contains("CHK-05 WARNING ending:end_x");
    }

    @Test
    void endingUsedByAJumpIsNotReported() {
        String source = survey(PLAIN_META, NO_SETTINGS, "", seq(block("b1", num("q1", jump("{q1} = 1", "ending", "end_x")), num("q2"))),
                seq(fBlock("b1"), fEnd()), TWO_ENDINGS);
        assertThat(codes(compile(source))).doesNotContain("CHK-05");
    }

    // ---------- CHK-06 循环 ----------

    @Test
    void jumpBackToAnEarlierQuestionIsACycle() {
        SurveyCompiler.Result result = compile(one(num("q1"), num("q2", jump("{q2} = 1", "item", "q1"))));
        assertThat(keys(result)).contains("CHK-06 ERROR item:q2");
        assertThat(result.report().paths()).isEmpty();
    }

    @Test
    void jumpToItselfIsACycle() {
        assertThat(keys(compile(one(num("q1", jump("{q1} = 1", "item", "q1")))))).contains("CHK-06 ERROR item:q1");
    }

    @Test
    void forwardJumpIsNotACycle() {
        assertThat(codes(compile(one(num("q1", jump("{q1} = 1", "item", "q3")), num("q2"), num("q3"))))).doesNotContain("CHK-06");
    }

    @Test
    void mutuallyDependentVariablesAreReported() {
        String extra = variables(variable("a", "number", "{b} + 1"), variable("b", "number", "{a} + 1"));
        assertThat(keys(compile(oneWith(PLAIN_META, NO_SETTINGS, extra, num("q1")))))
                .contains("CHK-06 ERROR variable:a#expr", "CHK-06 ERROR variable:b#expr");
    }

    @Test
    void chainedVariablesAreNotReported() {
        String extra = variables(variable("b", "number", "{a} + 1"), variable("a", "number", "{q1} + 1"));
        assertThat(codes(compile(oneWith(PLAIN_META, NO_SETTINGS, extra, num("q1"))))).doesNotContain("CHK-06");
    }

    // ---------- CHK-07 终点 ----------

    @Test
    void flowWithoutEndIsReported() {
        assertThat(keys(compile(survey(seq(block("b1", num("q1"))), seq(fBlock("b1")))))).contains("CHK-07 ERROR item:q1");
    }

    @Test
    void emptyFlowIsReported() {
        assertThat(keys(compile(survey(seq(block("b1", num("q1"))), seq())))).contains("CHK-07 ERROR survey:flow");
    }

    @Test
    void elseSideWithoutEndIsReported() {
        String source = survey(seq(block("b1", num("q1")), block("b2", num("q2"))),
                seq(fBlock("b1"), fBranch("f1", "{q1} = 1", seq(fEnd()), seq(fBlock("b2")))));
        assertThat(keys(compile(source))).contains("CHK-07 ERROR item:q2");
    }

    @Test
    void branchWithoutElseAtTheEndOfFlowIsReported() {
        String source = survey(seq(block("b1", num("q1"))), seq(fBlock("b1"), fBranch("f1", "{q1} = 1", seq(fEnd()))));
        assertThat(keys(compile(source))).contains("CHK-07 ERROR flow:f1");
    }

    @Test
    void endAfterTheBranchCoversEveryPath() {
        String source = survey(seq(block("b1", num("q1")), block("b2", num("q2"))),
                seq(fBlock("b1"), fBranch("f1", "{q1} = 1", seq(fBlock("b2"))), fEnd()));
        assertThat(codes(compile(source))).doesNotContain("CHK-07");
    }

    @Test
    void endOnBothSidesOfTheBranchCoversEveryPath() {
        String source = survey(seq(block("b1", num("q1"))), seq(fBlock("b1"), fBranch("f1", "{q1} = 1", seq(fEnd()), seq(fEnd()))));
        assertThat(codes(compile(source))).doesNotContain("CHK-07");
    }

    // ---------- CHK-10 矛盾条件 ----------

    @Test
    void alwaysTrueVisibleIfIsReported() {
        assertThat(keys(compile(one(num("q1", visibleIf("1 = 1")))))).contains("CHK-10 WARNING item:q1#visibleIf");
    }

    @Test
    void alwaysFalseJumpIsReported() {
        assertThat(keys(compile(one(num("q1", jump("1 = 2", "ending", "end_ok")), num("q2"))))).contains("CHK-10 WARNING item:q1#jumps[0]");
    }

    @Test
    void alwaysTrueBranchIsReported() {
        String source = survey(seq(block("b1", num("q1")), block("b2", num("q2"))),
                seq(fBlock("b1"), fBranch("f1", "true", seq(fBlock("b2"))), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-10 WARNING flow:f1#when");
    }

    @Test
    void contradictoryConditionIsReported() {
        assertThat(keys(compile(one(num("q1"), num("q2", visibleIf("{q1} = 1 and {q1} = 2")))))).contains("CHK-10 WARNING item:q2#visibleIf");
    }

    @Test
    void ordinaryConditionsAreNotReported() {
        assertThat(codes(compile(one(num("q1"), num("q2", visibleIf("{q1} = 1 and {q1} = 1")), num("q3", visibleIf("{q1} = 2"))))))
                .doesNotContain("CHK-10");
    }

    // ---------- CHK-11 空值 ----------

    private static String oneBranchOnly(String laterItem) {
        return survey(seq(block("b1", num("q1")), block("b2", num("q2")), block("b3", laterItem)),
                seq(fBlock("b1"), fBranch("f1", "{q1} = 1", seq(fBlock("b2"))), fBlock("b3"), fEnd()));
    }

    @Test
    void referenceToOptionalQuestionIsReported() {
        assertThat(keys(compile(one(optNum("q1"), num("q2", visibleIf("{q1} = 1")))))).contains("CHK-11 WARNING item:q2#visibleIf");
    }

    @Test
    void referenceToQuestionAnsweredInOneBranchIsReported() {
        SurveyCompiler.Result result = compile(oneBranchOnly(num("q3", visibleIf("{q2} = 1"))));
        assertThat(keys(result)).contains("CHK-11 WARNING item:q3#visibleIf");
        assertThat(codes(result)).doesNotContain("CHK-04");
    }

    @Test
    void referenceToConditionalQuestionIsReported() {
        assertThat(keys(compile(one(num("q1"), num("q2", visibleIf("{q1} = 1")), num("q3", visibleIf("{q2} = 1"))))))
                .contains("CHK-11 WARNING item:q3#visibleIf")
                .doesNotContain("CHK-11 WARNING item:q2#visibleIf");
    }

    @Test
    void referenceToQuestionSkippedByJumpIsReported() {
        assertThat(keys(compile(one(num("q1", jump("{q1} = 1", "item", "q3")), num("q2"), num("q3", visibleIf("{q2} = 1"))))))
                .contains("CHK-11 WARNING item:q3#visibleIf");
    }

    @Test
    void referenceToQuestionInConditionalBlockIsReported() {
        String source = survey(seq(block("b1", num("q1")), blockWith("b2", visibleIf("{q1} = 1"), num("q2")), block("b3", num("q3", visibleIf("{q2} = 1")))),
                seq(fBlock("b1"), fBlock("b2"), fBlock("b3"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-11 WARNING item:q3#visibleIf");
    }

    @Test
    void referenceToRequiredUnconditionalQuestionIsNotReported() {
        assertThat(codes(compile(one(num("q1"), num("q2", visibleIf("{q1} = 1")))))).doesNotContain("CHK-11");
    }

    @Test
    void referenceInsideIsEmptyIsNotReported() {
        assertThat(codes(compile(one(optNum("q1"), num("q2", visibleIf("isEmpty({q1})")))))).doesNotContain("CHK-11");
    }

    /** 同一个表达式用 isEmpty 判断过这个变量，就算作者已经处理了，结果不随写法顺序变化。 */
    @ParameterizedTest
    @ValueSource(strings = {"{q1} = 1 or isEmpty({q1})", "isEmpty({q1}) or {q1} = 1", "not isEmpty({q1}) and {q1} > 1"})
    void referenceCheckedByIsEmptyInSameExpressionIsNotReported(String expression) {
        assertThat(codes(compile(one(optNum("q1"), num("q2", visibleIf(expression)))))).doesNotContain("CHK-11");
    }

    @Test
    void variableDependingOnPartiallyAnsweredQuestionIsReported() {
        String source = survey(variables(variable("v", "number", "{q2} + 1")),
                seq(block("b1", num("q1")), block("b2", num("q2")), block("b3", num("q3", visibleIf("{v} > 0")))),
                seq(fBlock("b1"), fBranch("f1", "{q1} = 1", seq(fBlock("b2"))), fBlock("b3"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-11 WARNING item:q3#visibleIf");
    }

    @Test
    void variableDependingOnAnsweredQuestionIsNotReported() {
        String extra = variables(variable("v", "number", "{q1} + 1"));
        assertThat(codes(compile(oneWith(PLAIN_META, NO_SETTINGS, extra, num("q1"), num("q2", visibleIf("{v} > 0")))))).doesNotContain("CHK-11");
    }

    @Test
    void jumpReferencingOwnOptionalAnswerIsNotReported() {
        assertThat(codes(compile(one(optNum("q1", jump("{q1} = 1", "ending", "end_ok")), num("q2"))))).doesNotContain("CHK-11");
    }

    @Test
    void validationReferencingOwnOptionalAnswerIsNotReported() {
        assertThat(codes(compile(one(optNum("q1", validation("{q1} > 0")))))).doesNotContain("CHK-11");
    }

    @Test
    void validationReferencingAnotherOptionalQuestionIsReported() {
        assertThat(keys(compile(one(optNum("q1"), num("q2", validation("{q2} > {q1}")))))).contains("CHK-11 WARNING item:q2#validations[0]");
    }

    @Test
    void hiddenFieldIsNotReported() {
        String extra = """
                "hiddenFields": [{"name": "来源", "source": "url"}]""";
        SurveyCompiler.Result result = compile(oneWith(PLAIN_META, NO_SETTINGS, extra, num("q1", visibleIf("{来源} = \"群\""))));
        assertThat(codes(result)).doesNotContain("CHK-11", "CHK-04");
    }

    private static String shuffled(String first, String second, String after) {
        return survey(seq(block("b1", first), block("b2", second), block("b3", after)),
                seq(fShuffle("g", arm("A", fBlock("b1")), arm("B", fBlock("b2"))), fBlock("b3"), fEnd()));
    }

    @Test
    void referenceToLaterListedShuffledSiblingIsChk11NotChk04() {
        SurveyCompiler.Result result = compile(shuffled(num("q1", visibleIf("{q2} = 1")), num("q2"), num("q3")));
        assertThat(keys(result)).contains("CHK-11 WARNING item:q1#visibleIf");
        assertThat(codes(result)).doesNotContain("CHK-04");
    }

    @Test
    void referenceToEarlierListedShuffledSiblingIsReported() {
        assertThat(keys(compile(shuffled(num("q1"), num("q2", visibleIf("{q1} = 1")), num("q3")))))
                .contains("CHK-11 WARNING item:q2#visibleIf");
    }

    @Test
    void afterAShuffleEveryArmHasBeenAnswered() {
        assertThat(codes(compile(shuffled(num("q1"), num("q2"), num("q3", visibleIf("{q1} = 1 and {q2} = 1")))))).doesNotContain("CHK-11");
    }

    private static final String SAVE_GROUP = """
            , "saveAs": "分组\"""";

    private static String assigned(String before, String after) {
        return survey(seq(block("b0", before), block("b1", num("q1")), block("b2", num("q2")), block("b3", after)),
                seq(fBlock("b0"), fRandom("g", "assign", SAVE_GROUP, arm("A", fBlock("b1")), arm("B", fBlock("b2"))), fBlock("b3"), fEnd()));
    }

    @Test
    void assignSaveAsIsAvailableAfterTheRandomizer() {
        SurveyCompiler.Result result = compile(assigned(num("q0"), num("q3", visibleIf("{分组} = \"A\""))));
        assertThat(codes(result)).doesNotContain("CHK-11", "CHK-04");
    }

    @Test
    void assignSaveAsIsNotAvailableBeforeTheRandomizer() {
        assertThat(keys(compile(assigned(num("q0", visibleIf("{分组} = \"A\"")), num("q3"))))).contains("CHK-04 ERROR item:q0#visibleIf");
    }

    @Test
    void questionInOneAssignedArmIsReported() {
        assertThat(keys(compile(assigned(num("q0"), num("q3", visibleIf("{q1} = 1")))))).contains("CHK-11 WARNING item:q3#visibleIf");
    }

    // ---------- CHK-16 匿名承诺 ----------

    private static String anonymous(String item) {
        return oneWith(PLAIN_META, ANONYMOUS, "", item);
    }

    @Test
    void anonymousSurveyAskingForPhoneInTitleIsReported() {
        assertThat(keys(compile(anonymous(titled("q1", "short_text", "你的手机号是？", true))))).contains("CHK-16 WARNING item:q1");
    }

    @Test
    void anonymousSurveyWithPhoneFormatIsReported() {
        assertThat(keys(compile(anonymous(text("q1", "\"props\": {\"format\": \"phone\"}"))))).contains("CHK-16 WARNING item:q1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"device", "account"})
    void anonymousSurveyWithIdentifyingRepeatLimitIsReported(String limit) {
        SurveyCompiler.Result result = compile(anonymous(num("q1")), CompileOptions.defaults().withRepeatLimits(Set.of(limit)));
        assertThat(keys(result)).contains("CHK-16 WARNING survey:settings.anonymity");
    }

    @Test
    void anonymousSurveyWithoutIdentityIsNotReported() {
        assertThat(codes(compile(anonymous(num("q1"))))).doesNotContain("CHK-16");
    }

    @Test
    void nonAnonymousSurveyIsNotReported() {
        String settings = """
                {"anonymity": "named"}""";
        String source = oneWith(PLAIN_META, settings, "", titled("q1", "short_text", "你的手机号是？", true));
        assertThat(codes(compile(source, CompileOptions.defaults().withRepeatLimits(Set.of("device", "account"))))).doesNotContain("CHK-16");
    }

    // ---------- RES-03 研究问题 ----------

    private static String research(String... items) {
        return oneWith(RESEARCH, NO_SETTINGS, RQ1, items);
    }

    @Test
    void orphanQuestionInResearchSurveyIsReported() {
        assertThat(keys(compile(research(num("q1"), num("q2", HAS_RQ1))))).contains("RES-03 WARNING item:q1#rq").doesNotContain("RES-03 WARNING item:q2#rq");
    }

    @Test
    void questionReferencedByExpressionIsNotAnOrphan() {
        assertThat(codes(compile(research(num("q1"), num("q2", HAS_RQ1, visibleIf("{q1} = 1")))))).doesNotContain("RES-03");
    }

    @Test
    void consentIsNotAnOrphan() {
        assertThat(codes(compile(research(item("c", "consent", true), num("q2", HAS_RQ1))))).doesNotContain("RES-03");
    }

    @Test
    void attentionCheckIsNotAnOrphan() {
        assertThat(codes(compile(research(num("q1", "\"tags\": [\"attention-check\"]"), num("q2", HAS_RQ1))))).doesNotContain("RES-03");
    }

    @Test
    void backgroundQuestionIsNotAnOrphan() {
        assertThat(codes(compile(research(num("q1", "\"tags\": [\"background\"]"), num("q2", HAS_RQ1))))).doesNotContain("RES-03");
    }

    @Test
    void researchQuestionWithoutItemsIsReported() {
        String extra = """
                "researchQuestions": [{"id": "rq1", "text": "一"}, {"id": "rq2", "text": "二"}]""";
        assertThat(keys(compile(oneWith(RESEARCH, NO_SETTINGS, extra, num("q1", HAS_RQ1)))))
                .contains("RES-03 WARNING rq:rq2")
                .doesNotContain("RES-03 WARNING rq:rq1");
    }

    @Test
    void nonResearchSurveyIsNotReported() {
        assertThat(codes(compile(oneWith(PLAIN_META, NO_SETTINGS, RQ1, num("q1"))))).doesNotContain("RES-03");
    }

    // ---------- CHK-19 写法 ----------

    private static final String WORDING_KEY = "CHK-19 HINT item:q1#title";

    @ParameterizedTest
    @ValueSource(strings = {"难道你不想提高成绩吗", "众所周知学习很重要", "显然这门课很有用"})
    void leadingWordingIsAHint(String title) {
        assertThat(keys(compile(one(titled("q1", "short_text", title, true))))).contains(WORDING_KEY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"我不是不喜欢这门课", "我不得不使用这个工具"})
    void doubleNegativeIsAHint(String title) {
        assertThat(keys(compile(one(titled("q1", "short_text", title, true))))).contains(WORDING_KEY);
    }

    @Test
    void doubleBarreledRatingIsAHint() {
        assertThat(keys(compile(one(titled("q1", "likert", "老师的讲解和作业都很清楚", true))))).contains(WORDING_KEY);
    }

    @Test
    void conjunctionInNonRatingQuestionIsNotReported() {
        assertThat(codes(compile(one(titled("q1", "short_text", "你的专业和年级", true))))).doesNotContain("CHK-19");
    }

    private static String labeled(String... labels) {
        return titled("q1", "single_choice", TITLE, true, choices(labels));
    }

    @Test
    void unbalancedOptionsAreAHint() {
        assertThat(keys(compile(one(labeled("非常满意", "满意", "一般", "不满意"))))).contains(WORDING_KEY);
    }

    @Test
    void balancedOptionsAreNotReported() {
        assertThat(codes(compile(one(labeled("满意", "一般", "不满意"))))).doesNotContain("CHK-19");
    }

    @Test
    void overlappingRangesAreAHint() {
        SurveyCompiler.Result result = compile(one(labeled("0-2次", "2-4次")));
        assertThat(find(result, WORDING_KEY).message()).contains("重叠");
    }

    @Test
    void gapBetweenRangesIsAHint() {
        SurveyCompiler.Result result = compile(one(labeled("0-2次", "4-6次")));
        assertThat(find(result, WORDING_KEY).message()).contains("空档");
    }

    @Test
    void adjacentRangesAreNotReported() {
        assertThat(codes(compile(one(labeled("0-2次", "3-5次"))))).doesNotContain("CHK-19");
    }

    @Test
    void ordinaryTitleIsNotReported() {
        assertThat(codes(compile(one(titled("q1", "likert", "老师的讲解清楚", true))))).doesNotContain("CHK-19");
    }

    // ---------- CHK-20 来源 ----------

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String aiDraft(String id, String hashedText) {
        return num(id, HAS_RQ1, """
                "origin": {"type": "ai_draft", "draftHash": "%s"}""".formatted(sha256(hashedText)));
    }

    @Test
    void halfUntouchedAiDraftsInResearchSurveyIsAWarning() {
        SurveyCompiler.Result result = compile(research(aiDraft("q1", TITLE), num("q2", HAS_RQ1)));
        assertThat(find(result, "CHK-20 WARNING survey:origin").message()).contains("50%");
    }

    @Test
    void lowerRatioInResearchSurveyIsAHint() {
        assertThat(keys(compile(research(aiDraft("q1", TITLE), num("q2", HAS_RQ1), num("q3", HAS_RQ1))))).contains("CHK-20 HINT survey:origin");
    }

    @Test
    void nonResearchSurveyIsOnlyAHint() {
        assertThat(keys(compile(oneWith(PLAIN_META, NO_SETTINGS, RQ1, aiDraft("q1", TITLE), aiDraft("q2", TITLE))))).contains("CHK-20 HINT survey:origin");
    }

    @Test
    void editedDraftIsNotCounted() {
        assertThat(codes(compile(research(aiDraft("q1", "改之前的题干"), num("q2", HAS_RQ1))))).doesNotContain("CHK-20");
    }

    @Test
    void notesAreNotPartOfTheRatio() {
        String note = """
                {"id": "n1", "type": "note", "title": "说明"}""";
        assertThat(keys(compile(research(note, aiDraft("q1", TITLE), num("q2", HAS_RQ1))))).contains("CHK-20 WARNING survey:origin");
    }

    // ---------- CHK-21 随机和跳转 ----------

    @Test
    void jumpInShuffledBlockIsAWarning() {
        String source = survey(seq(blockWith("b1", "\"shuffleItems\": true", num("q1", jump("{q1} = 1", "ending", "end_ok")), num("q2"))),
                seq(fBlock("b1"), fEnd()));
        assertThat(keys(compile(source))).contains("CHK-21 WARNING item:q1#jumps");
    }

    @Test
    void shuffledBlockWithoutJumpsIsNotReported() {
        String source = survey(seq(blockWith("b1", "\"shuffleItems\": true", num("q1"), num("q2"))), seq(fBlock("b1"), fEnd()));
        assertThat(codes(compile(source))).doesNotContain("CHK-21");
    }

    @Test
    void jumpInOrderedBlockIsNotReported() {
        assertThat(codes(compile(one(num("q1", jump("{q1} = 1", "ending", "end_ok")), num("q2"))))).doesNotContain("CHK-21");
    }

    private static String randomized(String balance, String armA, String armB) {
        return survey(seq(block("b1", num("q1")), block("b2", num("q2"))),
                seq(fRandom("g", "assign", balance, armA, armB), fEnd()));
    }

    private static final String WEIGHTED = """
            , "balance": "weighted\"""";

    @Test
    void weightedArmsWithoutWeightsAreAnError() {
        SurveyCompiler.Result result = compile(randomized(WEIGHTED, weightedArm("A", 1, fBlock("b1")), arm("B", fBlock("b2"))));
        assertThat(keys(result)).contains("CHK-21 ERROR flow:g#arms");
        assertThat(result.compiled()).isNull();
    }

    @Test
    void weightedArmsWithWeightsAreNotReported() {
        assertThat(codes(compile(randomized(WEIGHTED, weightedArm("A", 1, fBlock("b1")), weightedArm("B", 3, fBlock("b2")))))).doesNotContain("CHK-21");
    }

    @Test
    void evenArmsDoNotNeedWeights() {
        assertThat(codes(compile(randomized("", arm("A", fBlock("b1")), arm("B", fBlock("b2")))))).doesNotContain("CHK-21");
    }

    // ---------- canPublish ----------

    @Test
    void errorsBlockPublishing() {
        SurveyCompiler.Result result = compile(one(num("q1", visibleIf("{nope} = 1"))));
        assertThat(result.report().canPublish()).isFalse();
        assertThat(result.compiled()).isNull();
    }

    @Test
    void structureErrorsBlockPublishing() {
        SurveyCompiler.Result result = compile(one(item("q1", "magic", true)));
        assertThat(result.report().canPublish()).isFalse();
        assertThat(result.compiled()).isNull();
    }

    @Test
    void warningsAndHintsDoNotBlockPublishing() {
        String source = survey(PLAIN_META, NO_SETTINGS, "",
                seq(block("b1", titled("q1", "short_text", "难道你不想提高成绩吗", true))), seq(fBlock("b1"), fEnd()), TWO_ENDINGS);
        SurveyCompiler.Result result = compile(source);
        assertThat(result.report().diagnostics()).extracting(Diagnostic::severity).contains(Severity.WARNING, Severity.HINT).doesNotContain(Severity.ERROR);
        assertThat(result.report().canPublish()).isTrue();
        assertThat(result.compiled()).isNotNull();
    }

    // ---------- 集成：协议样例 ----------

    private static SurveyCompiler.Result compileSample() throws IOException {
        return compile(Files.readString(Path.of("..", "protocol", "samples", "survey-ai-study.json"), StandardCharsets.UTF_8));
    }

    private static PathSummary pathEndingIn(List<PathSummary> paths, String blockId, String ending) {
        return paths.stream().filter(p -> p.nodes().contains(blockId) && p.nodes().contains(ending)).findFirst().orElseThrow();
    }

    @Test
    void sampleSurveyHasNoErrors() throws IOException {
        SurveyCompiler.Result result = compileSample();
        assertThat(result.report().diagnostics()).noneMatch(Diagnostic::isError);
        assertThat(result.compiled()).isNotNull();
        // 样例里 rq1 的计划分析（按年级比较依赖度得分）能执行，不报 RES-06
        assertThat(result.report().diagnostics()).noneMatch(diagnostic -> diagnostic.code().equals("RES-06"));
    }

    @Test
    void sampleSurveyOnlyOrphanIsTheScenarioQuestion() throws IOException {
        assertThat(keys(compileSample())).filteredOn(key -> key.startsWith("RES-03")).containsExactly("RES-03 WARNING item:i_scene#rq");
    }

    @Test
    void sampleSurveyHasFourPathsThroughTheRightNodes() throws IOException {
        List<PathSummary> paths = compileSample().report().paths();
        assertThat(paths).extracting(PathSummary::nodes).containsExactlyInAnyOrder(
                List.of("b_consent", "b_profile", "b_frame_a", "b_usage", "b_end", "end_done"),
                List.of("b_consent", "b_profile", "b_frame_b", "b_usage", "b_end", "end_done"),
                List.of("b_consent", "b_profile", "b_reason", "b_end", "end_done"),
                List.of("b_consent", "end_declined"));
        assertThat(compileSample().report().pathsTruncated()).isFalse();
    }

    @Test
    void sampleSurveyPathLabelsNameTheArms() throws IOException {
        List<PathSummary> paths = compileSample().report().paths();
        assertThat(pathEndingIn(paths, "b_frame_a", "end_done").label()).contains("正向表述");
        assertThat(pathEndingIn(paths, "b_frame_b", "end_done").label()).contains("负向表述");
        assertThat(pathEndingIn(paths, "b_reason", "end_done").label()).contains("用过AI");
        assertThat(pathEndingIn(paths, "b_consent", "end_declined").label()).contains("知情同意");
    }

    // ---------- 路径和耗时（期望值按 docs/功能细化.md 第三节手算） ----------

    private static String timingSurvey() {
        String note = """
                {"id": "n1", "type": "note", "title": "%s"}""".formatted(TWELVE);
        String q3 = """
                {"id": "q3", "code": "q3", "type": "matrix_single", "title": "%s", "description": "%s", "required": true,
                 "props": {"rows": [{"value": "a", "label": "一"}, {"value": "b", "label": "二"}, {"value": "c", "label": "三"}],
                           "columns": [{"value": "1", "label": "低"}, {"value": "2", "label": "高"}]}}""".formatted(SIX, SIX);
        return survey(seq(
                        block("b1", titled("q1", "single_choice", TWELVE, true, choices("v0", "v1", "v2", "v3")), titled("q2", "short_text", SIX, false), note),
                        block("b2", q3),
                        block("b3", titled("q4", "number", SIX, true, visibleIf("{q1} = \"v1\"")))),
                seq(fBlock("b1"), fBranch("f1", "{q1} = \"v0\"", seq(fBlock("b2")), seq(fBlock("b3"))), fEnd()));
    }

    @Test
    void estimatesSecondsForEachPath() {
        // q1：读 12/6=2，答 4×0.5+2=4，必填，最短最长都是 6
        // q2：读 6/6=1，答 20，选填，最短 1，最长 21
        // n1：读 12/6=2，不作答，最短最长都是 2，不计入题数
        // q3：读 (6+6)/6=2，答 3×4=12，必填，最短最长都是 14
        // q4：读 6/6=1，答 8，带显示条件，最短 0，最长 9
        List<PathSummary> paths = compile(timingSurvey()).report().paths();
        assertThat(paths).hasSize(2);

        PathSummary then = paths.get(0);
        assertThat(then.id()).isEqualTo("p1");
        assertThat(then.nodes()).containsExactly("b1", "b2", "end_ok");
        assertThat(then.itemCount()).isEqualTo(3);
        assertThat(then.minSeconds()).isEqualTo(6 + 1 + 2 + 14);
        assertThat(then.maxSeconds()).isEqualTo(6 + 21 + 2 + 14);
        assertThat(then.label()).contains("q1");

        PathSummary otherwise = paths.get(1);
        assertThat(otherwise.nodes()).containsExactly("b1", "b3", "end_ok");
        assertThat(otherwise.itemCount()).isEqualTo(3);
        assertThat(otherwise.minSeconds()).isEqualTo(6 + 1 + 2);
        assertThat(otherwise.maxSeconds()).isEqualTo(6 + 21 + 2 + 9);
    }

    static Stream<Arguments> secondsByType() {
        String one = "一二三";
        return Stream.of(
                Arguments.of("yes_no", SIX, "{}", 4),                 // 2×0.5+2+1
                Arguments.of("consent", SIX, "{}", 4),                // 2×0.5+2+1
                Arguments.of("single_choice", SIX, "{\"choices\": " + choiceList("a", "b") + "}", 4), // 2×0.5+2+1
                Arguments.of("dropdown", SIX, "{\"choices\": " + choiceList("a", "b") + "}", 4),      // 2×0.5+2+1
                Arguments.of("multiple_choice", SIX, "{\"choices\": " + choiceList("a", "b", "c", "d") + "}", 5), // 4×0.5+2+1
                Arguments.of("likert", SIX, "{\"levels\": 4}", 5),    // 4×0.5+2+1
                Arguments.of("likert", one, "{}", 5),                 // 默认 5 级：5×0.5+2+0.5
                Arguments.of("rating", SIX, "{\"max\": 6}", 6),       // 6×0.5+2+1
                Arguments.of("nps", one, "{}", 8),                    // 11×0.5+2+0.5
                Arguments.of("short_text", SIX, "{}", 21),            // 20+1
                Arguments.of("multi_line_text", SIX, "{}", 46),       // 45+1
                Arguments.of("number", SIX, "{}", 9),                 // 8+1
                Arguments.of("date", SIX, "{}", 9),                   // 8+1
                Arguments.of("ai.interview", SIX, "{\"goal\": \"了解\"}", 46), // 45+1
                Arguments.of("matrix_single", SIX, """
                        {"rows": [{"value": "a", "label": "一"}, {"value": "b", "label": "二"}],
                         "columns": [{"value": "1", "label": "低"}]}""", 9), // 2×4+1
                Arguments.of("note", SIX, "{}", 1));                  // 只读题干
    }

    @ParameterizedTest
    @MethodSource("secondsByType")
    void estimatesSecondsByQuestionType(String type, String title, String props, int expected) {
        boolean required = !type.equals("note");
        PathSummary path = compile(one(titled("q1", type, title, required, "\"props\": " + props))).report().paths().get(0);
        assertThat(path.minSeconds()).isEqualTo(expected);
        assertThat(path.maxSeconds()).isEqualTo(expected);
    }

    @Test
    void optionalQuestionCountsOnlyReadingForMinimum() {
        PathSummary path = compile(one(titled("q1", "short_text", SIX, false))).report().paths().get(0);
        assertThat(path.minSeconds()).isEqualTo(1);
        assertThat(path.maxSeconds()).isEqualTo(21);
    }

    /** 只带 requiredIf 的题一定会显示，只是不一定必填，最短耗时要算读题（文档：选填题只算读题）。 */
    @Test
    void conditionallyRequiredQuestionStillCountsReadingForMinimum() {
        // q1：必填 1+8=9；q2：一定显示但不一定作答，最短 1，最长 21
        PathSummary path = compile(one(titled("q1", "number", SIX, true), titled("q2", "short_text", SIX, false, requiredIf("{q1} = 1"))))
                .report().paths().get(0);
        assertThat(path.minSeconds()).isEqualTo(9 + 1);
        assertThat(path.maxSeconds()).isEqualTo(9 + 21);
    }

    @Test
    void reportTreeExposesSecondsAndTruncation() {
        Map<String, Object> tree = compile(one(titled("q1", "number", SIX, true))).report().toTree();
        assertThat(tree).containsEntry("canPublish", true).containsEntry("pathsTruncated", false);
        @SuppressWarnings("unchecked")
        Map<String, Object> path = ((List<Map<String, Object>>) tree.get("paths")).get(0);
        assertThat(path.get("seconds")).isEqualTo(Map.of("min", 9, "max", 9));
    }

    /** 三个串联的分支，一共 2×2×2=8 条路径。 */
    private static String eightPaths() {
        return survey(seq(block("b1", num("q1")), block("b2", num("q2")), block("b3", num("q3")), block("b4", num("q4"))),
                seq(fBlock("b1"),
                        fBranch("f1", "{q1} = 1", seq(fBlock("b2"))),
                        fBranch("f2", "{q1} = 2", seq(fBlock("b3"))),
                        fBranch("f3", "{q1} = 3", seq(fBlock("b4"))),
                        fEnd()));
    }

    private static CompileOptions withMaxPaths(int maxPaths) {
        return new CompileOptions(QuestionTypes.builtIn(), TimingModel.DEFAULT, maxPaths, Set.of(), 0.5, com.wenqu.core.scale.ScaleCatalog.EMPTY, com.wenqu.core.pack.ScenarioPacks.builtIn());
    }

    @Test
    void tooManyPathsAreTruncatedKeepingTheHeaviest() {
        CompileReport report = compile(eightPaths(), withMaxPaths(3)).report();
        assertThat(report.pathsTruncated()).isTrue();
        assertThat(report.paths()).hasSize(3);
        assertThat(report.paths().get(0).nodes()).containsExactly("b1", "b2", "b3", "b4", "end_ok");
    }

    @Test
    void exactlyMaxPathsIsNotTruncated() {
        CompileReport report = compile(eightPaths(), withMaxPaths(8)).report();
        assertThat(report.pathsTruncated()).isFalse();
        assertThat(report.paths()).hasSize(8);
    }
}
