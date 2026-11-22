package com.wenqu.core.runtime;

import static com.wenqu.core.runtime.SurveyFixtures.block;
import static com.wenqu.core.runtime.SurveyFixtures.build;
import static com.wenqu.core.runtime.SurveyFixtures.choiceList;
import static com.wenqu.core.runtime.SurveyFixtures.choices;
import static com.wenqu.core.runtime.SurveyFixtures.field;
import static com.wenqu.core.runtime.SurveyFixtures.item;
import static com.wenqu.core.runtime.SurveyFixtures.matrixProps;
import static com.wenqu.core.runtime.SurveyFixtures.one;
import static com.wenqu.core.runtime.SurveyFixtures.pages;
import static com.wenqu.core.runtime.SurveyFixtures.props;
import static com.wenqu.core.runtime.SurveyFixtures.quoted;
import static com.wenqu.core.runtime.SurveyFixtures.titled;
import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.runtime.SurveyFixtures.Built;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.TimingModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** SEC-03～05。预计时间按功能细化第三节手算：每 6 字 1 秒，单行文本 20 秒，选择题每项 0.5 秒加 2 秒，矩阵每行 4 秒。 */
class QualityCheckerTest {

    private static final QualityChecker CHECKER = new QualityChecker(QuestionTypes.builtIn(), TimingModel.DEFAULT);
    private static final long ENOUGH = 3_600_000L;

    private static List<String> check(Built built, Map<String, Object> answers, Long durationMillis) {
        return CHECKER.check(built.survey(), built.walk(answers), answers, durationMillis).stream()
                .map(QualityChecker.Flag::code).toList();
    }

