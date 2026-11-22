package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.wenqu.core.stats.Robustness.Answer;
import com.wenqu.core.stats.Robustness.Pair;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 结论体检（ANA-19）。统计期望值由 src/test/resources/stats/check_robustness.py 独立算出：
 * 均值、标准差按统计层显示的两位小数，d = (m条件 - m基线) / sd基线；比例以作答人数为基数，Δ 单位是百分点；
 * 卡方 df=1 时 p = erfc(sqrt(x/2))，调整残差 r = (O-E)/sqrt(E(1-行/N)(1-列/N))。
 */
class RobustnessTest {

    private static final SurveyStatistics STATS = new SurveyStatistics(QuestionTypes.builtIn());
    private static final Robustness ROBUSTNESS = new Robustness(STATS);

    // ---------- 构造数据 ----------

    private static Map<String, Object> item(String code, String type, Map<String, Object> props, String... tags) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", "id_" + code);
        item.put("code", code);
        item.put("type", type);
        item.put("title", "题目" + code);
        item.put("props", props);
        item.put("tags", List.of(tags));
        return item;
    }

    private static Map<String, Object> likert(String code, String... tags) {
        return item(code, "likert", Map.of("levels", 5), tags);
    }

    private static Map<String, Object> choice(String code, String type, String... values) {
        return item(code, type, Map.of("choices", Arrays.stream(values).map(value -> Map.of("value", value, "label", "标签" + value)).toList()));
    }

    @SafeVarargs
    private static SurveyDefinition survey(Map<String, Object>... items) {
        Map<String, Object> block = Map.of("id", "b1", "title", "题组", "items", List.of(items));
        return SurveyReader.read(Map.of("meta", Map.of("title", "测试"), "settings", Map.of(), "blocks", List.of(block)));
    }

    /** count 份相同的答卷。 */
    private static List<Answer> copies(int count, Map<String, Object> values, boolean flagged, boolean speeding, String channel) {
        List<Answer> answers = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            answers.add(new Answer(values, flagged, speeding, channel));
        }
        return answers;
    }

    private static List<Answer> clean(int count, Map<String, Object> values) {
        return copies(count, values, false, false, null);
    }

    private static List<Answer> flagged(int count, Map<String, Object> values) {
        return copies(count, values, true, false, null);
    }

    @SafeVarargs
    private static List<Answer> all(List<Answer>... groups) {
        List<Answer> answers = new ArrayList<>();
        for (List<Answer> group : groups) {
            answers.addAll(group);
        }
        return answers;
    }

    private static Map<String, Object> check(SurveyDefinition survey, List<Answer> answers) {
        return ROBUSTNESS.check(survey, answers, List.of(), null);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> tree, String key) {
        return (List<Map<String, Object>>) tree.get(key);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> tree, String key) {
        return (Map<String, Object>) tree.get(key);
    }

    @SuppressWarnings("unchecked")
    private static List<String> notes(Map<String, Object> report) {
        return (List<String>) report.get("notes");
    }

    private static Map<String, Object> finding(Map<String, Object> report, String id) {
        return list(report, "findings").stream().filter(finding -> id.equals(finding.get("id"))).findFirst().orElseThrow();
    }

    private static Map<String, Object> result(Map<String, Object> finding, String scenario) {
        return list(finding, "results").stream().filter(result -> scenario.equals(result.get("scenario"))).findFirst().orElseThrow();
    }

    private static Map<String, Object> scenario(Map<String, Object> report, String id) {
        return list(report, "scenarios").stream().filter(scenario -> id.equals(scenario.get("id"))).findFirst().orElseThrow();
    }

    // ---------- 数值结果 ----------

    /** 基线 20 份 4 分、20 份 2 分：mean=3.00，sd=sqrt(40/39)=1.01。可疑答卷是其中 flaggedTwos 份 2 分。 */
    private static Map<String, Object> numericCase(int flaggedTwos) {
        List<Answer> answers = all(clean(20, Map.of("s", 4)), clean(20 - flaggedTwos, Map.of("s", 2)), flagged(flaggedTwos, Map.of("s", 2)));
        return check(survey(likert("s")), answers);
    }

    private static void assertNumeric(Map<String, Object> report, int n, double mean, double d, String verdict) {
        Map<String, Object> finding = finding(report, "summary:s");
        assertThat(finding).containsEntry("kind", "numeric").containsEntry("title", "题目s");
        assertThat(map(finding, "baseline")).containsEntry("n", 40).containsEntry("mean", 3.0).containsEntry("sd", 1.01);
        assertThat(result(finding, "exclude_flagged")).containsEntry("n", n).containsEntry("mean", mean).containsEntry("d", d).containsEntry("verdict", verdict);
    }

    /** 排除 2 份：[4]×20+[2]×18，mean=3.05，d=0.05/1.01=0.0495 → stable。 */
    @Test
    void smallMeanChangeIsStable() {
        Map<String, Object> report = numericCase(2);

        assertNumeric(report, 38, 3.05, 0.05, "stable");
        assertThat(finding(report, "summary:s")).containsEntry("overall", "stable");
    }

    /** 排除 8 份：mean=3.25，d=0.2475 → shifted。 */
    @Test
    void moderateMeanChangeIsShifted() {
        Map<String, Object> report = numericCase(8);

        assertNumeric(report, 32, 3.25, 0.25, "shifted");
        assertThat(finding(report, "summary:s")).containsEntry("overall", "shifted");
    }

    /** 排除 14 份：mean=3.54，d=0.5347 → 0.53，changed。 */
    @Test
    void largeMeanChangeIsChanged() {
        assertNumeric(numericCase(14), 26, 3.54, 0.53, "changed");
    }

    /** 只剩 5 份 4 分：mean=4.00，d=0.99，但 n < 10，样本不足；唯一适用的条件不足时 overall 也是 insufficient。 */
    @Test
    void smallConditionIsInsufficient() {
        List<Answer> answers = all(clean(5, Map.of("s", 4)), flagged(15, Map.of("s", 4)), flagged(20, Map.of("s", 2)));
        Map<String, Object> report = check(survey(likert("s")), answers);

        assertNumeric(report, 5, 4.0, 0.99, "insufficient");
        assertThat(finding(report, "summary:s")).containsEntry("overall", "insufficient");
    }

    /** 基线 20 份全是 3 分，sd=0：排除后均值不变就是 stable，d 没有定义。 */
    @Test
    void zeroBaselineSpreadComparesMeansOnly() {
        Map<String, Object> report = check(survey(likert("s")), all(clean(18, Map.of("s", 3)), flagged(2, Map.of("s", 3))));

        Map<String, Object> flagged = result(finding(report, "summary:s"), "exclude_flagged");
        assertThat(flagged).containsEntry("verdict", "stable").containsEntry("d", null);
        assertThat(Robustness.numericVerdict(12, 3.0, 0.0, 3.5)).isEqualTo("changed");
        assertThat(Robustness.numericVerdict(12, 3.0, null, 3.0)).isEqualTo("stable");
    }

    /** 没有可疑、没有过快：两个条件都不适用，不算稳定的证据，overall 是 insufficient。 */
    @Test
    void nothingToExcludeIsNotApplicable() {
        Map<String, Object> report = check(survey(likert("s")), clean(30, Map.of("s", 4)));

        assertThat(scenario(report, "exclude_flagged")).containsEntry("status", "not_applicable").containsEntry("excluded", 0)
                .containsEntry("note", "没有可排除的答卷").containsEntry("n", 30);
        assertThat(scenario(report, "exclude_speeding")).containsEntry("status", "not_applicable");
        Map<String, Object> finding = finding(report, "summary:s");
        assertThat(list(finding, "results")).extracting(result -> result.get("verdict")).containsExactly("not_applicable", "not_applicable");
        assertThat(finding).containsEntry("overall", "insufficient");
        assertThat(map(report, "summary")).containsEntry("total", 1).containsEntry("stable", 0).containsEntry("insufficient", 1);
    }

    /** 过快是可疑的一部分：排除可疑（8 份 2 分，shifted）比排除过快（2 份 2 分，stable）更坏，overall 取 shifted。 */
    @Test
    void overallTakesTheWorstApplicableScenario() {
        List<Answer> answers = all(clean(20, Map.of("s", 4)), clean(12, Map.of("s", 2)),
                copies(2, Map.of("s", 2), true, true, null), flagged(6, Map.of("s", 2)));
        Map<String, Object> report = check(survey(likert("s")), answers);

        Map<String, Object> finding = finding(report, "summary:s");
        assertThat(result(finding, "exclude_speeding")).containsEntry("n", 38).containsEntry("verdict", "stable");
        assertThat(result(finding, "exclude_flagged")).containsEntry("n", 32).containsEntry("verdict", "shifted");
        assertThat(finding).containsEntry("overall", "shifted");
        assertThat(scenario(report, "exclude_speeding")).containsEntry("excluded", 2).containsEntry("status", "ok");
    }

    @Test
    void overallIgnoresInsufficientAndNotApplicable() {
        assertThat(Robustness.overall(List.of("stable", "shifted", "insufficient"))).isEqualTo("shifted");
        assertThat(Robustness.overall(List.of("shifted", "reversed", "stable"))).isEqualTo("reversed");
        assertThat(Robustness.overall(List.of("emerged", "weakened"))).isEqualTo("emerged");
        assertThat(Robustness.overall(List.of("not_applicable", "insufficient"))).isEqualTo("insufficient");
        assertThat(Robustness.overall(List.of())).isEqualTo("insufficient");
    }

    // ---------- 选项结果 ----------

    /** 单选 a、b、c，基线计数 counts，其中 flaggedA 份选 a 的是可疑答卷。 */
    private static Map<String, Object> optionCase(int a, int b, int c, int flaggedA) {
        List<Answer> answers = all(clean(a - flaggedA, Map.of("p", "a")), flagged(flaggedA, Map.of("p", "a")), clean(b, Map.of("p", "b")), clean(c, Map.of("p", "c")));
        return result(finding(check(survey(choice("p", "single_choice", "a", "b", "c")), answers), "summary:p"), "exclude_flagged");
    }

    /** 12/10/8 排除 4 份 a：8/10/8，首选项从 a 变成 b，a 的比例 40.0% → 30.8%，Δ=-9.2 ≥ 5 → changed。 */
    @Test
    void topOptionChangeIsChanged() {
        assertThat(optionCase(12, 10, 8, 4)).containsEntry("n", 26).containsEntry("top", List.of("标签b"))
                .containsEntry("option", "标签a").containsEntry("delta", -9.2).containsEntry("verdict", "changed");
    }

    /** 20/10/10 排除 4 份 a：a 50.0% → 44.4%，Δ=-5.6 → shifted。 */
    @Test
    void fivePointShiftIsShifted() {
        assertThat(optionCase(20, 10, 10, 4)).containsEntry("top", List.of("标签a")).containsEntry("delta", -5.6).containsEntry("verdict", "shifted");
    }

    /** 30/10/10 排除 12 份 a：a 60.0% → 47.4%，Δ=-12.6，首选项没变也是 changed。 */
    @Test
    void tenPointShiftIsChanged() {
        assertThat(optionCase(30, 10, 10, 12)).containsEntry("delta", -12.6).containsEntry("verdict", "changed");
    }

    /** 20/10/10 排除 1 份 a：a 50.0% → 48.7%，Δ=-1.3 → stable。 */
    @Test
    void smallShiftIsStable() {
        assertThat(optionCase(20, 10, 10, 1)).containsEntry("n", 39).containsEntry("delta", -1.3).containsEntry("verdict", "stable");
    }

    /** 11/10/9 排除 2 份 a：9/10/9，首选项从 a 变成 b，但 a 只从 36.7% 变成 32.1%，Δ=-4.5 &lt; 5 → stable。 */
    @Test
    void topChangeWithoutFivePointsIsStable() {
        assertThat(optionCase(11, 10, 9, 2)).containsEntry("n", 28).containsEntry("top", List.of("标签b"))
                .containsEntry("option", "标签a").containsEntry("delta", -4.5).containsEntry("verdict", "stable");
    }

    @Test
    void fewOptionAnswersAreInsufficient() {
        assertThat(optionCase(12, 2, 2, 8)).containsEntry("n", 8).containsEntry("verdict", "insufficient");
    }

    /**
     * 多选，基数是作答人数：10×[a,b]、5×[c]、5×[a]（可疑）。基线 a=15 是首选项；
     * 排除后 a=10、b=10 并列，首选项集合变了 → changed；b 50.0% → 66.7%，Δ=+16.7 最大。
     */
    @Test
    void multipleChoiceTopSetComparesTies() {
        List<Answer> answers = all(clean(10, Map.of("m", List.of("a", "b"))), clean(5, Map.of("m", List.of("c"))), flagged(5, Map.of("m", List.of("a"))));
        Map<String, Object> finding = finding(check(survey(choice("m", "multiple_choice", "a", "b", "c")), answers), "summary:m");

        assertThat(finding).containsEntry("kind", "options");
        assertThat(map(finding, "baseline")).containsEntry("n", 20).containsEntry("top", List.of("标签a"));
        assertThat(result(finding, "exclude_flagged")).containsEntry("n", 15).containsEntry("top", List.of("标签a", "标签b"))
                .containsEntry("option", "标签b").containsEntry("delta", 16.7).containsEntry("verdict", "changed");
    }

    @Test
    void optionVerdictThresholds() {
        Set<String> a = Set.of("a");
        Set<String> b = Set.of("b");
        assertThat(Robustness.optionVerdict(10, a, a, 4.99)).isEqualTo("stable");
        assertThat(Robustness.optionVerdict(10, a, a, 5)).isEqualTo("shifted");
        assertThat(Robustness.optionVerdict(10, a, a, 9.99)).isEqualTo("shifted");
        assertThat(Robustness.optionVerdict(10, a, a, 10)).isEqualTo("changed");
        // 首选项变了要有 5 个百分点撑着。
        assertThat(Robustness.optionVerdict(10, a, b, 4.99)).isEqualTo("stable");
        assertThat(Robustness.optionVerdict(10, a, b, 5)).isEqualTo("changed");
        assertThat(Robustness.optionVerdict(9, a, b, 30)).isEqualTo("insufficient");
    }

    // ---------- 交叉表 ----------

    private static final SurveyDefinition CROSS = survey(choice("g", "single_choice", "x", "y"), choice("c", "single_choice", "p", "q"));

    /** 2×2 表 [[xp, xq], [yp, yq]] 展开成答卷。 */
    private static List<Answer> table(int[][] counts, boolean isFlagged) {
        String[] rows = {"x", "y"};
        String[] columns = {"p", "q"};
        List<Answer> answers = new ArrayList<>();
        for (int r = 0; r < 2; r++) {
            for (int c = 0; c < 2; c++) {
                answers.addAll(copies(counts[r][c], Map.of("g", rows[r], "c", columns[c]), isFlagged, false, null));
            }
        }
        return answers;
    }

    private static Map<String, Object> crosstabCase(int[][] kept, int[][] excluded) {
        Map<String, Object> report = ROBUSTNESS.check(CROSS, all(table(kept, false), table(excluded, true)), List.of(new Pair("g", "c")), null);
        return finding(report, "crosstab:g:c");
    }

    /**
     * 基线 [[20,10],[10,20]]：x²=6.67，p=0.009823274507519242，V=0.333，主要差异格 x/p 残差 +2.58。
     * 排除 1 份 x/p：[[19,10],[10,20]]，p=0.01343246108983029，V=0.322，残差 +2.47，仍显著同号 → stable。
     */
    @Test
    void crosstabStaysSignificant() {
        Map<String, Object> finding = crosstabCase(new int[][] {{19, 10}, {10, 20}}, new int[][] {{1, 0}, {0, 0}});

        assertThat(finding).containsEntry("kind", "crosstab").containsEntry("title", "题目g × 题目c").containsEntry("overall", "stable");
        Map<String, Object> baseline = map(finding, "baseline");
        assertThat(baseline).containsEntry("n", 60).containsEntry("significant", true).containsEntry("cramersV", 0.333);
        assertThat((Double) baseline.get("pValue")).isCloseTo(0.009823274507519242, within(1e-9));
        assertThat(map(baseline, "cell")).containsEntry("row", "x").containsEntry("column", "p")
                .containsEntry("rowLabel", "标签x").containsEntry("columnLabel", "标签p").containsEntry("residual", 2.58);
        Map<String, Object> flagged = result(finding, "exclude_flagged");
        assertThat(flagged).containsEntry("n", 59).containsEntry("cramersV", 0.322).containsEntry("residual", 2.47).containsEntry("verdict", "stable");
        assertThat((Double) flagged.get("pValue")).isCloseTo(0.01343246108983029, within(1e-9));
    }

    /** 排除 8 份 x/p：[[12,10],[10,20]]，p=0.12610888075747825 不再显著，残差 +1.53 同号 → weakened。 */
    @Test
    void crosstabLosesSignificance() {
        Map<String, Object> flagged = result(crosstabCase(new int[][] {{12, 10}, {10, 20}}, new int[][] {{8, 0}, {0, 0}}), "exclude_flagged");

        assertThat(flagged).containsEntry("significant", false).containsEntry("residual", 1.53).containsEntry("verdict", "weakened");
        assertThat((Double) flagged.get("pValue")).isCloseTo(0.12610888075747825, within(1e-9));
    }

    /** 基线 [[30,15],[15,30]] 残差 +3.16，排除可疑后 [[5,15],[15,5]] 残差 -3.16，两边都显著（p=0.00157）→ reversed。 */
    @Test
    void crosstabReverses() {
        Map<String, Object> finding = crosstabCase(new int[][] {{5, 15}, {15, 5}}, new int[][] {{25, 0}, {0, 25}});

        assertThat(map(map(finding, "baseline"), "cell")).containsEntry("residual", 3.16);
        assertThat(result(finding, "exclude_flagged")).containsEntry("residual", -3.16).containsEntry("cramersV", 0.5).containsEntry("verdict", "reversed");
        assertThat(finding).containsEntry("overall", "reversed");
    }

    /** 基线 [[15,15],[15,15]] 不显著（x²=0，p=1），排除可疑后 [[15,5],[5,15]] 显著 → emerged。 */
    @Test
    void crosstabEmerges() {
        Map<String, Object> finding = crosstabCase(new int[][] {{15, 5}, {5, 15}}, new int[][] {{0, 10}, {10, 0}});

        assertThat(map(finding, "baseline")).containsEntry("significant", false);
        assertThat(result(finding, "exclude_flagged")).containsEntry("significant", true).containsEntry("verdict", "emerged");
    }

    /** 排除后只剩 14 份：n < 20，仍给出数字，判为 insufficient。 */
    @Test
    void smallCrosstabIsInsufficientButKeepsNumbers() {
        Map<String, Object> flagged = result(crosstabCase(new int[][] {{5, 2}, {2, 5}}, new int[][] {{15, 8}, {8, 15}}), "exclude_flagged");

        assertThat(flagged).containsEntry("n", 14).containsEntry("verdict", "insufficient").containsKey("pValue").containsKey("residual");
    }

    @Test
    void crosstabVerdictRules() {
        assertThat(Robustness.crosstabVerdict(true, 2.0, true, 1.5)).isEqualTo("stable");
        assertThat(Robustness.crosstabVerdict(true, 2.0, false, 1.0)).isEqualTo("weakened");
        assertThat(Robustness.crosstabVerdict(true, 2.0, false, -1.0)).isEqualTo("reversed");
        assertThat(Robustness.crosstabVerdict(false, 0.5, true, -2.5)).isEqualTo("emerged");
        // 两边都不显著时方向翻转只是噪声。
        assertThat(Robustness.crosstabVerdict(false, 0.5, false, -0.5)).isEqualTo("stable");
    }

    // ---------- 渠道 ----------

    @Test
    void singleChannelIsSkippedWithReason() {
        Map<String, Object> report = ROBUSTNESS.check(survey(likert("s")), copies(30, Map.of("s", 4), false, false, "A"), List.of(), "渠道");

        assertThat(list(report, "scenarios")).extracting(s -> s.get("id")).containsExactly("exclude_flagged", "exclude_speeding");
        assertThat(notes(report)).containsExactly("没有按渠道分组比较：只有一个渠道。");
    }

    @Test
    void smallOtherChannelsAreSkippedWithReason() {
        List<Answer> answers = all(copies(30, Map.of("s", 4), false, false, "A"), copies(5, Map.of("s", 2), false, false, "B"));
        Map<String, Object> report = ROBUSTNESS.check(survey(likert("s")), answers, List.of(), "渠道");

        assertThat(list(report, "scenarios")).hasSize(2);
        assertThat(notes(report)).containsExactly("没有按渠道分组比较：其他渠道样本不足 10 份。");
    }

    /**
     * 基线 [4]×15（A）+[2]×12（B）+[3]×3（C）：mean=3.10，sd=0.96。
     * A：mean=4.00，d=0.9375→0.94；B：mean=2.00，d=-1.1458→-1.15，都是 changed。C 只有 3 份，不单独比较。
     */
    @Test
    void eachQualifiedChannelIsAScenario() {
        List<Answer> answers = all(copies(15, Map.of("s", 4), false, false, "A"), copies(12, Map.of("s", 2), false, false, "B"),
                copies(3, Map.of("s", 3), false, false, "C"));
        Map<String, Object> report = ROBUSTNESS.check(survey(likert("s")), answers, List.of(), "渠道");

        assertThat(scenario(report, "channel:A")).containsEntry("label", "渠道：A").containsEntry("n", 15).containsEntry("excluded", 15).containsEntry("status", "ok");
        assertThat(scenario(report, "channel:B")).containsEntry("n", 12);
        assertThat(notes(report)).containsExactly("渠道“C”样本不足 10 份，没有单独比较。");
        Map<String, Object> finding = finding(report, "summary:s");
        assertThat(map(finding, "baseline")).containsEntry("mean", 3.1).containsEntry("sd", 0.96);
        assertThat(result(finding, "channel:A")).containsEntry("mean", 4.0).containsEntry("d", 0.94).containsEntry("verdict", "changed");
        assertThat(result(finding, "channel:B")).containsEntry("mean", 2.0).containsEntry("d", -1.15).containsEntry("verdict", "changed");
    }

    @Test
    void responsesWithoutChannelAreCounted() {
        List<Answer> answers = all(copies(10, Map.of("s", 4), false, false, "A"), copies(10, Map.of("s", 4), false, false, "B"),
                copies(2, Map.of("s", 4), false, false, null));
        Map<String, Object> report = ROBUSTNESS.check(survey(likert("s")), answers, List.of(), "来源");

        assertThat(scenario(report, "channel:A")).containsEntry("excluded", 12);
        assertThat(notes(report)).containsExactly("2 份答卷没有来源信息，不参与分渠道比较。");
    }

    // ---------- 跳过、排序、汇总 ----------

    @Test
    void consentAttentionAndTextItemsAreSkipped() {
        Map<String, Object> matrix = item("m", "matrix_single", Map.of(
                "rows", List.of(Map.of("value", "r1", "label", "标签r1")),
                "columns", List.of(Map.of("value", "c1", "label", "一", "score", 1), Map.of("value", "c2", "label", "二", "score", 2))));
        SurveyDefinition survey = survey(item("ok", "consent", Map.of()), likert("att", "attention-check"), item("t", "short_text", Map.of()), likert("s"), matrix);
        Map<String, Object> values = Map.of("ok", true, "att", 3, "t", "文字", "s", 4, "m", Map.of("r1", "c1"));

        Map<String, Object> report = check(survey, all(clean(20, values), flagged(2, values)));

        assertThat(list(report, "findings")).extracting(f -> f.get("id")).containsExactlyInAnyOrder("summary:s", "summary:m.r1");
        assertThat(finding(report, "summary:m.r1")).containsEntry("title", "题目m · 标签r1").containsEntry("kind", "numeric");
    }

    /** s 排除后变化大，t 只有可疑答卷答了（排除后 n=0），p 全选 a：顺序是 changed、insufficient、stable。 */
    @Test
    void findingsAreSortedBySeverityAndSummarized() {
        SurveyDefinition survey = survey(choice("p", "single_choice", "a", "b"), likert("t"), likert("s"));
        List<Answer> answers = all(clean(20, Map.of("s", 4, "p", "a")), clean(6, Map.of("s", 2, "p", "a")), flagged(14, Map.of("s", 2, "p", "a", "t", 3)));

        Map<String, Object> report = check(survey, answers);

        assertThat(list(report, "findings")).extracting(f -> f.get("id"), f -> f.get("overall"))
                .containsExactly(org.assertj.core.groups.Tuple.tuple("summary:s", "changed"), org.assertj.core.groups.Tuple.tuple("summary:t", "insufficient"),
                        org.assertj.core.groups.Tuple.tuple("summary:p", "stable"));
        assertThat(map(report, "summary")).containsEntry("total", 3).containsEntry("stable", 1).containsEntry("sensitive", 1).containsEntry("insufficient", 1);
        assertThat(map(report, "baseline")).containsEntry("n", 40);
    }

    private static Map<String, Object> background(String code) {
        return item(code, "single_choice",
                Map.of("choices", List.of(Map.of("value", "x", "label", "标签x"), Map.of("value", "y", "label", "标签y"))), Robustness.BACKGROUND_TAG);
    }

    /**
     * 背景题 g 和普通题 c 的分布一样：基线 x 38 份、y 30 份（55.882%、44.118%），排除 8 份可疑（都是 x/p）后各 30 份（50%）。
     * 最大变化 x −5.882 → −5.9 个百分点。c 是结论：首选项从 x 变成 x、y 并列且 Δ ≥ 5 → changed。g 是背景题：只看比例 → shifted。
     * g 归入样本构成，不计入汇总，也不进解读摘要；g × c 的交叉表仍是结论。
     */
    @Test
    void backgroundItemsDescribeCompositionNotConclusions() {
        SurveyDefinition survey = survey(background("g"), choice("c", "single_choice", "p", "q"));
        List<Answer> answers = all(table(new int[][] {{20, 10}, {10, 20}}, false), table(new int[][] {{8, 0}, {0, 0}}, true));

        Map<String, Object> report = ROBUSTNESS.check(survey, answers, List.of(new Pair("g", "c")), null);

        assertThat(list(report, "composition")).extracting(f -> f.get("id"), f -> f.get("title"), f -> f.get("overall"))
                .containsExactly(org.assertj.core.groups.Tuple.tuple("summary:g", "题目g", "shifted"));
        Map<String, Object> composition = list(report, "composition").get(0);
        assertThat(result(composition, "exclude_flagged")).containsEntry("option", "标签x").containsEntry("delta", -5.9).containsEntry("verdict", "shifted");
        assertThat(list(report, "findings")).extracting(f -> f.get("id")).containsExactlyInAnyOrder("summary:c", "crosstab:g:c");
        assertThat(finding(report, "summary:c")).containsEntry("overall", "changed");
        assertThat(map(report, "summary")).containsEntry("total", 2);
        assertThat(Robustness.digest(report)).containsKeys("summary:c", "crosstab:g:c").doesNotContainKey("summary:g");
    }

    /** 基线 x 11 份、y 10 份（52.381%），排除 1 份可疑 x 后各 10 份：首选项变成并列，但只差 2.4 个百分点，结论和背景题都判 stable。 */
    @Test
    void oneVoteTieIsStable() {
        SurveyDefinition survey = survey(background("g"), choice("c", "single_choice", "x", "y"));
        List<Answer> answers = all(clean(10, Map.of("g", "x", "c", "x")), clean(10, Map.of("g", "y", "c", "y")), flagged(1, Map.of("g", "x", "c", "x")));

        Map<String, Object> report = check(survey, answers);

        assertThat(result(list(report, "composition").get(0), "exclude_flagged")).containsEntry("delta", -2.4).containsEntry("verdict", "stable");
        assertThat(result(finding(report, "summary:c"), "exclude_flagged")).containsEntry("top", List.of("标签x", "标签y"))
                .containsEntry("delta", -2.4).containsEntry("verdict", "stable");
    }

    @Test
    void proportionVerdictThresholds() {
        assertThat(Robustness.proportionVerdict(9, 30)).isEqualTo("insufficient");
        assertThat(Robustness.proportionVerdict(30, 10)).isEqualTo("changed");
        assertThat(Robustness.proportionVerdict(30, 5)).isEqualTo("shifted");
        assertThat(Robustness.proportionVerdict(30, 4.9)).isEqualTo("stable");
    }

    @Test
    void reportWithoutBackgroundItemsHasEmptyComposition() {
        assertThat(list(numericCase(2), "composition")).isEmpty();
    }

    @Test
    void digestListsApplicableScenarioVerdicts() {
        Map<String, Map<String, Object>> digest = Robustness.digest(numericCase(8));

        assertThat(digest.get("summary:s")).containsEntry("overall", "shifted");
        assertThat(digest.get("summary:s").get("scenarios")).isEqualTo(List.of(Map.of("label", "排除可疑答卷", "verdict", "shifted")));
    }
    /**
     * 组间比较（ANA-06）：基线里乙组均值更高（可疑答卷拉高了乙组），排除可疑答卷后甲组更高，方向反了。
     * 基线 甲 = 6×4 + 6×5 + 20×1，均值 74/32 = 2.31；乙 = 6×2 + 6×3 + 20×5，均值 130/32 = 4.06；对比 甲 → 乙，差 1.75。
     * 排除可疑：甲 4.50，乙 2.50，乙 − 甲 = -2.00。
     */
    @Test
    void comparisonReversesWhenFlaggedAnswersAreExcluded() {
        SurveyDefinition survey = survey(likert("满意"), choice("组", "single_choice", "1", "2"));
        List<Answer> answers = all(
                clean(6, Map.of("组", "1", "满意", 4)), clean(6, Map.of("组", "1", "满意", 5)), flagged(20, Map.of("组", "1", "满意", 1)),
                clean(6, Map.of("组", "2", "满意", 2)), clean(6, Map.of("组", "2", "满意", 3)), flagged(20, Map.of("组", "2", "满意", 5)));
        GroupComparison.Spec spec = ComparisonVariables.spec(survey, List.of(), "组", "满意");

        Map<String, Object> report = ROBUSTNESS.check(survey, answers, List.of(), List.of(spec), null);

        Map<String, Object> finding = finding(report, "compare:组:满意");
        assertThat(finding).containsEntry("kind", "compare").containsEntry("title", "题目满意（按题目组比较）").containsEntry("overall", "reversed");
        @SuppressWarnings("unchecked")
        Map<String, Object> baseline = (Map<String, Object>) finding.get("baseline");
        assertThat(baseline).containsEntry("n", 64).containsEntry("significant", true).containsEntry("method", "welch_t");
        assertThat((Map<String, Object>) baseline.get("contrast")).containsEntry("from", "1").containsEntry("to", "2").containsEntry("difference", 1.75);
        assertThat(result(finding, "exclude_flagged")).containsEntry("n", 24).containsEntry("difference", -2.0).containsEntry("verdict", "reversed");
        assertThat(result(finding, "exclude_speeding")).containsEntry("verdict", "not_applicable");
        assertThat(Robustness.digest(report).get("compare:组:满意")).containsEntry("overall", "reversed");
    }

    @Test
    void comparisonWithSmallGroupsIsInsufficient() {
        SurveyDefinition survey = survey(likert("满意"), choice("组", "single_choice", "1", "2"));
        List<Answer> answers = all(
                clean(5, Map.of("组", "1", "满意", 4)), clean(5, Map.of("组", "1", "满意", 5)), flagged(1, Map.of("组", "1", "满意", 1)),
                clean(5, Map.of("组", "2", "满意", 2)), clean(4, Map.of("组", "2", "满意", 3)));
        GroupComparison.Spec spec = ComparisonVariables.spec(survey, List.of(), "组", "满意");

        Map<String, Object> report = ROBUSTNESS.check(survey, answers, List.of(), List.of(spec), null);

        // 乙组只有 9 份，基线就样本不足
        assertThat(finding(report, "compare:组:满意")).containsEntry("overall", "insufficient");
    }

    // ---------- 相关（ANA-13） ----------

    private static Map<String, Object> xy(int x, int y) {
        return Map.of("x", x, "y", y, "总", x + y);
    }

    /**
     * 相关：可疑答卷制造了相关，排除后消失。
     * 基线 30 份：(1,2)(2,1)(1,1)(2,2) 各 5 份是干净的，(5,5)(6,6) 各 5 份可疑。
     * Σx = Σy = 85，Σx² = Σy² = 355，Σxy = 350，n = 30：Sxx = Syy = 355 − 85²/30 = 114.17，Sxy = 350 − 85²/30 = 109.17，
     * r = 109.17 / 114.17 = 131/137 = 0.956，t = r·√(28/(1−r²)) = 17.3，远大于 t(0.025, 28) = 2.048，显著。
     * 排除可疑：四个点关于 (1.5, 1.5) 对称，Sxy = 0，r = 0，不显著 → weakened。
     * 排除答题过快：只剩 5 份，没有 p → insufficient。总分 = x + y 和 x、y 是包含关系，不体检。
     */
    @Test
    void correlationWeakensWhenFlaggedAnswersAreExcluded() {
        Map<String, Object> definition = Map.of("meta", Map.of("title", "测试"), "settings", Map.of(),
                "variables", List.of(Map.of("name", "总", "type", "number", "expr", "{x} + {y}")),
                "blocks", List.of(Map.of("id", "b1", "title", "题组", "items", List.of(item("x", "number", Map.of()), item("y", "number", Map.of())))));
        SurveyDefinition survey = SurveyReader.read(definition);
        List<Answer> answers = all(
                copies(2, xy(1, 2), false, false, null), copies(3, xy(1, 2), false, true, null),
                copies(1, xy(2, 1), false, false, null), copies(4, xy(2, 1), false, true, null),
                copies(1, xy(1, 1), false, false, null), copies(4, xy(1, 1), false, true, null),
                copies(1, xy(2, 2), false, false, null), copies(4, xy(2, 2), false, true, null),
                copies(5, xy(5, 5), true, true, null), copies(5, xy(6, 6), true, true, null));
        Correlation.Spec spec = Correlation.prepare(survey, List.of(), List.of("x", "y", "总"), "auto");

        Map<String, Object> report = ROBUSTNESS.check(survey, answers, List.of(), List.of(), List.of(spec), null);

        Map<String, Object> finding = finding(report, "correlation:x~y");
        assertThat(finding).containsEntry("kind", "correlation").containsEntry("overall", "weakened");
        assertThat(String.valueOf(finding.get("title"))).endsWith("（皮尔逊相关）");
        @SuppressWarnings("unchecked")
        Map<String, Object> baseline = (Map<String, Object>) finding.get("baseline");
        assertThat(baseline).containsEntry("n", 30).containsEntry("r", 0.956).containsEntry("significant", true).containsEntry("method", "pearson");
        assertThat(result(finding, "exclude_flagged")).containsEntry("n", 20).containsEntry("r", 0.0).containsEntry("significant", false)
                .containsEntry("verdict", "weakened");
        assertThat(result(finding, "exclude_speeding")).containsEntry("n", 5).containsEntry("verdict", "insufficient");
        // 包含关系的对不是结论
        assertThat(list(report, "findings")).noneMatch(entry -> String.valueOf(entry.get("id")).contains("总"));
        assertThat(Robustness.digest(report).get("correlation:x~y")).containsEntry("overall", "weakened");
    }

    private static Map<String, Object> corr(double r, Double pAdjusted) {
        Map<String, Object> pair = new LinkedHashMap<>();
        pair.put("r", r);
        pair.put("pAdjusted", pAdjusted);
        return pair;
    }

    @Test
    void correlationVerdicts() {
        Map<String, Object> strong = corr(0.62, 0.001);
        assertThat(Robustness.correlationVerdict(strong, corr(0.58, 0.004))).isEqualTo("stable");
        // 两位小数比较：0.62 → 0.52 正好差 0.10，算有变化
        assertThat(Robustness.correlationVerdict(strong, corr(0.52, 0.01))).isEqualTo("shifted");
        assertThat(Robustness.correlationVerdict(strong, corr(0.524, 0.01))).isEqualTo("shifted");
        assertThat(Robustness.correlationVerdict(strong, corr(0.526, 0.01))).isEqualTo("stable");
        assertThat(Robustness.correlationVerdict(strong, corr(0.30, 0.12))).isEqualTo("weakened");
        assertThat(Robustness.correlationVerdict(strong, corr(0.004, 0.9))).isEqualTo("weakened");
        assertThat(Robustness.correlationVerdict(strong, corr(-0.35, 0.03))).isEqualTo("reversed");
        Map<String, Object> weak = corr(0.10, 0.6);
        assertThat(Robustness.correlationVerdict(weak, corr(0.45, 0.02))).isEqualTo("emerged");
        // 两边都不显著时变号只是噪声
        assertThat(Robustness.correlationVerdict(weak, corr(-0.12, 0.5))).isEqualTo("stable");
        assertThat(Robustness.correlationVerdict(strong, null)).isEqualTo("insufficient");
        assertThat(Robustness.correlationVerdict(strong, corr(0.7, null))).isEqualTo("insufficient");
    }
}
