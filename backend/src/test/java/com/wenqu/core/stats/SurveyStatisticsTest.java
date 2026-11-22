package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ANA-02、ANA-04、ANA-07。期望值由 src/test/resources/stats/check_survey_statistics.py 独立算出，
 * 百分比和均值等按 HALF_UP 舍入。卡方：x² = Σ(O-E)²/E，E = 行合计×列合计/N，
 * p 值用偶数自由度的闭式解：df=2 时 e^(-x/2)，df=4 时 e^(-x/2)(1+x/2)。
 */
class SurveyStatisticsTest {

    private static final SurveyStatistics STATS = new SurveyStatistics(QuestionTypes.builtIn());

    // ---------- 构造数据 ----------

    private static Map<String, Object> item(String code, String type, Map<String, Object> props) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", "id_" + code);
        item.put("code", code);
        item.put("type", type);
        item.put("title", "题目" + code);
        item.put("props", props);
        return item;
    }

    private static Map<String, Object> option(String value) {
        return Map.of("value", value, "label", "标签" + value);
    }

    private static Map<String, Object> scored(String value, int score) {
        return Map.of("value", value, "label", "标签" + value, "score", score);
    }

    private static List<Map<String, Object>> optionsOf(String... values) {
        return Arrays.stream(values).map(SurveyStatisticsTest::option).toList();
    }

    private static Map<String, Object> choiceItem(String code, String type, String... values) {
        return item(code, type, Map.of("choices", optionsOf(values)));
    }

    @SafeVarargs
    private static SurveyDefinition survey(Map<String, Object>... items) {
        Map<String, Object> block = Map.of("id", "b1", "title", "题组", "items", List.of(items));
        return SurveyReader.read(Map.of("meta", Map.of("title", "测试"), "settings", Map.of(), "blocks", List.of(block)));
    }

    /** 每个值是一份答卷的答案，null 表示没答。 */
    private static List<Map<String, Object>> answers(String code, Object... values) {
        List<Map<String, Object>> responses = new ArrayList<>();
        for (Object value : values) {
            Map<String, Object> response = new HashMap<>();
            if (value != null) {
                response.put(code, value);
            }
            responses.add(response);
        }
        return responses;
    }

    private static Map<String, Object> summarize(Map<String, Object> item, Object... values) {
        return STATS.summarize(survey(item), answers((String) item.get("code"), values)).get(0);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> tree, String key) {
        return (List<Map<String, Object>>) tree.get(key);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> numeric(Map<String, Object> tree) {
        return (Map<String, Object>) tree.get("numeric");
    }

    private static void assertOptions(Map<String, Object> tree, org.assertj.core.groups.Tuple... expected) {
        assertThat(list(tree, "options"))
                .extracting(o -> o.get("value"), o -> o.get("count"), o -> o.get("percent"))
                .containsExactly(expected);
    }

    private static void assertNumeric(Map<String, Object> tree, int n, double mean, Double sd, double median, double min, double max) {
        Map<String, Object> numeric = numeric(tree);
        assertThat(numeric.get("n")).isEqualTo(n);
        assertThat(numeric.get("mean")).isEqualTo(mean);
        assertThat(numeric.get("sd")).isEqualTo(sd);
        assertThat(numeric.get("median")).isEqualTo(median);
        assertThat(numeric.get("min")).isEqualTo(min);
        assertThat(numeric.get("max")).isEqualTo(max);
    }

    private static List<String> values(String prefix, int count) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            values.add(prefix + i);
        }
        return values;
    }

    /** 按列联表展开答卷，行变量 g 的值是 r0、r1…，列变量 c 的值是 c0、c1…。 */
    private static Map<String, Object> crosstab(int[][] table) {
        List<String> rows = values("r", table.length);
        List<String> columns = values("c", table[0].length);
        List<Map<String, Object>> responses = new ArrayList<>();
        for (int r = 0; r < table.length; r++) {
            for (int c = 0; c < table[r].length; c++) {
                for (int i = 0; i < table[r][c]; i++) {
                    responses.add(Map.of("g", rows.get(r), "c", columns.get(c)));
                }
            }
        }
        return STATS.crosstab(
                survey(choiceItem("g", "single_choice", rows.toArray(String[]::new)), choiceItem("c", "single_choice", columns.toArray(String[]::new))),
                "g", "c", responses);
    }

    private static void assertNoTest(Map<String, Object> tree) {
        assertThat(tree).containsKeys("chiSquare", "df", "pValue");
        assertThat(tree.get("chiSquare")).isNull();
        assertThat(tree.get("df")).isNull();
        assertThat(tree.get("pValue")).isNull();
        assertThat(tree.get("significant")).isEqualTo(false);
        assertThat(tree.get("lowExpected")).isEqualTo(false);
    }

    // ---------- 分题统计 ----------

    /** 2/4=50.0，1/4=25.0，1 人跳过不进基数。 */
    @Test
    void singleChoiceCountsAnsweredOnly() {
        Map<String, Object> result = summarize(choiceItem("q", "single_choice", "a", "b", "c"),
                "a", "a", "b", Map.of("value", "c", "text", "补充"), null);

        assertThat(result).containsEntry("id", "summary:q").containsEntry("itemId", "id_q")
                .containsEntry("total", 5).containsEntry("answered", 4).containsEntry("skipped", 1);
        assertOptions(result, tuple("a", 2L, 50.0), tuple("b", 1L, 25.0), tuple("c", 1L, 25.0));
        assertThat(result).doesNotContainKey("numeric");
    }

    /** 2/3=66.7，1/3=33.3。 */
    @Test
    void percentRoundsToOneDecimal() {
        assertOptions(summarize(choiceItem("q", "dropdown", "a", "b"), "a", "a", "b"),
                tuple("a", 2L, 66.7), tuple("b", 1L, 33.3));
    }

    @Test
    void noAnswersGiveNullPercent() {
        Map<String, Object> result = summarize(choiceItem("q", "single_choice", "a"), new Object[] {null, null});

        assertThat(result).containsEntry("answered", 0).containsEntry("skipped", 2);
        assertOptions(result, tuple("a", 0L, null));
    }

    /** 带分值的选项取分值：[1,3,3,5]，mean=3，sd=sqrt(8/3)=1.63，median=3。 */
    @Test
    void scoredChoiceHasNumericSummary() {
        Map<String, Object> item = item("q", "single_choice", Map.of("choices", List.of(scored("low", 1), scored("mid", 3), scored("high", 5))));

        assertNumeric(summarize(item, "low", "mid", "mid", "high"), 4, 3.0, 1.63, 3.0, 1.0, 5.0);
    }

    /** 基数是作答人数 4：3/4=75.0，2/4=50.0，1/4=25.0，合计可以超过 100。 */
    @Test
    void multipleChoicePercentBaseIsRespondents() {
        Map<String, Object> result = summarize(choiceItem("q", "multiple_choice", "a", "b", "c"),
                List.of("a", "b"), List.of("a"), List.of("a", Map.of("value", "c", "text", "补充")), List.of("b"), null);

        assertThat(result).containsEntry("answered", 4).containsEntry("skipped", 1);
        assertOptions(result, tuple("a", 3L, 75.0), tuple("b", 2L, 50.0), tuple("c", 1L, 25.0));
    }

    /** 2/3=66.7，1/3=33.3。 */
    @Test
    void yesNoUsesDefaultLabels() {
        Map<String, Object> result = summarize(item("q", "yes_no", Map.of()), true, true, false, null);

        assertOptions(result, tuple("true", 2L, 66.7), tuple("false", 1L, 33.3));
        assertThat(list(result, "options")).extracting(o -> o.get("label")).containsExactly("是", "否");
        assertThat(result).containsEntry("skipped", 1);
    }

    /** [1,2,2,3,4,5]：mean=17/6=2.83，sd=1.4719…→1.47，median=(2+3)/2=2.5。频数 1/6=16.7，2/6=33.3。 */
    @Test
    void likertHasDistributionAndNumericSummary() {
        Map<String, Object> result = summarize(item("q", "likert", Map.of("levels", 5)), 1, 2, 2, 3, 4, 5);

        assertOptions(result, tuple("1", 1L, 16.7), tuple("2", 2L, 33.3), tuple("3", 1L, 16.7), tuple("4", 1L, 16.7), tuple("5", 1L, 16.7));
        assertNumeric(result, 6, 2.83, 1.47, 2.5, 1.0, 5.0);
    }

    /** [3,1.5,4,10,2.5]：mean=4.2，sd=3.3652…→3.37，median=3。数字题没有 options。 */
    @Test
    void numberQuestionHasNumericSummaryOnly() {
        Map<String, Object> result = summarize(item("q", "number", Map.of()), 3, 1.5, 4, 10, 2.5);

        assertNumeric(result, 5, 4.2, 3.37, 3.0, 1.5, 10.0);
        assertThat(result).doesNotContainKey("options");
    }

    @Test
    void singleNumberHasNoStandardDeviation() {
        Map<String, Object> result = summarize(item("q", "number", Map.of()), 7);

        assertThat(numeric(result)).containsEntry("sd", null);
        assertThat(numeric(result)).containsEntry("mean", 7.0);
    }

    /** [10,9,9,8,7,6,0]：推荐 3、中立 2、贬损 2，(3-2)/7×100=14.3。mean=7，sd=3.37，median=8。 */
    @Test
    void npsNetScore() {
        Map<String, Object> result = summarize(item("q", "nps", Map.of()), 10, 9, 9, 8, 7, 6, 0);

        assertThat(result.get("nps")).isEqualTo(Map.of("promoters", 3L, "passives", 2L, "detractors", 2L, "score", 14.3));
        assertNumeric(result, 7, 7.0, 3.37, 8.0, 0.0, 10.0);
        assertThat(list(result, "options")).hasSize(11);
    }

    /** (1-2)/3×100=-33.3，负值向 HALF_UP 舍入后仍是 -33.3。 */
    @Test
    void npsCanBeNegative() {
        assertThat(summarize(item("q", "nps", Map.of()), 0, 1, 9).get("nps"))
                .isEqualTo(Map.of("promoters", 1L, "passives", 0L, "detractors", 2L, "score", -33.3));
    }

    private static Map<String, Object> scoredMatrix() {
        return item("q", "matrix_single", Map.of(
                "rows", List.of(option("r1"), option("r2")),
                "columns", List.of(scored("c1", 1), scored("c2", 2), scored("c3", 5))));
    }

    /** r1 分值 [1,5,2]：mean=2.67，sd=2.08，median=2；r2 分值 [2,2]：mean=2，sd=0。百分比基数是这一行的作答数。 */
    @Test
    void matrixWithScoresSummarizesEachRow() {
        Map<String, Object> result = summarize(scoredMatrix(),
                Map.of("r1", "c1", "r2", "c2"), Map.of("r1", "c3"), Map.of("r1", "c2", "r2", "c2"), null);

        assertThat(result).containsEntry("total", 4).containsEntry("answered", 3).containsEntry("skipped", 1);
        List<Map<String, Object>> rows = list(result, "rows");
        assertThat(rows.get(0)).containsEntry("id", "summary:q.r1").containsEntry("answered", 3);
        assertOptions(rows.get(0), tuple("c1", 1L, 33.3), tuple("c2", 1L, 33.3), tuple("c3", 1L, 33.3));
        assertNumeric(rows.get(0), 3, 2.67, 2.08, 2.0, 1.0, 5.0);
        assertThat(rows.get(1)).containsEntry("answered", 2);
        assertOptions(rows.get(1), tuple("c1", 0L, 0.0), tuple("c2", 2L, 100.0), tuple("c3", 0L, 0.0));
        assertNumeric(rows.get(1), 2, 2.0, 0.0, 2.0, 2.0, 2.0);
    }

    @Test
    void matrixWithoutScoresHasNoNumeric() {
        Map<String, Object> item = item("q", "matrix_single", Map.of("rows", List.of(option("r1")), "columns", List.of(option("c1"))));

        assertThat(list(summarize(item, Map.of("r1", "c1")), "rows").get(0)).doesNotContainKey("numeric");
    }

    @Test
    void textAndDateQuestionsOnlyHaveCounts() {
        for (String type : List.of("short_text", "multi_line_text", "date")) {
            Map<String, Object> result = summarize(item("q", type, Map.of()), "甲", "乙", null);

            assertThat(result).containsEntry("answered", 2).containsEntry("skipped", 1)
                    .doesNotContainKeys("options", "numeric", "rows");
        }
    }

    @Test
    void nonAnswerableItemsAreLeftOut() {
        Map<String, Object> note = new LinkedHashMap<>();
        note.put("id", "n1");
        note.put("type", "note");
        note.put("title", "说明");

        assertThat(STATS.summarize(survey(note, item("q", "number", Map.of())), answers("q", 1)))
                .extracting(r -> r.get("code")).containsExactly("q");
    }

    @Test
    void numericAndStringFormsFallIntoTheSameCategory() {
        Map<String, Object> result = summarize(item("q", "likert", Map.of("levels", 5)), 4, 4.0, "4", 5);

        // 4 个答案里 3 个归到分类 4：3/4=75.0，1/4=25.0。
        assertOptions(result, tuple("1", 0L, 0.0), tuple("2", 0L, 0.0), tuple("3", 0L, 0.0), tuple("4", 3L, 75.0), tuple("5", 1L, 25.0));
    }

    // ---------- 交叉分析 ----------

    /**
     * [[20,15,25],[30,35,15]]，N=140。x²=9.84375→9.84，df=2，p=e^(-9.84375/2)=0.007285457798938988。
     * rowPercent 第一行 33.3/25.0/41.7，第二行 37.5/43.8/18.8（43.75、18.75 向上舍入）。
     */
    @Test
    void chiSquareWithTwoDegreesOfFreedom() {
        Map<String, Object> result = crosstab(new int[][] {{20, 15, 25}, {30, 35, 15}});

        assertThat(result).containsEntry("id", "crosstab:g:c").containsEntry("type", "crosstab")
                .containsEntry("n", 140L).containsEntry("chiSquare", 9.84).containsEntry("df", 2)
                .containsEntry("significant", true).containsEntry("lowExpected", false);
        assertThat((Double) result.get("pValue")).isCloseTo(0.007285457798938988, within(1e-9));
        assertThat(list(result, "cells"))
                .extracting(c -> c.get("row"), c -> c.get("column"), c -> c.get("count"), c -> c.get("rowPercent"))
                .containsExactly(
                        tuple("r0", "c0", 20L, 33.3), tuple("r0", "c1", 15L, 25.0), tuple("r0", "c2", 25L, 41.7),
                        tuple("r1", "c0", 30L, 37.5), tuple("r1", "c1", 35L, 43.8), tuple("r1", "c2", 15L, 18.8));
        assertThat(list(result, "rows")).extracting(r -> r.get("label")).containsExactly("标签r0", "标签r1");
    }

    /**
     * ANA-19。期望值由 check_robustness.py 独立算出：[[20,15,25],[30,35,15]] 的调整后标准化残差
     * 第一行 -0.51/-2.29/2.97，第二行相反；Cramér's V = sqrt(9.84375/(140×1)) = 0.265。
     */
    @Test
    void adjustedResidualsAndCramersV() {
        Map<String, Object> result = crosstab(new int[][] {{20, 15, 25}, {30, 35, 15}});

        assertThat(result).containsEntry("cramersV", 0.265);
        assertThat(list(result, "cells")).extracting(c -> c.get("adjustedResidual"))
                .containsExactly(-0.51, -2.29, 2.97, 0.51, 2.29, -2.97);
    }

    /** 全零的行没有期望频数，残差为 null；去掉全零行列后 V 和完整表相同。 */
    @Test
    void emptyLinesHaveNoResidual() {
        Map<String, Object> result = crosstab(new int[][] {{20, 15, 0, 25}, {0, 0, 0, 0}, {30, 35, 0, 15}});

        assertThat(result).containsEntry("cramersV", 0.265);
        assertThat(list(result, "cells")).filteredOn(c -> "r1".equals(c.get("row")) || "c2".equals(c.get("column")))
                .extracting(c -> c.get("adjustedResidual")).containsOnlyNulls();
        assertThat(list(result, "cells")).filteredOn(c -> "r0".equals(c.get("row")) && "c3".equals(c.get("column")))
                .extracting(c -> c.get("adjustedResidual")).containsExactly(2.97);
    }

    @Test
    void untestedTableHasNoCramersVOrResiduals() {
        Map<String, Object> result = crosstab(new int[][] {{5, 10}, {0, 0}});

        assertThat(result).containsEntry("cramersV", null);
        assertThat(list(result, "cells")).extracting(c -> c.get("adjustedResidual")).containsOnlyNulls();
    }

    /** [[10,11,9],[11,10,9]]：x²=0.0952…→0.1，df=2，p=e^(-x/2)=0.9534969548334767，不显著。 */
    @Test
    void nonSignificantResult() {
        Map<String, Object> result = crosstab(new int[][] {{10, 11, 9}, {11, 10, 9}});

        assertThat(result).containsEntry("chiSquare", 0.1).containsEntry("df", 2).containsEntry("significant", false);
        assertThat((Double) result.get("pValue")).isCloseTo(0.9534969548334767, within(1e-9));
    }

    /** [[12,8,10],[9,14,7],[11,6,13]]：x²=5.951785714285714→5.95，df=4，p=e^(-x/2)(1+x/2)=0.20277799560005388。 */
    @Test
    void chiSquareWithFourDegreesOfFreedom() {
        Map<String, Object> result = crosstab(new int[][] {{12, 8, 10}, {9, 14, 7}, {11, 6, 13}});

        assertThat(result).containsEntry("n", 90L).containsEntry("chiSquare", 5.95).containsEntry("df", 4)
                .containsEntry("significant", false).containsEntry("lowExpected", false);
        assertThat((Double) result.get("pValue")).isCloseTo(0.20277799560005388, within(1e-9));
    }

    /** 去掉全零的行列后等于 2×3 的 [[20,15,25],[30,35,15]]，x²、df、p 都和完整表相同。 */
    @Test
    void emptyRowsAndColumnsAreDroppedFromTheTest() {
        Map<String, Object> result = crosstab(new int[][] {{20, 15, 0, 25}, {0, 0, 0, 0}, {30, 35, 0, 15}});

        assertThat(result).containsEntry("chiSquare", 9.84).containsEntry("df", 2);
        assertThat((Double) result.get("pValue")).isCloseTo(0.007285457798938988, within(1e-9));
        assertThat(list(result, "cells")).as("展示用的单元格保留全零的行列").hasSize(12);
        assertThat(list(result, "cells")).filteredOn(c -> "r1".equals(c.get("row")))
                .extracting(c -> c.get("count"), c -> c.get("rowPercent"))
                .containsOnly(tuple(0L, null));
    }

    @Test
    void singleRowIsNotTested() {
        assertNoTest(crosstab(new int[][] {{5, 10}, {0, 0}}));
    }

    @Test
    void singleColumnIsNotTested() {
        assertNoTest(crosstab(new int[][] {{5, 0}, {8, 0}}));
    }

    @Test
    void noDataIsNotTested() {
        Map<String, Object> result = crosstab(new int[][] {{0, 0}, {0, 0}});

        assertNoTest(result);
        assertThat(result).containsEntry("n", 0L);
    }

    /** 列合计 [20,20,20,20,8]，行合计 44、44：第 5 列期望 4，10 格里 2 格小于 5，恰好 20% 不算超过。x²=2.3，df=4，p=0.6807690541649645。 */
    @Test
    void exactlyTwentyPercentLowCellsIsNotFlagged() {
        Map<String, Object> result = crosstab(new int[][] {{10, 12, 8, 11, 3}, {10, 8, 12, 9, 5}});

        assertThat(result).containsEntry("chiSquare", 2.3).containsEntry("df", 4).containsEntry("lowExpected", false);
        assertThat((Double) result.get("pValue")).isCloseTo(0.6807690541649645, within(1e-9));
    }

    /** 行合计 20、80，列合计 [25,25,25,20,5]：期望 4、1、4 这 3 格小于 5，3/10 超过 20%。 */
    @Test
    void thirtyPercentLowCellsIsFlagged() {
        assertThat(crosstab(new int[][] {{5, 5, 5, 4, 1}, {20, 20, 20, 16, 4}})).containsEntry("lowExpected", true);
    }

    /** 第一行 5 格的期望恰好等于 5，不算“小于 5”。 */
    @Test
    void expectedCountOfExactlyFiveIsNotLow() {
        assertThat(crosstab(new int[][] {{5, 5, 5, 5, 5}, {20, 20, 20, 20, 20}})).containsEntry("lowExpected", false);
    }

    @Test
    void onlyResponsesAnsweringBothVariablesCount() {
        SurveyDefinition survey = survey(choiceItem("g", "single_choice", "x", "y"), choiceItem("c", "single_choice", "p", "q"));
        List<Map<String, Object>> responses = List.of(
                Map.of("g", "x", "c", "p"),
                Map.of("g", Map.of("value", "y", "text", "补充"), "c", "q"),
                Map.of("g", "x"),
                Map.of("c", "q"));

        Map<String, Object> result = STATS.crosstab(survey, "g", "c", responses);

        assertThat(result).containsEntry("n", 2L);
        assertThat(list(result, "cells")).filteredOn(c -> "y".equals(c.get("row")) && "q".equals(c.get("column")))
                .extracting(c -> c.get("count")).containsExactly(1L);
    }

    @Test
    void computedVariableGroupsNumberAndStringFormsTogether() {
        SurveyDefinition survey = survey(choiceItem("c", "single_choice", "p", "q"));
        List<Map<String, Object>> responses = List.of(
                Map.of("score", 4, "c", "p"),
                Map.of("score", 4.0, "c", "p"),
                Map.of("score", "4", "c", "p"),
                Map.of("score", 5, "c", "q"));

        Map<String, Object> result = STATS.crosstab(survey, "score", "c", responses);

        assertThat(list(result, "rows")).extracting(r -> r.get("value")).containsExactly("4", "5");
        assertThat(list(result, "cells"))
                .extracting(c -> c.get("row"), c -> c.get("column"), c -> c.get("count"), c -> c.get("rowPercent"))
                .containsExactly(tuple("4", "p", 3L, 100.0), tuple("4", "q", 0L, 0.0), tuple("5", "p", 0L, 0.0), tuple("5", "q", 1L, 100.0));
    }

    @Test
    void likertItemAsCrosstabVariableGroupsDecimalForm() {
        SurveyDefinition survey = survey(item("s", "likert", Map.of("levels", 5)), choiceItem("c", "single_choice", "p", "q"));
        List<Map<String, Object>> responses = List.of(Map.of("s", 4, "c", "p"), Map.of("s", 4.0, "c", "q"));

        Map<String, Object> result = STATS.crosstab(survey, "s", "c", responses);

        assertThat(result).containsEntry("n", 2L);
        assertThat(list(result, "cells")).filteredOn(c -> "4".equals(c.get("row")))
                .extracting(c -> c.get("count")).containsExactly(1L, 1L);
    }
}
