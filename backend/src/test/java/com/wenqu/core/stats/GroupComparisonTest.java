package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.wenqu.core.stats.GroupComparison.FTest;
import com.wenqu.core.stats.GroupComparison.Spec;
import com.wenqu.core.stats.GroupComparison.Welch;
import com.wenqu.core.stats.SurveyStatistics.Category;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 组间比较（ANA-06、ANA-08）。期望值由 src/test/resources/stats/check_group_comparison.py 独立算出：
 * 只用 Python 标准库按教科书公式计算，p 值用 Simpson 数值积分，t 分位数用二分。
 * sleep 数据另和 R 的 t.test(extra ~ group, data = sleep) 输出核对过：t = -1.8608，df = 17.776，
 * p = 0.07939，95% CI [-3.3654832, 0.2054832]（R 是第一组减第二组，这里是第二组减第一组，符号相反）。
 */
class GroupComparisonTest {

    private static final double[] SLEEP_1 = {0.7, -1.6, -0.2, -1.2, -0.1, 3.4, 3.7, 0.8, 0.0, 2.0};
    private static final double[] SLEEP_2 = {1.9, 0.8, 1.1, 0.1, -0.1, 4.4, 5.5, 1.6, 4.6, 3.4};
    private static final double[] A = {2, 3, 3, 4, 5, 3, 4};
    private static final double[] B = {4, 5, 4, 6, 5, 5, 6, 4};
    private static final double[] C = {3, 4, 6, 7, 5, 6, 8, 7, 6};

    // ---------- 检验公式 ----------

    @Test
    void welchTestMatchesRSleepExample() {
        Welch welch = GroupComparison.welch(SLEEP_1, SLEEP_2);
        assertThat(welch.difference()).isCloseTo(1.58, within(1e-12));
        assertThat(welch.t()).isCloseTo(1.8608134674868533, within(1e-10));
        assertThat(welch.df()).isCloseTo(17.77647351617849, within(1e-10));
        assertThat(welch.p()).isCloseTo(0.07939414018735491, within(1e-7));
        assertThat(welch.ciLow()).isCloseTo(-0.2054832307116783, within(1e-6));
        assertThat(welch.ciHigh()).isCloseTo(3.3654832307116784, within(1e-6));
    }

    @Test
    void cohensDUsesPooledStandardDeviation() {
        assertThat(GroupComparison.cohensD(SLEEP_1, SLEEP_2)).isCloseTo(0.8321810813495397, within(1e-12));
    }

    @Test
    void welchAnovaOfTwoGroupsIsTheSquareOfWelchT() {
        FTest test = GroupComparison.welchAnova(List.of(SLEEP_1, SLEEP_2));
        assertThat(test.f()).isCloseTo(3.4626267607804464, within(1e-10));
        assertThat(test.df1()).isEqualTo(1);
        assertThat(test.df2()).isCloseTo(17.776473516178488, within(1e-10));
        assertThat(test.p()).isCloseTo(GroupComparison.welch(SLEEP_1, SLEEP_2).p(), within(1e-10));
    }

    @Test
    void welchAnovaOfThreeGroupsMatchesIndependentCalculation() {
        FTest test = GroupComparison.welchAnova(List.of(A, B, C));
        assertThat(test.f()).isCloseTo(7.6270581592944575, within(1e-10));
        assertThat(test.df1()).isEqualTo(2);
        assertThat(test.df2()).isCloseTo(13.510576556934364, within(1e-10));
        assertThat(test.p()).isCloseTo(0.0060675018284502835, within(1e-6));
    }

    @Test
    void classicAnovaMatchesIndependentCalculation() {
        FTest test = GroupComparison.classicAnova(List.of(A, B, C));
        assertThat(test.f()).isCloseTo(7.59803857039426, within(1e-10));
        assertThat(test.df2()).isEqualTo(21);
        assertThat(test.p()).isCloseTo(0.003291219072532048, within(1e-6));
    }

    @Test
    void etaSquaredIsBetweenOverTotalSumOfSquares() {
        assertThat(GroupComparison.etaSquared(List.of(A, B, C))).isCloseTo(0.41982663153473093, within(1e-12));
        assertThat(GroupComparison.etaSquared(List.of(new double[] {3, 3}, new double[] {3, 3}))).isNull();
    }

