package com.wenqu.core.result;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.compiler.SurveyCompiler;
import com.wenqu.core.expr.ExprRange.Interval;
import com.wenqu.core.result.ResultBuilder.Result;
import com.wenqu.core.result.ResultBuilder.ScaleItem;
import com.wenqu.core.result.ResultBuilder.ScaleRef;
import com.wenqu.core.result.ResultBuilder.ScaleScore;
import com.wenqu.core.result.ResultBuilder.Score;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 结果页（PKG-06、PKG-13）。期望值按手算写出，不用被测代码的输出。 */
class ResultBuilderTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 测试量表：三题五级，e3 反向；effort 取均值（至少答 2 题），total 求和并带正态常模（均值 9、标准差 3）。 */
    private static final String EFFORT = """
            {"schemaVersion": "1.0", "id": "t-effort", "version": "1", "kind": "instrument", "demo": true,
             "name": {"zh": "测试投入量表"}, "abbreviation": "TE",
             "audience": {"sensitivity": "general", "feedbackAllowed": true},
             "responseScales": [{"id": "agree5", "options": [
               {"value": 1, "label": {"zh": "非常不同意"}}, {"value": 2, "label": {"zh": "不同意"}}, {"value": 3, "label": {"zh": "说不清"}},
               {"value": 4, "label": {"zh": "同意"}}, {"value": 5, "label": {"zh": "非常同意"}}]}],
             "dimensions": [{"id": "effort", "name": {"zh": "投入"}}],
             "items": [
               {"id": "e1", "text": {"zh": "量表第一题"}, "dimension": "effort", "responseScale": "agree5"},
               {"id": "e2", "text": {"zh": "量表第二题"}, "dimension": "effort", "responseScale": "agree5"},
               {"id": "e3", "text": {"zh": "量表第三题"}, "dimension": "effort", "responseScale": "agree5", "reverse": true}],
             "scoring": {"scores": [
               {"id": "effort", "label": {"zh": "投入均分"}, "source": {"dimension": "effort"}, "aggregate": "mean", "missing": {"policy": "min_answered", "minAnswered": 2}, "decimals": 2},
               {"id": "total", "label": {"zh": "投入总分"}, "source": {"allItems": true}, "aggregate": "sum", "missing": {"policy": "require_all"}, "decimals": 2,
                "norm": {"type": "normal", "population": "测试人群", "mean": 9, "sd": 3}}]}}""";

    private static final ScaleDefinition SCALE = JSON.readValue(EFFORT, ScaleDefinition.class);
    /** 同样的题，但标成临床量表：即使 feedbackAllowed 为真也不展示。 */
    private static final ScaleDefinition CLINICAL = JSON.readValue(EFFORT.replace("\"t-effort\"", "\"t-clinical\"")
            .replace("\"sensitivity\": \"general\"", "\"sensitivity\": \"clinical\""), ScaleDefinition.class);

    private static final ScaleCatalog CATALOG = (id, version) -> Optional.ofNullable(switch (id) {
        case "t-effort" -> SCALE;
        case "t-clinical" -> CLINICAL;
        default -> null;
    });

    private static String surveySource(String result) {
        return """
                {
                  "protocolVersion": "1.0",
                  "meta": {"title": "测评", "kind": "assessment"},
                  "settings": {%s},
                  "variables": [
                    {"name": "总分", "type": "number", "expr": "{q1} + {q2} + {q3}", "label": "三题总分"},
                    {"name": "满意分", "type": "number", "expr": "{满意} * 2"},
                    {"name": "说明", "type": "string", "expr": "\\"x\\""}],
                  "blocks": [{"id": "b1", "title": "题组", "items": [
                    {"id": "i1", "code": "q1", "type": "likert", "title": "第一题", "required": true, "props": {"levels": 5}},
                    {"id": "i2", "code": "q2", "type": "likert", "title": "第二题", "required": true, "props": {"levels": 5}},
                    {"id": "i3", "code": "q3", "type": "likert", "title": "第三题", "required": true, "props": {"levels": 5}},
                    {"id": "i4", "code": "满意", "type": "single_choice", "title": "满意吗", "props": {"choices": [
                      {"value": "a", "label": "满意", "score": 1}, {"value": "b", "label": "不满意", "score": 0}]}},
                    {"id": "s1", "code": "s1", "type": "likert", "title": "量表第一题", "props": {"levels": 5},
                     "origin": {"type": "scale", "scaleId": "t-effort", "scaleVersion": "1", "itemId": "e1", "textHash": "x"}},
                    {"id": "s2", "code": "s2", "type": "likert", "title": "量表第二题", "props": {"levels": 5},
                     "origin": {"type": "scale", "scaleId": "t-effort", "scaleVersion": "1", "itemId": "e2", "textHash": "x"}},
                    {"id": "s3", "code": "s3", "type": "likert", "title": "量表第三题", "props": {"levels": 5},
                     "origin": {"type": "scale", "scaleId": "t-effort", "scaleVersion": "1", "itemId": "e3", "textHash": "x"}},
                    {"id": "c1", "code": "c1", "type": "likert", "title": "量表第一题", "props": {"levels": 5},
                     "origin": {"type": "scale", "scaleId": "t-clinical", "scaleVersion": "1", "itemId": "e1", "textHash": "x"}}
                  ]}],
                  "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_ok"}],
                  "endings": [{"id": "end_ok", "title": "结束"}]
                }""".formatted(result);
    }

    private static final String RESULT = "\"result\": {\"variables\": [\"总分\", \"满意分\", \"说明\", \"没有\"], \"scales\": true}";

    @SuppressWarnings("unchecked")
    private static SurveyDefinition survey(String result) {
        return SurveyReader.read((Map<String, Object>) JSON.readValue(surveySource(result), Map.class));
    }

    /**
     * 编译产物里的 symbols 是输入的一部分（选项换算成分值靠它），不是被测的输出。
     * RESULT 故意列了文字变量和不存在的变量，编译不通过，所以用不带结果页设置的同一份问卷编译，symbols 相同。
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> symbols() {
        return (Map<String, Object>) new SurveyCompiler().compile(survey(""), CompileOptions.defaults()).compiled().get("symbols");
    }

    private static Map<String, Object> answers() {
        Map<String, Object> answers = new HashMap<>(Map.of("q1", 4, "q2", 5, "q3", 3, "满意", "a", "s1", 5, "s2", 4, "s3", 2));
        answers.put("c1", 3);
        return answers;
    }

    private static Result build(SurveyDefinition survey, Map<String, Object> answers, Map<String, Object> computed, List<ScaleRef> scales) {
        return new ResultBuilder().build(new ResultBuilder.Input(survey, answers, computed, symbols(),
                Map.of("总分", new Interval(3, 15), "满意分", new Interval(0, 2)), scales, CATALOG));
    }

    private static final List<ScaleRef> BOTH = List.of(new ScaleRef("t-effort", "1", true), new ScaleRef("t-clinical", "1", true));

    @Test
    void variablesShowValueRangeAndTheTermsThatProducedThem() {
        SurveyDefinition survey = survey(RESULT);
        // 服务端重放算出：4 + 5 + 3 = 12；满意选 a（1 分）× 2 = 2
        Result result = build(survey, answers(), Map.of("总分", 12.0, "满意分", 2.0), BOTH);

        // 文字变量、不存在的变量不展示
        assertThat(result.scores()).extracting(Score::name).containsExactly("总分", "满意分");
        Score total = result.scores().get(0);
        assertThat(total.label()).isEqualTo("三题总分");
        assertThat(total.value()).isEqualTo(12.0);
        assertThat(total.min()).isEqualTo(3.0);
        assertThat(total.max()).isEqualTo(15.0);
        assertThat(total.expr()).isEqualTo("{q1} + {q2} + {q3}");
        assertThat(total.terms()).extracting(ResultBuilder.Term::name).containsExactly("q1", "q2", "q3");
        assertThat(total.terms()).extracting(ResultBuilder.Term::label).containsExactly("第一题", "第二题", "第三题");
        assertThat(total.terms()).extracting(term -> ((Number) term.value()).doubleValue()).containsExactly(4.0, 5.0, 3.0);

        // 选项在表达式里取分值：选 a 记 1 分，不是 "a"
        Score choice = result.scores().get(1);
        assertThat(choice.terms()).singleElement().satisfies(term -> {
            assertThat(term.label()).isEqualTo("满意吗");
            assertThat(((Number) term.value()).doubleValue()).isEqualTo(1.0);
        });
    }

    @Test
    void scaleScoresShowEveryItemAndOnlyUseNormsWhenPresent() {
        Result result = build(survey(RESULT), answers(), Map.of("总分", 12.0), BOTH);

        // 临床量表不展示
        assertThat(result.scales()).singleElement().satisfies(scale -> {
            assertThat(scale.scaleId()).isEqualTo("t-effort");
            assertThat(scale.name()).isEqualTo("测试投入量表");
            assertThat(scale.abbreviation()).isEqualTo("TE");
        });
        List<ScaleScore> scores = result.scales().get(0).scores();

        // 投入均分：e3 反向，2 记 6 - 2 = 4；(5 + 4 + 4) / 3 = 4.333… → 4.33；范围 1～5，中点 3，高于中点；没有常模
        ScaleScore effort = scores.get(0);
        assertThat(effort.label()).isEqualTo("投入均分");
        assertThat(effort.value()).isEqualTo(4.33);
        assertThat(effort.min()).isEqualTo(1.0);
        assertThat(effort.max()).isEqualTo(5.0);
        assertThat(effort.midpoint()).isEqualTo(3.0);
        assertThat(effort.relativeToMidpoint()).isEqualTo("above");
        assertThat(effort.percentile()).isNull();
        assertThat(effort.population()).isNull();
        assertThat(effort.items()).extracting(ScaleItem::code).containsExactly("s1", "s2", "s3");
        assertThat(effort.items()).extracting(ScaleItem::answerLabel).containsExactly("非常同意", "同意", "不同意");
        assertThat(effort.items()).extracting(ScaleItem::score).containsExactly(5.0, 4.0, 4.0);
        assertThat(effort.items()).extracting(ScaleItem::reverse).containsExactly(false, false, true);

        // 投入总分：5 + 4 + 4 = 13；z = (13 - 9) / 3 = 1.333；Φ(1.333) ≈ 0.9088（查表 Φ(1.33) = 0.9082、Φ(1.34) = 0.9099 插值）→ 90.9
        ScaleScore total = scores.get(1);
        assertThat(total.value()).isEqualTo(13.0);
        assertThat(total.min()).isEqualTo(3.0);
        assertThat(total.max()).isEqualTo(15.0);
        assertThat(total.percentile()).isEqualTo(90.9);
        assertThat(total.population()).isEqualTo("测试人群");

        assertThat(result.notes()).containsExactly(ResultBuilder.NOTE_REFERENCE, ResultBuilder.NOTE_NO_NORM);
    }

    @Test
    void degradedScalesAreNotShown() {
        Result result = build(survey(RESULT), answers(), Map.of("总分", 12.0), List.of(new ScaleRef("t-effort", "1", false)));
        assertThat(result.scales()).isEmpty();
        assertThat(result.notes()).containsExactly(ResultBuilder.NOTE_REFERENCE);
    }

    @Test
    void missingAnswersLeaveTheValueEmptyInsteadOfGuessing() {
        Map<String, Object> answers = answers();
        answers.remove("q2");
        answers.remove("s2");
        answers.remove("s3");
        // q2 没答，四则运算整体为空，服务端没有算出总分
        Result result = build(survey(RESULT), answers, Map.of(), BOTH);
        assertThat(result.scores().get(0).value()).isNull();
        assertThat(result.scores().get(0).terms().get(1).value()).isNull();
        // 量表只答了 1 题，均分要求至少 2 题，总分要求全部作答
        List<ScaleScore> scores = result.scales().get(0).scores();
        assertThat(scores).extracting(ScaleScore::status).containsExactly("insufficient", "insufficient");
        assertThat(scores).extracting(ScaleScore::value).containsOnlyNulls();
        assertThat(scores.get(0).items().get(1).answer()).isNull();
        assertThat(result.notes()).containsExactly(ResultBuilder.NOTE_REFERENCE);
    }

    @Test
    void scalesCanBeTurnedOffAndNoSettingsMeansNoResult() {
        Result withoutScales = build(survey("\"result\": {\"variables\": [\"总分\"], \"scales\": false}"), answers(), Map.of("总分", 12.0), BOTH);
        assertThat(withoutScales.scales()).isEmpty();
        assertThat(withoutScales.scores()).hasSize(1);

        Result none = build(survey(""), answers(), Map.of("总分", 12.0), BOTH);
        assertThat(none.nothingToShow()).isTrue();
        assertThat(none.notes()).isEmpty();
    }
}
