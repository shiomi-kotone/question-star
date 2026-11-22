package com.wenqu.core.expr;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.expr.TypeChecker.Problem;
import com.wenqu.core.expr.TypeChecker.Result;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TypeCheckerTest {

    private static final ExprType TEXT_LIST = ExprType.listOf(ExprType.Kind.STRING);

    private static final Map<String, ExprType> VARIABLES = Map.of(
            "n", ExprType.NUMBER,
            "t", ExprType.STRING,
            "b", ExprType.BOOLEAN,
            "tags", TEXT_LIST,
            "m", ExprType.MAP);

    private static final TypeChecker.VarResolver RESOLVER = (variable, problems) -> {
        if (variable.name().equals("m") && variable.path() != null) {
            return ExprType.NUMBER;
        }
        ExprType type = VARIABLES.get(variable.name());
        if (type == null) {
            problems.add(new Problem("CHK-03", "不存在", variable.span()));
            return ExprType.ANY;
        }
        return type;
    };

    private static Result check(String source) {
        return TypeChecker.check(ExprParser.parse(source), RESOLVER);
    }

    private static void assertValid(String source, ExprType type) {
        Result result = check(source);
        assertThat(result.problems()).as(source).isEmpty();
        assertThat(result.type()).as(source).isEqualTo(type);
    }

    private static Problem singleProblem(String source) {
        List<Problem> problems = check(source).problems();
        assertThat(problems).as(source).hasSize(1);
        assertThat(problems.get(0).code()).isEqualTo("CHK-02");
        return problems.get(0);
    }

    private static void assertProblem(String source, int start, int end, String... fragments) {
        Problem problem = singleProblem(source);
        assertThat(problem.message()).contains(fragments);
        assertThat(problem.span()).isEqualTo(new Expr.Span(start, end));
    }

    @Test
    void validExpressionsReturnTheirType() {
        assertValid("{n} = 1", ExprType.BOOLEAN);
        assertValid("{t} = \"a\"", ExprType.BOOLEAN);
        assertValid("{b} = true and {n} >= 9", ExprType.BOOLEAN);
        assertValid("{t} in [\"3\", \"4\"]", ExprType.BOOLEAN);
        assertValid("{t} >= \"2026-01-01\"", ExprType.BOOLEAN);
        assertValid("not {b}", ExprType.BOOLEAN);
        assertValid("-{n} + 2 * {m.a}", ExprType.NUMBER);
        assertValid("count({tags}) >= 3", ExprType.BOOLEAN);
        assertValid("count({tags})", ExprType.NUMBER);
        assertValid("round({n}, 1)", ExprType.NUMBER);
        assertValid("len({t})", ExprType.NUMBER);
        assertValid("len({tags})", ExprType.NUMBER);
        assertValid("contains({tags}, \"code\")", ExprType.BOOLEAN);
        assertValid("contains({t}, \"code\")", ExprType.BOOLEAN);
        assertValid("isEmpty({tags})", ExprType.BOOLEAN);
        assertValid("if({b}, 1, 2)", ExprType.NUMBER);
        assertValid("if({b}, \"x\", \"y\")", ExprType.STRING);
        assertValid("[1, 2]", ExprType.listOf(ExprType.Kind.NUMBER));
    }

    @Test
    void textComparedToNumberAsksForQuotes() {
        assertProblem("{t} = 1", 0, 7, "t", "文本", "加引号", "\"1\"");
    }

    @Test
    void numberComparedToTextIsAProblem() {
        assertProblem("{n} = \"1\"", 0, 9, "n", "数字", "文本");
    }

    @Test
    void booleanComparedToNumberIsAProblem() {
        assertProblem("{b} != 1", 0, 8, "真假值", "数字");
    }

    @Test
    void orderingNeedsNumbersOrTextOnBothSides() {
        assertProblem("{t} > 1", 0, 7, ">", "文本", "数字");
        assertProblem("{b} > 1", 0, 7, ">");
    }

    @Test
    void logicOperandsMustBeConditions() {
        assertProblem("{n} and {b}", 0, 3, "and", "条件");
        assertProblem("{b} or {t}", 7, 10, "or", "条件");
        assertProblem("not {n}", 4, 7, "not", "条件");
    }

    @Test
    void arithmeticNeedsNumbers() {
        assertProblem("{t} + 1", 0, 3, "+", "数字");
        assertProblem("1 * {b}", 4, 7, "*", "数字");
        assertProblem("-{t}", 1, 4, "负号", "数字");
    }

    @Test
    void inNeedsAListOnTheRight() {
        assertProblem("{t} in \"a\"", 7, 10, "in", "列表");
        assertProblem("{n} in 3", 7, 8, "in", "列表");
    }

    @Test
    void inListElementsMustMatchTheLeftSide() {
        assertProblem("{n} in [\"a\"]", 0, 12, "数字", "文本列表");
        assertProblem("{t} in [1, 2]", 0, 13, "文本", "数字列表");
    }

    @Test
    void multipleChoiceOnTheLeftOfInSuggestsContains() {
        assertProblem("{tags} in [\"a\"]", 0, 6, "contains()");
        assertProblem("{m} in [\"a\"]", 0, 3, "contains()");
    }

    @ParameterizedTest
    @ValueSource(strings = {"round()", "round(1, 2, 3)", "len()", "len(\"a\", \"b\")", "contains(\"a\")",
        "isEmpty()", "isEmpty(1, 2)", "if(true, 1)", "avg()", "count()"})
    void wrongArgumentCountIsReported(String source) {
        Problem problem = singleProblem(source);
        assertThat(problem.message()).contains("需要", "参数");
        assertThat(problem.span()).isEqualTo(new Expr.Span(0, source.length()));
    }

    @Test
    void unknownFunctionIsReported() {
        assertProblem("foo(1)", 0, 6, "foo", "函数");
        assertThat(check("foo(1)").type()).isEqualTo(ExprType.ANY);
    }

    @Test
    void unknownFunctionStillChecksItsArguments() {
        assertThat(check("foo({t} + 1)").problems()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{n} = null", "{t} != null", "null = {n}"})
    void comparingWithNullLiteralSuggestsIsEmpty(String source) {
        Problem problem = singleProblem(source);
        assertThat(problem.message()).contains("isEmpty()");
        assertThat(problem.span()).isEqualTo(new Expr.Span(0, source.length()));
    }

    @Test
    void ifBranchesMustHaveTheSameType() {
        assertProblem("if({b}, 1, \"a\")", 0, 15, "if()", "数字", "文本");
        assertThat(check("if({b}, 1, \"a\")").type()).isEqualTo(ExprType.ANY);
    }

    @Test
    void ifConditionMustBeACondition() {
        assertProblem("if({n}, 1, 2)", 3, 6, "if()", "条件");
    }

    @Test
    void ifWithNullBranchTakesTheOtherType() {
        assertValid("if({b}, null, 2)", ExprType.NUMBER);
        assertValid("if({b}, \"x\", null)", ExprType.STRING);
    }

    @Test
    void aggregatesAcceptNumbersNumberListsAndMatrices() {
        assertValid("sum({n}, 1)", ExprType.NUMBER);
        assertValid("sum({m})", ExprType.NUMBER);
        assertValid("sum([1, 2])", ExprType.NUMBER);
        assertValid("avg({m.a}, {m.b}, 6 - {m.c})", ExprType.NUMBER);
        assertValid("max({m}, {n})", ExprType.NUMBER);
    }

    @Test
    void aggregatesRejectTextAndTextLists() {
        assertProblem("sum({tags})", 4, 10, "数字", "文本列表");
        assertProblem("avg({t})", 4, 7, "数字", "文本");
        assertProblem("min([\"a\"])", 4, 9, "数字");
    }

    @Test
    void containsElementMustMatchTheList() {
        assertProblem("contains({tags}, 1)", 17, 18, "数字", "文本列表");
    }

    @Test
    void containsNeedsAListOrText() {
        assertProblem("contains({n}, 1)", 9, 12, "contains()");
        assertProblem("contains({m}, \"a\")", 9, 12, "contains()");
    }

    @Test
    void lenNeedsTextOrList() {
        assertProblem("len({n})", 4, 7, "len()");
    }

    @Test
    void roundNeedsNumbers() {
        assertProblem("round({t})", 6, 9, "round()", "数字");
    }

    @Test
    void mixedListIsAProblem() {
        assertProblem("[1, \"a\"]", 4, 7, "混用");
    }

    @Test
    void unknownVariableDoesNotCascade() {
        List<Problem> problems = check("{nope} + 1 > 2").problems();
        assertThat(problems).extracting(Problem::code).containsExactly("CHK-03");
    }
}