    @Test
    void holmAdjustsInRankOrderAndKeepsMonotone() {
        assertThat(GroupComparison.holm(new double[] {0.01, 0.04, 0.03, 0.005})).containsExactly(0.03, 0.06, 0.06, 0.02);
        double[] withGap = GroupComparison.holm(new double[] {0.02, Double.NaN, 0.04});
        assertThat(withGap[0]).isEqualTo(0.04);
        assertThat(withGap[1]).isNaN();
        assertThat(withGap[2]).isEqualTo(0.04);
    }

    @Test
    void identicalAnswersHaveNoTest() {
        Welch welch = GroupComparison.welch(new double[] {3, 3}, new double[] {4, 4});
        assertThat(welch.difference()).isEqualTo(1);
        assertThat(welch.t()).isNaN();
        assertThat(welch.p()).isNaN();
    }

    // ---------- 完整结果 ----------

    @Test
    void twoGroupsUseWelchTOrientedFromLowestToHighestMean() {
        // 第一组均值更高：对比要从均值低的组指向高的组，t 为正
        Map<String, Object> result = run(List.of(category("甲"), category("乙")), rows(sample("甲", SLEEP_2), sample("乙", SLEEP_1)));
        assertThat(result.get("id")).isEqualTo("compare:组别:得分");
        assertThat(result.get("method")).isEqualTo("welch_t");
        assertThat(result.get("statistic")).isEqualTo(1.861);
        assertThat(result.get("df")).isEqualTo(17.78);
        assertThat((double) result.get("pValue")).isCloseTo(0.07939414018735491, within(1e-7));
        assertThat(result.get("significant")).isEqualTo(false);
        assertThat(result.get("n")).isEqualTo(20);
        assertThat(result.get("lowN")).isEqualTo(false);
        assertThat(result.get("contrast")).isEqualTo(Map.of("from", "乙", "to", "甲", "fromLabel", "标签乙", "toLabel", "标签甲",
                "difference", 1.58, "ciLow", -0.21, "ciHigh", 3.37));
        assertThat(result.get("effect")).isEqualTo(Map.of("kind", "d", "value", 0.83, "magnitude", "large"));
        assertThat(result.get("posthoc")).isEqualTo(List.of());
        Map<String, Object> second = group(result, 1);
        assertThat(second).containsEntry("label", "标签乙").containsEntry("n", 10).containsEntry("mean", 0.75).containsEntry("sd", 1.79)
                .containsEntry("ciLow", -0.53).containsEntry("ciHigh", 2.03).containsEntry("tested", true);
    }

    @Test
    void threeGroupsUseWelchAnovaWithHolmCorrectedPairs() {
        Map<String, Object> result = run(List.of(category("a"), category("b"), category("c")), rows(sample("a", A), sample("b", B), sample("c", C)));
        assertThat(result.get("method")).isEqualTo("welch_anova");
        assertThat(result.get("statistic")).isEqualTo(7.627);
        assertThat(result.get("df1")).isEqualTo(2.0);
        assertThat(result.get("df2")).isEqualTo(13.51);
        assertThat(result.get("df")).isNull();
        assertThat((double) result.get("pValue")).isCloseTo(0.0060675018284502835, within(1e-6));
        assertThat(result.get("significant")).isEqualTo(true);
        assertThat(result.get("effect")).isEqualTo(Map.of("kind", "eta_squared", "value", 0.42, "magnitude", "large"));
        assertThat(result.get("contrast")).isEqualTo(Map.of("from", "a", "to", "c", "fromLabel", "标签a", "toLabel", "标签c",
                "difference", 2.35, "ciLow", 0.98, "ciHigh", 3.72));
        assertThat(result.get("lowN")).isEqualTo(true);
        assertThat(notes(result)).contains("“标签a”“标签b”“标签c”组少于 10 份，结果可能随新答卷明显变化。");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pairs = (List<Map<String, Object>>) result.get("posthoc");
        assertThat(pairs).hasSize(3);
        assertThat(pairs.get(0)).containsEntry("from", "a").containsEntry("to", "b").containsEntry("difference", 1.45)
                .containsEntry("t", 3.062).containsEntry("df", 11.94).containsEntry("significant", true);
        assertThat((double) pairs.get(0).get("pAdjusted")).isCloseTo(0.019813018576691377, within(1e-7));
        assertThat((double) pairs.get(1).get("pAdjusted")).isCloseTo(0.00785292272784155, within(1e-7));
        assertThat((double) pairs.get(2).get("pAdjusted")).isCloseTo(0.1565788036790955, within(1e-7));
        assertThat(pairs.get(2)).containsEntry("significant", false);
    }

