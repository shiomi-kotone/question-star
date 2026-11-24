package com.wenqu.core.runtime;

import static com.wenqu.core.runtime.SurveyFixtures.block;
import static com.wenqu.core.runtime.SurveyFixtures.blockIf;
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
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wenqu.core.runtime.AnswerValidator.Problem;
import com.wenqu.core.runtime.AnswerValidator.Result;
import com.wenqu.core.runtime.SurveyFixtures.Built;
import com.wenqu.core.survey.QuestionTypes;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** FIL-07：问卷走真实的编译器和解释器，只有答案是手写的。（覆盖功能：LOG-12 动态必填和禁用、LOG-13 跨题校验） */
class AnswerValidatorTest {

    private static final AnswerValidator VALIDATOR = new AnswerValidator(QuestionTypes.builtIn());
    private static final String MESSAGE = "第二题不能小于第一题";

    private static Result validate(Built built, Map<String, Object> answers) {
        return VALIDATOR.validate(built.survey(), built.compiled(), built.walk(answers), answers);
    }

    private static Map<String, Object> answer(String code, Object value) {
        Map<String, Object> answers = new HashMap<>();
        answers.put(code, value);
        return answers;
    }

    private static String visibleIf(String expression) {
        return field("visibleIf", expression);
    }

    private static String multiProps(String limits) {
        return props(choiceList("a", "b", "c") + ", " + limits);
    }

    // ---------- 必答 ----------

    static Stream<Object> blankAnswers() {
        return Stream.of("", List.of(), Map.of());
    }

    @ParameterizedTest
    @MethodSource("blankAnswers")
    void blankRequiredAnswerIsReported(Object blank) {
        Result result = validate(build(one(item("q1", "short_text", true))), answer("q1", blank));

        assertThat(result.valid()).isFalse();
        assertThat(result.problems()).containsExactly(new Problem("q1", "这道题必须回答"));
        assertThat(result.cleaned()).isEmpty();
    }

    @Test
    void missingRequiredAnswerIsReported() {
        Result result = validate(build(one(item("q1", "number", true))), Map.of());

        assertThat(result.problems()).containsExactly(new Problem("q1", "这道题必须回答"));
    }

    @Test
    void missingOptionalAnswerIsFine() {
        Result result = validate(build(one(item("q1", "number", false))), Map.of());

        assertThat(result.valid()).isTrue();
        assertThat(result.cleaned()).isEmpty();
    }

    @Test
    void requiredIfMakesTheItemRequiredOnlyWhenItHolds() {
        Built built = build(one(item("q1", "number", true), item("q2", "number", false, field("requiredIf", "{q1} = 1"))));

        assertThat(validate(built, Map.of("q1", 1)).problems()).containsExactly(new Problem("q2", "这道题必须回答"));
        assertThat(validate(built, Map.of("q1", 2)).valid()).isTrue();
    }

    // ---------- 题型 ----------

    static Stream<Arguments> invalidAnswers() {
        String choice = choices("a", "b");
        String text = props("\"minLength\": 2, \"maxLength\": 4");
        String number = props("\"min\": 1, \"max\": 10");
        String decimals = props("\"decimals\": 1");
        String dateRange = props("\"min\": \"2026-01-01\", \"max\": \"2026-12-31\"");
        String email = props("\"format\": \"email\"");
        return Stream.of(
                arguments("single_choice", choice, "z", "选择的选项不存在"),
                arguments("single_choice", choice, Map.of("value", "z", "text", "补充"), "选择的选项不存在"),
                arguments("dropdown", choice, 1, "选择的选项不存在"),
                arguments("multiple_choice", multiProps("\"maxSelected\": 2"), List.of("a", "z"), "选择的选项不存在"),
                arguments("multiple_choice", multiProps("\"maxSelected\": 2"), List.of("a", "b", "c"), "最多选择 2 项"),
                arguments("multiple_choice", multiProps("\"minSelected\": 2"), List.of("a"), "至少选择 2 项"),
                arguments("multiple_choice", multiProps("\"maxSelected\": 3"), List.of("a", "a"), "选项重复了"),
                arguments("multiple_choice", choice, "a", "答案格式不正确"),
                arguments("yes_no", "\"props\": {}", "true", "答案格式不正确"),
                arguments("number", number, 0, "数值超出允许的范围"),
                arguments("number", number, 10.5, "数值超出允许的范围"),
                arguments("number", number, "5", "请输入数字"),
                arguments("number", decimals, 1.25, "最多保留 1 位小数"),
                arguments("short_text", text, "一", "至少需要 2 个字"),
                arguments("short_text", text, "一二三四五", "最多只能写 4 个字"),
                arguments("short_text", email, "not-an-email", "格式不正确"),
                arguments("short_text", text, 123, "答案格式不正确"),
                arguments("multi_line_text", text, "一二三四五", "最多只能写 4 个字"),
                arguments("date", "\"props\": {}", "2026/11/05", "日期格式不正确"),
                arguments("date", "\"props\": {}", "2026-1-5", "日期格式不正确"),
                arguments("date", props("\"mode\": \"datetime\""), "2026-11-05", "日期格式不正确"),
                arguments("date", props("\"mode\": \"time\""), "8:30", "日期格式不正确"),
                arguments("date", dateRange, "2025-12-31", "日期超出允许的范围"),
                arguments("date", dateRange, "2027-01-01", "日期超出允许的范围"),
                arguments("likert", "\"props\": {}", 6, "分值超出范围"),
                arguments("likert", "\"props\": {}", 0, "分值超出范围"),
                arguments("rating", props("\"max\": 3"), 4, "分值超出范围"),
                arguments("nps", "\"props\": {}", 11, "分值应该在 0 到 10 之间"),
                arguments("matrix_single", matrixProps(List.of("r1"), List.of("1", "2")), Map.of("nope", "1"), "矩阵的行不存在"),
                arguments("matrix_single", matrixProps(List.of("r1"), List.of("1", "2")), Map.of("r1", "9"), "选择的选项不存在"));
    }

