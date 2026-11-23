package com.wenqu.core.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.stats.ComparisonVariables.Variable;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.PlannedAnalysis;
import com.wenqu.core.survey.SurveyReader;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 可执行的分析计划（RES-06）。 */
class AnalysisPlanTest {

    private static final Map<String, Object> CHOICES = Map.of("choices", List.of(Map.of("value", "1", "label", "大一"), Map.of("value", "2", "label", "大二")));

    /** 年级（单选）、专注和坚持（李克特）、感受（文本）、注意力题、知情同意；隐藏字段 source；随机分组 framing。 */
    private static SurveyDefinition survey(List<Map<String, Object>> analyses) {
        List<Map<String, Object>> items = List.of(
                Map.of("id", "i0", "code", "同意", "type", "consent", "title", "同意参加"),
                Map.of("id", "i1", "code", "年级", "type", "single_choice", "title", "你的年级", "props", CHOICES),
                Map.of("id", "i2", "code", "专注", "type", "likert", "title", "我能专注", "props", Map.of("levels", 5)),
                Map.of("id", "i3", "code", "坚持", "type", "likert", "title", "我能坚持", "props", Map.of("levels", 5)),
                Map.of("id", "i4", "code", "感受", "type", "short_text", "title", "感受"),
                Map.of("id", "i5", "code", "注意", "type", "single_choice", "title", "请选大一", "tags", List.of("attention-check"), "props", CHOICES));
        return SurveyReader.read(Map.of(
                "meta", Map.of("title", "计划测试", "kind", "research"),
                "settings", Map.of(),
                "hiddenFields", List.of(Map.of("name", "source", "source", "query")),
                "researchQuestions", List.of(Map.of("id", "rq1", "text", "年级和专注有关吗", "analyses", analyses)),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", items)),
                "flow", List.of(Map.of("type", "randomizer", "id", "r1", "mode", "assign", "saveAs", "framing",
                        "arms", List.of(Map.of("value", "A", "label", "正向", "flow", List.of(Map.of("type", "block", "block", "b1"))),
                                Map.of("value", "B", "label", "反向", "flow", List.of(Map.of("type", "block", "block", "b1"))))))));
    }

    private static PlannedAnalysis crosstab(String row, String column) {
        return new PlannedAnalysis("crosstab", row, column, null, null, List.of(), null);
    }

    private static PlannedAnalysis compare(String group, String outcome) {
        return new PlannedAnalysis("compare", null, null, group, outcome, List.of(), null);
    }

    private static PlannedAnalysis correlation(String method, String... variables) {
        return new PlannedAnalysis("correlation", null, null, null, null, List.of(variables), method);
    }

    @Test
    void readsPlansAndBuildsStableKeys() {
        SurveyDefinition survey = survey(List.of(Map.of("type", "crosstab", "row", "年级", "column", "framing"),
                Map.of("type", "correlation", "variables", List.of("专注", "坚持"))));
        List<AnalysisPlan.Planned> planned = AnalysisPlan.of(survey);
        assertThat(planned).extracting(AnalysisPlan.Planned::rq).containsExactly("rq1", "rq1");
        assertThat(planned).extracting(AnalysisPlan.Planned::key).containsExactly("crosstab:年级:framing", "correlation:专注,坚持|auto");
        // 结果编号和分析页相同
        assertThat(AnalysisPlan.resultId(planned.get(0).analysis())).isEqualTo("crosstab:年级:framing");
        assertThat(AnalysisPlan.resultId(planned.get(1).analysis())).isEqualTo("correlation:专注,坚持");
        assertThat(AnalysisPlan.key(compare("framing", "专注"))).isEqualTo("compare:framing:专注");
        // 换了方法就是另一项分析
        assertThat(AnalysisPlan.key(correlation("spearman", "专注", "坚持"))).isNotEqualTo(planned.get(1).key());
    }

    @Test
    void categoricalsMatchTheCrosstabRules() {
        List<Variable> variables = AnalysisPlan.categoricals(survey(List.of()));
        assertThat(variables).extracting(Variable::code).containsExactly("framing", "年级", "专注", "坚持", "source");
        assertThat(variables).extracting(Variable::kind).containsExactly("random", "item", "item", "item", "hidden");
    }