    private static List<String> likerts(String prefix, int count) {
        List<String> items = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            items.add(item(prefix + i, "likert", true));
        }
        return items;
    }

    private static Map<String, Object> sameAnswers(String prefix, int count, Object value) {
        Map<String, Object> answers = new HashMap<>();
        for (int i = 1; i <= count; i++) {
            answers.put(prefix + i, value);
        }
        return answers;
    }

    // ---------- SEC-03 作答过快 ----------

    /** 必答单行文本：读题 6/6=1 秒 + 作答 20 秒 = 21 秒，三分之一是 7.000 秒。 */
    @Test
    void speedThresholdOnRequiredItem() {
        Built built = build(one(item("q1", "short_text", true)));
        Map<String, Object> answers = Map.of("q1", "回答");

        assertThat(check(built, answers, 6_999L)).containsExactly("SEC-03");
        assertThat(check(built, answers, 7_000L)).isEmpty();
    }

    /** 选填题只算读题：21 + 1 = 22 秒，三分之一是 7.3333 秒。 */
    @Test
    void optionalItemCountsOnlyReading() {
        Built built = build(one(item("q1", "short_text", true), item("q2", "short_text", false)));
        Map<String, Object> answers = Map.of("q1", "回答");

        assertThat(check(built, answers, 7_333L)).containsExactly("SEC-03");
        assertThat(check(built, answers, 7_334L)).isEmpty();
    }

    /**
     * 单选 3 项：1 + 3×0.5 + 2 = 4.5；李克特默认 5 级：1 + 5×0.5 + 2 = 5.5；矩阵 2 行：1 + 2×4 = 9。
     * 合计 19 秒，三分之一是 6.3333 秒。
     */
    @Test
    void expectedTimeAddsUpPerQuestionType() {
        Built built = build(one(
                item("q1", "single_choice", true, choices("a", "b", "c")),
                item("q2", "likert", true),
                item("q3", "matrix_single", true, matrixProps(List.of("r1", "r2"), List.of("1", "2")))));

        assertThat(check(built, Map.of(), 6_333L)).containsExactly("SEC-03");
        assertThat(check(built, Map.of(), 6_334L)).isEmpty();
    }

    /** 题干 3 字加说明 3 字，标签不算字数：1 + 20 = 21 秒。 */
    @Test
    void readingTimeCountsTitleAndDescriptionWithoutTags() {
        Built built = build(one(titled("q1", "short_text", "<b>一二三</b>", true, field("description", "<i>四五六</i>"))));

        assertThat(check(built, Map.of("q1", "回答"), 6_999L)).containsExactly("SEC-03");
        assertThat(check(built, Map.of("q1", "回答"), 7_000L)).isEmpty();
    }

    /** 只算实际走到的题：q2 显示时预计 42 秒（阈值 14 秒），隐藏时 21 秒（阈值 7 秒）。 */
    @Test
    void expectedTimeFollowsTheActualPath() {
        Built built = build(one(item("q1", "short_text", true), item("q2", "short_text", true, field("visibleIf", "{q1} = \"走\""))));

        assertThat(check(built, Map.of("q1", "走"), 7_000L)).containsExactly("SEC-03");
        assertThat(check(built, Map.of("q1", "走"), 14_000L)).isEmpty();
        assertThat(check(built, Map.of("q1", "停"), 7_000L)).isEmpty();
    }

    @Test
    void missingDurationIsNotFlagged() {
        assertThat(check(build(one(item("q1", "short_text", true))), Map.of("q1", "回答"), null)).isEmpty();
    }

    // ---------- SEC-04 整页同选 ----------

    @Test
    void fiveIdenticalScaleItemsAreFlagged() {
        assertThat(check(build(one(likerts("q", 5))), sameAnswers("q", 5, 3), ENOUGH)).containsExactly("SEC-04");
    }

    @Test
    void moreThanFiveIdenticalScaleItemsAreFlagged() {
        assertThat(check(build(one(likerts("q", 7))), sameAnswers("q", 7, 1), ENOUGH)).containsExactly("SEC-04");
    }

    @Test
    void fourIdenticalScaleItemsAreNotFlagged() {
        assertThat(check(build(one(likerts("q", 4))), sameAnswers("q", 4, 3), ENOUGH)).isEmpty();
    }

    @Test
    void oneDifferentAnswerIsNotFlagged() {
        Map<String, Object> answers = sameAnswers("q", 5, 3);
        answers.put("q5", 4);

        assertThat(check(build(one(likerts("q", 5))), answers, ENOUGH)).isEmpty();
    }

    @Test
    void unansweredScaleItemsDoNotCount() {
        Map<String, Object> answers = sameAnswers("q", 4, 3);

        assertThat(check(build(one(likerts("q", 5))), answers, ENOUGH)).isEmpty();
    }

    @Test
    void differentBlocksAreNotMerged() {
        Built built = build(pages(block("b1", likerts("a", 3)), block("b2", likerts("c", 3))));
        Map<String, Object> answers = sameAnswers("a", 3, 2);
        answers.putAll(sameAnswers("c", 3, 2));

        assertThat(check(built, answers, ENOUGH)).isEmpty();
    }

    @Test
    void ratingCountsAsScaleItem() {
        List<String> items = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            items.add(item("q" + i, "rating", true));
        }

        assertThat(check(build(one(items)), sameAnswers("q", 5, 5), ENOUGH)).containsExactly("SEC-04");
    }

    @Test
    void nonScaleItemsDoNotCountTowardsFive() {
        List<String> items = new ArrayList<>(likerts("q", 4));
        items.add(item("t", "single_choice", true, choices("3", "4")));
        Map<String, Object> answers = sameAnswers("q", 4, 3);
        answers.put("t", "3");

        assertThat(check(build(one(items)), answers, ENOUGH)).isEmpty();
    }

    private static String matrixOf(int rows) {
        List<String> values = new ArrayList<>();
        for (int i = 1; i <= rows; i++) {
            values.add("r" + i);
        }
        return item("m", "matrix_single", true, matrixProps(values, List.of("1", "2", "3")));
    }

    private static Map<String, Object> matrixAnswer(int rows, String value) {
        Map<String, Object> cells = new HashMap<>();
        for (int i = 1; i <= rows; i++) {
            cells.put("r" + i, value);
        }
        return cells;
    }

    @Test
    void matrixRowsCountAsScaleItems() {
        assertThat(check(build(one(matrixOf(5))), Map.of("m", matrixAnswer(5, "2")), ENOUGH)).containsExactly("SEC-04");
    }

    @Test
    void fourMatrixRowsAreNotFlagged() {
        assertThat(check(build(one(matrixOf(4))), Map.of("m", matrixAnswer(4, "2")), ENOUGH)).isEmpty();
    }

    @Test
    void matrixRowsAndScaleItemsCombineWithinABlock() {
        List<String> items = new ArrayList<>(likerts("q", 3));
        items.add(matrixOf(2));
        Map<String, Object> answers = sameAnswers("q", 3, 2);
        answers.put("m", matrixAnswer(2, "2"));

        assertThat(check(build(one(items)), answers, ENOUGH)).containsExactly("SEC-04");
    }

    @Test
    void differentMatrixRowIsNotFlagged() {
        Map<String, Object> cells = matrixAnswer(5, "2");
        cells.put("r5", "3");

        assertThat(check(build(one(matrixOf(5))), Map.of("m", cells), ENOUGH)).isEmpty();
    }

    // ---------- SEC-05 注意力题 ----------

    private static String attention(boolean tagged) {
        String tags = tagged ? "\"tags\": [" + quoted("attention-check") + "], " : "";
        return item("a", "single_choice", true, tags + props(choiceList("a", "b") + ", \"expected\": \"b\""));
    }

    @Test
    void wrongAttentionAnswerIsFlagged() {
        assertThat(check(build(one(attention(true))), Map.of("a", "a"), ENOUGH)).containsExactly("SEC-05");
    }

    @Test
    void rightAttentionAnswerIsNotFlagged() {
        assertThat(check(build(one(attention(true))), Map.of("a", "b"), ENOUGH)).isEmpty();
    }

    @Test
    void wrappedAttentionAnswerIsUnwrapped() {
        assertThat(check(build(one(attention(true))), Map.of("a", Map.of("value", "b", "text", "补充")), ENOUGH)).isEmpty();
        assertThat(check(build(one(attention(true))), Map.of("a", Map.of("value", "a", "text", "补充")), ENOUGH)).containsExactly("SEC-05");
    }

    @Test
    void unansweredAttentionItemIsNotFlagged() {
        assertThat(check(build(one(attention(true))), Map.of(), ENOUGH)).isEmpty();
    }

    @Test
    void itemWithoutTagIsNotAnAttentionCheck() {
        assertThat(check(build(one(attention(false))), Map.of("a", "a"), ENOUGH)).isEmpty();
    }
}