    @Test
    void zeroVarianceGroupFallsBackToClassicAnova() {
        Map<String, Object> result = run(List.of(category("z"), category("y"), category("x")),
                rows(sample("z", new double[] {4, 4, 4, 4}), sample("y", new double[] {2, 3, 4, 3, 2}), sample("x", new double[] {5, 6, 5, 7, 6})));
        assertThat(result.get("method")).isEqualTo("anova");
        assertThat(result.get("statistic")).isEqualTo(22.351);
        assertThat(result.get("df2")).isEqualTo(11.0);
        assertThat((double) result.get("pValue")).isCloseTo(0.00013347211970504702, within(1e-6));
        assertThat(result.get("effect")).isEqualTo(Map.of("kind", "eta_squared", "value", 0.803, "magnitude", "large"));
        assertThat(notes(result)).anyMatch(note -> note.contains("改用假设各组方差相等的单因素方差分析"));
    }

    @Test
    void groupsTooSmallToTestAreListedButNotTested() {
        List<Map<String, Object>> rows = rows(sample("a", new double[] {3, 4, 5}), sample("b", new double[] {2}));
        rows.add(Map.of("组别", "a"));
        rows.add(Map.of("得分", 3));
        Map<String, Object> result = run(List.of(category("a"), category("b"), category("c")), rows);
        assertThat(result.get("total")).isEqualTo(6);
        assertThat(result.get("n")).isEqualTo(3);
        assertThat(result.get("method")).isNull();
        assertThat(result.get("pValue")).isNull();
        assertThat(result.get("contrast")).isNull();
        assertThat(group(result, 1)).containsEntry("n", 1).containsEntry("mean", 2.0).containsEntry("sd", null).containsEntry("tested", false);
        assertThat(group(result, 2)).containsEntry("n", 0).containsEntry("mean", null);
        assertThat(notes(result)).containsExactly(
                "2 份答卷没有分组或没有回答这一项，不参与比较。",
                "“标签c”组没有答卷。",
                "“标签b”组只有 1 份答卷，不参与检验。",
                "“标签a”组少于 10 份，结果可能随新答卷明显变化。",
                "参与检验的组不足两个（每组至少需要 2 份答卷），无法检验。");
    }

    @Test
    void identicalAnswersInEveryGroupCannotBeTested() {
        Map<String, Object> result = run(List.of(category("a"), category("b")), rows(sample("a", new double[] {3, 3}), sample("b", new double[] {4, 4})));
        assertThat(result.get("method")).isNull();
        assertThat(notes(result)).contains("每组内的回答都完全相同（标准差为 0），无法检验。");
    }

    @Test
    void openCategoriesComeFromObservedValuesInOrder() {
        Map<String, Object> result = run(List.of(), rows(sample("朋友圈", new double[] {1, 2}), sample("课程群", new double[] {3, 4})));
        assertThat(group(result, 0)).containsEntry("value", "朋友圈").containsEntry("label", "朋友圈");
        assertThat(group(result, 1)).containsEntry("value", "课程群");
        assertThat(result.get("method")).isEqualTo("welch_t");
    }

    @Test
    void valuesOutsideDeclaredCategoriesAreIgnored() {
        Map<String, Object> result = run(List.of(category("a"), category("b")),
                rows(sample("a", new double[] {1, 2}), sample("b", new double[] {3, 4}), sample("其他", new double[] {9})));
        assertThat(result.get("n")).isEqualTo(4);
        assertThat(notes(result)).first().isEqualTo("1 份答卷没有分组或没有回答这一项，不参与比较。");
    }

    // ---------- 构造数据 ----------

    private static Category category(String value) {
        return new Category(value, "标签" + value);
    }

    private record Sample(String group, double[] values) {
    }

    private static Sample sample(String group, double[] values) {
        return new Sample(group, values);
    }

    private static List<Map<String, Object>> rows(Sample... samples) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Sample sample : samples) {
            for (double value : sample.values()) {
                rows.add(Map.of("组别", sample.group(), "得分", value));
            }
        }
        return rows;
    }

    private static Map<String, Object> run(List<Category> categories, List<Map<String, Object>> rows) {
        Spec spec = new Spec("组别", "组别", "得分", "得分", true, categories,
                response -> response.get("组别") == null ? null : String.valueOf(response.get("组别")),
                response -> response.get("得分") instanceof Number number ? number.doubleValue() : null);
        return GroupComparison.run(spec, rows);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> group(Map<String, Object> result, int index) {
        return ((List<Map<String, Object>>) result.get("groups")).get(index);
    }

    @SuppressWarnings("unchecked")
    private static List<String> notes(Map<String, Object> result) {
        return (List<String>) result.get("notes");
    }
}
