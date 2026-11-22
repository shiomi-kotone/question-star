package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.stats.ComparisonVariables.InvalidVariable;
import com.wenqu.core.stats.ComparisonVariables.Variable;
import com.wenqu.core.stats.GroupComparison.Spec;
import com.wenqu.core.stats.SurveyStatistics.Category;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 组间比较可用的变量（ANA-06）。量表分数按 ScaleScorer 的规则手算：努力 = (e1 + (6 − e2)) / 2。 */
class ComparisonVariablesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @SuppressWarnings("unchecked")
    private static final SurveyDefinition SURVEY = SurveyReader.read((Map<String, Object>) JSON.readValue("""
            {"meta": {"title": "测试"}, "settings": {},
             "hiddenFields": [{"name": "来源", "source": "url"}],
             "variables": [{"name": "总分", "type": "number", "expr": "1"}, {"name": "标记", "type": "string", "expr": "'x'"}],
             "blocks": [
               {"id": "b1", "title": "一", "items": [
                 {"id": "i1", "code": "年级", "type": "single_choice", "title": "你的年级", "props": {"choices": [{"value": "1", "label": "大一"}, {"value": "2", "label": "大二"}]}},
                 {"id": "i2", "code": "满意", "type": "likert", "title": "满意度", "props": {"levels": 5}},
                 {"id": "i3", "code": "频率", "type": "single_choice", "title": "使用频率", "props": {"choices": [{"value": "low", "label": "很少", "score": 1}, {"value": "high", "label": "经常", "score": 3}]}},
                 {"id": "i4", "code": "依赖", "type": "matrix_single", "title": "依赖程度", "props": {
                   "rows": [{"value": "a", "label": "先问 AI"}, {"value": "b", "label": "直接抄"}],
                   "columns": [{"value": "1", "label": "不符合", "score": 1}, {"value": "2", "label": "符合", "score": 2}]}},
                 {"id": "i5", "code": "注意", "type": "single_choice", "title": "请选二", "tags": ["attention-check"], "props": {"choices": [{"value": "2", "label": "二", "score": 2}]}},
                 {"id": "i6", "code": "同意", "type": "consent", "title": "知情同意"},
                 {"id": "i7", "code": "意见", "type": "short_text", "title": "意见"},
                 {"id": "i8", "code": "努力甲", "type": "single_choice", "title": "占位一", "origin": {"type": "scale", "scaleId": "t-cmp", "scaleVersion": "1", "itemId": "e1", "textHash": "x"}},
                 {"id": "i9", "code": "努力乙", "type": "single_choice", "title": "占位二", "origin": {"type": "scale", "scaleId": "t-cmp", "scaleVersion": "1", "itemId": "e2", "textHash": "x"}}
               ]},
               {"id": "b2", "title": "正向", "items": []},
               {"id": "b3", "title": "负向", "items": []}
             ],
             "flow": [{"type": "block", "block": "b1"},
               {"type": "branch", "id": "f_used", "when": "true", "then": [
                 {"type": "randomizer", "id": "f_group", "mode": "assign", "saveAs": "实验分组", "arms": [
                   {"value": "A", "label": "正向表述", "flow": [{"type": "block", "block": "b2"}]},
                   {"value": "B", "label": "负向表述", "flow": [{"type": "block", "block": "b3"}]}]}],
                "else": []},
               {"type": "randomizer", "id": "f_order", "mode": "shuffle", "saveAs": "顺序", "arms": [
                 {"value": "x", "label": "甲", "flow": []}, {"value": "y", "label": "乙", "flow": []}]},
               {"type": "end", "ending": "end_done"}],
             "endings": [{"id": "end_done", "title": "谢谢"}]}""", Map.class));

    private static final ScaleDefinition SCALE = JSON.readValue("""
            {"schemaVersion": "1.0", "id": "t-cmp", "version": "1", "kind": "instrument", "demo": true,
             "name": {"zh": "测试量表"}, "abbreviation": "TC",
             "license": {"category": "public_domain", "usage": "embed", "publicRepoAllowed": true},
             "audience": {"sensitivity": "neutral", "feedbackAllowed": true},
             "transcription": {"status": "not_applicable"},
             "responseScales": [{"id": "five", "options": [
               {"value": 1, "label": {"zh": "1"}}, {"value": 2, "label": {"zh": "2"}}, {"value": 3, "label": {"zh": "3"}},
               {"value": 4, "label": {"zh": "4"}}, {"value": 5, "label": {"zh": "5"}}]}],
             "dimensions": [{"id": "effort", "name": {"zh": "努力"}}],
             "items": [
               {"id": "e1", "text": {"zh": "占位一"}, "dimension": "effort", "responseScale": "five"},
               {"id": "e2", "text": {"zh": "占位二"}, "dimension": "effort", "responseScale": "five", "reverse": true}],
             "scoring": {"scores": [
               {"id": "effort", "label": {"zh": "努力"}, "source": {"dimension": "effort"}, "aggregate": "mean", "missing": {"policy": "require_all"}}]}}""",
            ScaleDefinition.class);

    @Test
    void groupsAreAssignedRandomizersChoiceItemsAndHiddenFields() {
        assertThat(ComparisonVariables.groups(SURVEY)).containsExactly(
                new Variable("实验分组", "实验分组", "random"),
                new Variable("年级", "你的年级", "item"),
                new Variable("频率", "使用频率", "item"),
                new Variable("来源", "来源", "hidden"));
    }

    @Test
    void outcomesAreNumericItemsScoredRowsNumberVariablesAndScaleScores() {
        assertThat(ComparisonVariables.outcomes(SURVEY, List.of(SCALE))).containsExactly(
                new Variable("满意", "满意度", "item"),
                new Variable("频率", "使用频率", "item"),
                new Variable("依赖.a", "依赖程度 · 先问 AI", "matrix_row"),
                new Variable("依赖.b", "依赖程度 · 直接抄", "matrix_row"),
                new Variable("总分", "总分", "variable"),
                new Variable("scale:t-cmp:effort", "TC · 努力", "scale"));
    }

    @Test
    void randomGroupsComeFromAssignRandomizersAtAnyDepth() {
        assertThat(ComparisonVariables.randomGroups(SURVEY)).containsOnlyKeys("实验分组");
        assertThat(ComparisonVariables.randomGroups(SURVEY).get("实验分组"))
                .containsExactly(new Category("A", "正向表述"), new Category("B", "负向表述"));
    }

    @Test
    void specReadsEachKindOfOutcome() {
        Map<String, Object> response = Map.of("实验分组", "B", "年级", "2", "满意", 4, "频率", "high", "依赖", Map.of("a", "2", "b", "1"),
                "总分", 7.5, "努力甲", "4", "努力乙", "2");
        assertThat(read("实验分组", "满意", response)).isEqualTo(4.0);
        assertThat(read("实验分组", "频率", response)).isEqualTo(3.0);
        assertThat(read("实验分组", "依赖.a", response)).isEqualTo(2.0);
        assertThat(read("实验分组", "依赖.b", response)).isEqualTo(1.0);
        assertThat(read("实验分组", "总分", response)).isEqualTo(7.5);
        // 努力 = (4 + (6 - 2)) / 2 = 4
        assertThat(read("实验分组", "scale:t-cmp:effort", response)).isEqualTo(4.0);
        assertThat(read("实验分组", "scale:t-cmp:effort", Map.of("努力甲", "4"))).isNull();
        assertThat(read("实验分组", "满意", Map.of())).isNull();

        Spec spec = ComparisonVariables.spec(SURVEY, List.of(SCALE), "实验分组", "满意");
        assertThat(spec.randomized()).isTrue();
        assertThat(spec.categories()).containsExactly(new Category("A", "正向表述"), new Category("B", "负向表述"));
        assertThat(spec.groupOf().apply(response)).isEqualTo("B");
        assertThat(ComparisonVariables.spec(SURVEY, List.of(SCALE), "年级", "满意").randomized()).isFalse();
    }

    @Test
    void blankHiddenFieldIsNoGroup() {
        Spec spec = ComparisonVariables.spec(SURVEY, List.of(), "来源", "满意");
        assertThat(spec.categories()).isEmpty();
        assertThat(spec.groupOf().apply(Map.of("来源", " "))).isNull();
        assertThat(spec.groupOf().apply(Map.of("来源", "朋友圈"))).isEqualTo("朋友圈");
    }

    @Test
    void invalidVariablesAreRejected() {
        assertThatThrownBy(() -> ComparisonVariables.spec(SURVEY, List.of(), "顺序", "满意"))
                .isInstanceOf(InvalidVariable.class).hasMessageContaining("“顺序”不能作分组变量");
        assertThatThrownBy(() -> ComparisonVariables.spec(SURVEY, List.of(), "年级", "意见"))
                .isInstanceOf(InvalidVariable.class).hasMessageContaining("“意见”不是数值结果");
        assertThatThrownBy(() -> ComparisonVariables.spec(SURVEY, List.of(), "频率", "频率"))
                .isInstanceOf(InvalidVariable.class).hasMessage("分组变量和数值结果不能是同一道题");
        assertThatThrownBy(() -> ComparisonVariables.spec(SURVEY, List.of(), "年级", "scale:t-cmp:effort"))
                .isInstanceOf(InvalidVariable.class);
    }

    @Test
    void crosstabShowsArmLabelsForRandomGroups() {
        SurveyStatistics statistics = new SurveyStatistics(QuestionTypes.builtIn());
        Map<String, Object> table = statistics.crosstab(SURVEY, "实验分组", "年级", List.of(Map.of("实验分组", "A", "年级", "1")));
        assertThat(table.get("rows")).isEqualTo(List.of(Map.of("value", "A", "label", "正向表述"), Map.of("value", "B", "label", "负向表述")));
    }

    private static Double read(String group, String outcome, Map<String, Object> response) {
        return ComparisonVariables.spec(SURVEY, List.of(SCALE), group, outcome).outcomeOf().apply(response);
    }
}