    @Test
    void problemsUseTheSameRulesAsTheAnalysisPage() {
        SurveyDefinition survey = survey(List.of());
        assertThat(AnalysisPlan.problems(survey, List.of(), crosstab("年级", "framing"))).isEmpty();
        assertThat(AnalysisPlan.problems(survey, List.of(), compare("framing", "专注"))).isEmpty();
        assertThat(AnalysisPlan.problems(survey, List.of(), correlation(null, "专注", "坚持"))).isEmpty();

        assertThat(AnalysisPlan.problems(survey, List.of(), crosstab("年级", "感受"))).singleElement().asString().contains("“感受”不是单值分类变量");
        assertThat(AnalysisPlan.problems(survey, List.of(), crosstab("年级", "年级"))).singleElement().asString().contains("不能是同一个变量");
        assertThat(AnalysisPlan.problems(survey, List.of(), crosstab("注意", "年级"))).singleElement().asString().contains("“注意”");
        assertThat(AnalysisPlan.problems(survey, List.of(), crosstab(null, "年级"))).singleElement().asString().contains("要选行和列");
        assertThat(AnalysisPlan.problems(survey, List.of(), compare("年级", "感受"))).singleElement().asString().contains("不是数值结果");
        assertThat(AnalysisPlan.problems(survey, List.of(), correlation(null, "专注"))).singleElement().asString().contains("至少选两个变量");
        assertThat(AnalysisPlan.problems(survey, List.of(), correlation("kendall", "专注", "坚持"))).singleElement().asString().contains("方法只能是");
        assertThat(AnalysisPlan.problems(survey, List.of(), new PlannedAnalysis("anova", null, null, null, null, List.of(), null)))
                .singleElement().asString().contains("不认识的分析类型");
    }

    @Test
    void describeUsesQuestionTitles() {
        SurveyDefinition survey = survey(List.of());
        assertThat(AnalysisPlan.describe(survey, List.of(), crosstab("年级", "framing"))).isEqualTo("交叉分析：你的年级 × framing");
        assertThat(AnalysisPlan.describe(survey, List.of(), compare("framing", "专注"))).isEqualTo("组间比较：按framing比较我能专注");
        assertThat(AnalysisPlan.describe(survey, List.of(), correlation(null, "专注", "坚持", "不存在"))).isEqualTo("相关分析：我能专注、我能坚持、不存在");
    }

    /**
     * v1 有 A、B；v2 删掉 B；v3 有 A、B、C。目标是 v3：A 从 v1 起一直在，是预先计划；B 中间断过，算 v3 写下；C 是 v3 写下。
     * v3 发布前已有 12 份答卷，所以 B、C 不是预先计划。
     */
    @Test
    void originIsTheEarliestVersionOfAnUnbrokenRun() {
        LocalDateTime t1 = LocalDateTime.of(2026, 11, 1, 9, 0);
        LocalDateTime t3 = LocalDateTime.of(2026, 11, 10, 9, 0);
        List<AnalysisPlan.VersionPlans> history = List.of(
                new AnalysisPlan.VersionPlans(1, t1, Set.of("A", "B")),
                new AnalysisPlan.VersionPlans(2, t1.plusDays(2), Set.of("A")),
                new AnalysisPlan.VersionPlans(3, t3, Set.of("A", "B", "C")));
        Map<String, AnalysisPlan.Origin> origins = AnalysisPlan.origins(history, version -> version.publishedAt().equals(t3) ? 12 : 0);
        assertThat(origins.get("A")).isEqualTo(new AnalysisPlan.Origin(1, 0));
        assertThat(origins.get("A").preregistered()).isTrue();
        assertThat(origins.get("B")).isEqualTo(new AnalysisPlan.Origin(3, 12));
        assertThat(origins.get("C").preregistered()).isFalse();
        assertThat(AnalysisPlan.origins(List.of(), version -> 0)).isEmpty();
    }
}