    @ParameterizedTest(name = "{0} {2} -> {3}")
    @MethodSource("invalidAnswers")
    void invalidAnswerIsReportedAndNotCleaned(String type, String propsField, Object value, String message) {
        Result result = validate(build(one(item("q1", type, true, propsField))), answer("q1", value));

        assertThat(result.problems()).containsExactly(new Problem("q1", message));
        assertThat(result.cleaned()).isEmpty();
    }

    @Test
    void exclusiveOptionCannotBeCombined() {
        String options = """
                "props": {"choices": [{"value": "a", "label": "甲"}, {"value": "none", "label": "都没有", "exclusive": true}]}""";
        Result result = validate(build(one(item("q1", "multiple_choice", true, options))), answer("q1", List.of("a", "none")));

        assertThat(result.problems()).containsExactly(new Problem("q1", "这个选项不能和其他选项同时选择"));
    }

    static Stream<Arguments> validAnswers() {
        String text = props("\"minLength\": 2, \"maxLength\": 4");
        String number = props("\"min\": 1, \"max\": 10");
        String dateRange = props("\"min\": \"2026-01-01\", \"max\": \"2026-12-31\"");
        return Stream.of(
                arguments("single_choice", choices("a", "b"), "a"),
                arguments("single_choice", choices("a", "b"), Map.of("value", "b", "text", "补充")),
                arguments("multiple_choice", multiProps("\"minSelected\": 1, \"maxSelected\": 2"), List.of("a", "b")),
                arguments("multiple_choice", multiProps("\"maxSelected\": 1"), List.of(Map.of("value", "c", "text", "补充"))),
                arguments("yes_no", "\"props\": {}", false),
                arguments("number", number, 1),
                arguments("number", number, 10),
                arguments("short_text", text, "一二"),
                arguments("short_text", text, "一二三四"),
                arguments("date", dateRange, "2026-01-01"),
                arguments("date", dateRange, "2026-12-31"),
                arguments("date", props("\"mode\": \"datetime\""), "2026-11-05T08:30"),
                arguments("date", props("\"mode\": \"time\""), "08:30:15"),
                arguments("likert", "\"props\": {}", 1),
                arguments("likert", "\"props\": {}", 5),
                arguments("nps", "\"props\": {}", 0),
                arguments("nps", "\"props\": {}", 10));
    }

    @ParameterizedTest(name = "{0} {2}")
    @MethodSource("validAnswers")
    void validAnswerIsKeptAsSubmitted(String type, String propsField, Object value) {
        Result result = validate(build(one(item("q1", type, true, propsField))), answer("q1", value));

        assertThat(result.valid()).isTrue();
        assertThat(result.cleaned()).containsOnlyKeys("q1").containsEntry("q1", value);
    }

