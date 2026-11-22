package com.wenqu.core.compiler;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.survey.SurveyReader;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 变量范围推断接进编译器：报告里的范围（PKG-06）、永远不成立的分档条件（CHK-10）、结果页设置（PKG-06）。 */
class ResultRangeRuleTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 三道五级量表题，总分 = 三题之和，按总分分档。 */
    private static String survey(String kind, String threshold, String variables, String result) {
        return """
                {
                  "protocolVersion": "1.0",
                  "meta": {"title": "测评", "kind": "%s"},
                  "settings": {%s},
                  "variables": %s,
                  "blocks": [{"id": "b1", "title": "题组", "items": [
                    {"id": "i1", "code": "q1", "type": "likert", "title": "第一题题干", "required": true, "props": {"levels": 5}},
                    {"id": "i2", "code": "q2", "type": "likert", "title": "第二题题干", "required": true, "props": {"levels": 5}},
                    {"id": "i3", "code": "q3", "type": "likert", "title": "第三题题干", "required": true, "props": {"levels": 5}},
                    {"id": "i4", "code": "满意", "type": "single_choice", "title": "满意程度如何", "props": {"choices": [
                      {"value": "a", "label": "满意", "score": 2}, {"value": "b", "label": "一般", "score": 1}, {"value": "c", "label": "不满意", "score": 0}]}},
                    {"id": "i5", "code": "备注", "type": "short_text", "title": "还有什么想说"}
                  ]}],
                  "flow": [{"type": "block", "block": "b1"},
                    {"type": "branch", "id": "f_tier", "when": "{总分} >= %s", "then": [{"type": "end", "ending": "end_high"}], "else": [{"type": "end", "ending": "end_low"}]}],
                  "endings": [{"id": "end_high", "title": "较高"}, {"id": "end_low", "title": "较低"}]
                }""".formatted(kind, result, variables, threshold);
    }

    private static final String VARIABLES = """
            [{"name": "总分", "type": "number", "expr": "{q1} + {q2} + {q3}", "label": "三题总分"},
             {"name": "均分", "type": "number", "expr": "round({总分} / 3, 1)"},
             {"name": "加满意", "type": "number", "expr": "{总分} + {满意}"},
             {"name": "文字", "type": "string", "expr": "{备注}"},
             {"name": "带备注", "type": "number", "expr": "len({备注})"}]""";

    private static final String RESULT = "\"result\": {\"variables\": [\"总分\"], \"scales\": true}";

    @SuppressWarnings("unchecked")
    private static CompileReport compile(String source) {
        return new SurveyCompiler().compile(SurveyReader.read((Map<String, Object>) JSON.readValue(source, Map.class)), CompileOptions.defaults()).report();
    }

    private static List<Diagnostic> codes(CompileReport report, String code) {
        return report.diagnostics().stream().filter(diagnostic -> diagnostic.code().equals(code)).toList();
    }

    @Test
    void reportCarriesRangesDerivedFromExpressions() {
        CompileReport report = compile(survey("assessment", "11", VARIABLES, RESULT));
        assertThat(report.ranges()).extracting(CompileReport.VariableRange::name).containsExactly("总分", "均分", "加满意");
        // 三题之和 3～15；15/3 = 5，3/3 = 1；再加满意（0～2）得 3～17
        assertThat(report.ranges().get(0)).isEqualTo(new CompileReport.VariableRange("总分", "三题总分", 3, 15));
        assertThat(report.ranges().get(1)).isEqualTo(new CompileReport.VariableRange("均分", "均分", 1, 5));
        assertThat(report.ranges().get(2)).isEqualTo(new CompileReport.VariableRange("加满意", "加满意", 3, 17));
        assertThat(report.toTree()).extractingByKey("ranges").asList().hasSize(3);
    }

    @Test
    void tierThresholdBeyondTheRangeIsReported() {
        List<Diagnostic> found = codes(compile(survey("assessment", "16", VARIABLES, RESULT)), "CHK-10");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).message()).isEqualTo("这个条件永远不成立：{总分} 最大是 15，条件是 {总分} >= 16");
        assertThat(found.get(0).location().id()).isEqualTo("f_tier");

        assertThat(codes(compile(survey("assessment", "15", VARIABLES, RESULT)), "CHK-10")).isEmpty();
        assertThat(codes(compile(survey("assessment", "11", VARIABLES, RESULT)), "CHK-10")).isEmpty();
    }

    @Test
    void lowerBoundAndEqualityMessages() {
        String below = survey("survey", "11", VARIABLES, "").replace("{总分} >= 11", "{总分} < 3");
        assertThat(codes(compile(below), "CHK-10")).extracting(Diagnostic::message)
                .containsExactly("这个条件永远不成立：{总分} 最小是 3，条件是 {总分} < 3");
        String equal = survey("survey", "11", VARIABLES, "").replace("{总分} >= 11", "{满意} = 3");
        assertThat(codes(compile(equal), "CHK-10")).extracting(Diagnostic::message)
                .containsExactly("这个条件永远不成立：{满意} 在 0～2 之间，条件是 {满意} = 3");
    }

    @Test
    void resultSettingsMustNameNumericVariables() {
        String missing = "\"result\": {\"variables\": [\"总分\", \"不存在\", \"文字\", \"带备注\"]}";
        List<Diagnostic> found = codes(compile(survey("assessment", "11", VARIABLES, missing)), "PKG-06");
        assertThat(found).extracting(Diagnostic::message).containsExactly(
                "结果页要展示的“不存在”不是计算变量",
                "结果页只展示分数，“文字”不是数值变量",
                "推不出“带备注”的取值范围，结果页只显示分数，不画分数条");
        assertThat(found).extracting(Diagnostic::severity)
                .containsExactly(Diagnostic.Severity.ERROR, Diagnostic.Severity.ERROR, Diagnostic.Severity.HINT);
    }

    @Test
    void assessmentWithoutResultSettingsIsWarned() {
        assertThat(codes(compile(survey("assessment", "11", VARIABLES, "")), "PKG-06")).extracting(Diagnostic::message)
                .containsExactly("结果页还没有选要展示的分数，提交后只显示结束页");
    }

    @Test
    void otherPacksIgnoreResultSettingsWithAHint() {
        List<Diagnostic> found = codes(compile(survey("research", "11", VARIABLES, RESULT)), "PKG-06");
        assertThat(found).extracting(Diagnostic::message).containsExactly("“研究问卷”提交后不展示结果页，结果页设置不会生效");
        assertThat(found.get(0).severity()).isEqualTo(Diagnostic.Severity.HINT);
        assertThat(codes(compile(survey("survey", "11", VARIABLES, "")), "PKG-06")).isEmpty();
    }
}