    /** 2026 年没有 13 月，也没有 2 月 30 日。 */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"2026-13-45", "2026-02-30"})
    void impossibleCalendarDateIsRejected(String value) {
        Result result = validate(build(one(item("q1", "date", true))), answer("q1", value));

        assertThat(result.problems()).containsExactly(new Problem("q1", "日期格式不正确"));
    }

    // ---------- 跨题校验 ----------

    private static Built crossChecked() {
        String validation = "\"validations\": [{\"expr\": " + quoted("{q2} >= {q1}") + ", \"message\": " + quoted(MESSAGE) + "}]";
        return build(one(item("q1", "number", true), item("q2", "number", true, validation)));
    }

    @Test
    void failedValidationReturnsItsMessage() {
        Result result = validate(crossChecked(), Map.of("q1", 5, "q2", 3));

        assertThat(result.problems()).containsExactly(new Problem("q2", MESSAGE));
        assertThat(result.cleaned()).containsOnlyKeys("q1");
    }

    @Test
    void passedValidationKeepsTheAnswer() {
        Result result = validate(crossChecked(), Map.of("q1", 5, "q2", 5));

        assertThat(result.valid()).isTrue();
        assertThat(result.cleaned()).containsOnlyKeys("q1", "q2");
    }

    // ---------- 矩阵 ----------

    private static String matrix(boolean required) {
        return item("m", "matrix_single", required, matrixProps(List.of("r1", "r2"), List.of("1", "2")));
    }

    @Test
    void requiredMatrixWithMissingRowIsReported() {
        Result result = validate(build(one(matrix(true))), answer("m", Map.of("r1", "1")));

        assertThat(result.problems()).containsExactly(new Problem("m", "每一行都必须回答"));
        assertThat(result.cleaned()).isEmpty();
    }

    @Test
    void requiredMatrixWithNullCellIsReported() {
        Map<String, Object> cells = new HashMap<>();
        cells.put("r1", "1");
        cells.put("r2", null);

        assertThat(validate(build(one(matrix(true))), answer("m", cells)).problems())
                .containsExactly(new Problem("m", "每一行都必须回答"));
    }

    @Test
    void completeRequiredMatrixIsValid() {
        Result result = validate(build(one(matrix(true))), answer("m", Map.of("r1", "1", "r2", "2")));

        assertThat(result.valid()).isTrue();
        assertThat(result.cleaned()).containsOnlyKeys("m");
    }

    @Test
    void optionalMatrixMayBePartial() {
        Result result = validate(build(one(matrix(false))), answer("m", Map.of("r1", "1")));

        assertThat(result.valid()).isTrue();
        assertThat(result.cleaned()).containsEntry("m", Map.of("r1", "1"));
    }

    // ---------- cleaned ----------

    @Test
    void cleanedDropsHiddenAndDisabledItems() {
        Built built = build(one(
                item("q1", "number", true),
                item("q2", "number", false, visibleIf("{q1} = 1")),
                item("q3", "number", true, visibleIf("{q1} = 1")),
                item("q4", "number", true, field("enableIf", "{q1} = 1")),
                item("q5", "number", true)));

        Result result = validate(built, Map.of("q1", 2, "q2", 7, "q4", 8, "q5", 9, "ghost", 1));

        assertThat(result.valid()).as("隐藏题、禁用题即使必答也不报错").isTrue();
        assertThat(result.cleaned()).containsOnlyKeys("q1", "q5");
    }

    @Test
    void conditionHoldingKeepsTheItems() {
        Built built = build(one(
                item("q1", "number", true),
                item("q2", "number", false, visibleIf("{q1} = 1")),
                item("q4", "number", false, field("enableIf", "{q1} = 1"))));

        assertThat(validate(built, Map.of("q1", 1, "q2", 7, "q4", 8)).cleaned()).containsOnlyKeys("q1", "q2", "q4");
    }

    @Test
    void cleanedDropsItemsInSkippedBlock() {
        Built built = build(pages(
                block("b1", List.of(item("q1", "number", true))),
                blockIf("b2", "{q1} = 1", List.of(item("q2", "number", true)))));

        Result result = validate(built, Map.of("q1", 2, "q2", 7));

        assertThat(result.valid()).isTrue();
        assertThat(result.cleaned()).containsOnlyKeys("q1");
    }

    @Test
    void cleanedDropsItemsPastAJump() {
        String jump = "\"jumps\": [{\"when\": " + quoted("{q1} = 1") + ", \"to\": {\"kind\": \"ending\", \"id\": \"end_ok\"}}]";
        Built built = build(one(item("q1", "number", true, jump), item("q2", "number", true)));

        Result result = validate(built, Map.of("q1", 1, "q2", 7));

        assertThat(result.valid()).isTrue();
        assertThat(result.cleaned()).containsOnlyKeys("q1");
    }

    /** 协议允许说明文字带 code（Schema 和编译器都不拦），它仍然不可作答。 */
    @Test
    void cleanedDropsAnswersToNonAnswerableItems() {
        Built built = build(one(titled("n1", "note", "说明文字", false), item("q1", "number", true)));

        Result result = validate(built, Map.of("n1", "伪造的答案", "q1", 1));

        assertThat(result.cleaned()).containsOnlyKeys("q1");
    }
}
