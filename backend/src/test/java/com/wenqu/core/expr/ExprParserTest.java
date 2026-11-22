package com.wenqu.core.expr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ExprParserTest {

    /** 把语法树写成不含位置信息的 S 表达式，便于比较形状。 */
    private static String shape(Expr expression) {
        return switch (expression) {
            case Expr.Lit literal -> literal(literal.value());
            case Expr.Var variable -> "{" + variable.name() + (variable.path() == null ? "" : "." + variable.path()) + "}";
            case Expr.ListOf list -> list.items().stream().map(ExprParserTest::shape).collect(Collectors.joining(" ", "[", "]"));
            case Expr.Op operation -> "(" + operation.op()
                    + operation.args().stream().map(argument -> " " + shape(argument)).collect(Collectors.joining()) + ")";
        };
    }

    private static String literal(Object value) {
        if (value instanceof Double number) {
            return number == Math.rint(number) ? Long.toString(number.longValue()) : number.toString();
        }
        return value instanceof String text ? "'" + text + "'" : String.valueOf(value);
    }

    private static String shape(String source) {
        return shape(ExprParser.parse(source));
    }

    private static ExprSyntaxException syntaxError(String source) {
        ExprSyntaxException error = catchThrowableOfType(ExprSyntaxException.class, () -> ExprParser.parse(source));
        assertThat(error).as("“%s”应该报语法错误", source).isNotNull();
        return error;
    }

    private static void assertError(String source, int start, int end, String... fragments) {
        ExprSyntaxException error = syntaxError(source);
        assertThat(error.getMessage()).contains(fragments);
        assertThat(error.span()).isEqualTo(new Expr.Span(start, end));
    }

    // 优先级：or < and < not < 比较 < 加减 < 乘除 < 负号

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "{a} or {b} and {c}     | (or {a} (and {b} {c}))",
        "{a} and {b} or {c}     | (or (and {a} {b}) {c})",
        "not {a} and {b}        | (and (not {a}) {b})",
        "{a} and not {b}        | (and {a} (not {b}))",
        "not {a} = 1            | (not (= {a} 1))",
        "not not {a}            | (not (not {a}))",
        "{a} + 1 > 2            | (> (+ {a} 1) 2)",
        "{a} in [1] and {b}     | (and (in {a} [1]) {b})",
        "1 + 2 * 3              | (+ 1 (* 2 3))",
        "1 * 2 + 3              | (+ (* 1 2) 3)",
        "-2 * 3                 | (* (neg 2) 3)",
        "2 * -3                 | (* 2 (neg 3))",
        "--1                    | (neg (neg 1))",
        "1 - 2 - 3              | (- (- 1 2) 3)",
        "8 / 4 % 3              | (% (/ 8 4) 3)",
        "{a} or {b} or {c}      | (or (or {a} {b}) {c})",
    })
    void respectsPrecedenceAndAssociativity(String source, String expected) {
        assertThat(shape(source)).isEqualTo(expected);
    }

    @Test
    void parenthesesOverridePrecedence() {
        assertThat(shape("(1 + 2) * 3")).isEqualTo("(* (+ 1 2) 3)");
        assertThat(shape("not ({a} or {b})")).isEqualTo("(not (or {a} {b}))");
        assertThat(shape("({a} or {b}) and {c}")).isEqualTo("(and (or {a} {b}) {c})");
        assertThat(shape("((1))")).isEqualTo("1");
    }

    @Test
    void parsesAllComparisonOperators() {
        for (String operator : new String[] {"=", "!=", ">", ">=", "<", "<="}) {
            assertThat(shape("{a} " + operator + " 1")).isEqualTo("(" + operator + " {a} 1)");
        }
    }

    @Test
    void parsesLists() {
        assertThat(shape("{a} in [\"3\", \"4\"]")).isEqualTo("(in {a} ['3' '4'])");
        assertThat(shape("[]")).isEqualTo("[]");
        assertThat(shape("[1 + 2, {a}]")).isEqualTo("[(+ 1 2) {a}]");
    }

    @Test
    void parsesFunctionCalls() {
        assertThat(shape("count()")).isEqualTo("(count)");
        assertThat(shape("avg({a}, 6 - {b})")).isEqualTo("(avg {a} (- 6 {b}))");
        assertThat(shape("round(avg({a}), 1)")).isEqualTo("(round (avg {a}) 1)");
        assertThat(shape("contains({a}, \"code\") or count({a}) >= 3"))
                .isEqualTo("(or (contains {a} 'code') (>= (count {a}) 3))");
    }

    @Test
    void parsesChineseVariablesAndMatrixRows() {
        assertThat(ExprParser.parse("{用过AI}")).isEqualTo(new Expr.Var("用过AI", null, new Expr.Span(0, 6)));
        assertThat(ExprParser.parse("{依赖度.a}")).isEqualTo(new Expr.Var("依赖度", "a", new Expr.Span(0, 7)));
        assertThat(shape("{用过AI} = true and {推荐度} >= 9")).isEqualTo("(and (= {用过AI} true) (>= {推荐度} 9))");
    }

    @Test
    void parsesLiterals() {
        assertThat(ExprParser.parse("true")).isEqualTo(new Expr.Lit(Boolean.TRUE, new Expr.Span(0, 4)));
        assertThat(ExprParser.parse("false")).isEqualTo(new Expr.Lit(Boolean.FALSE, new Expr.Span(0, 5)));
        assertThat(ExprParser.parse("null")).isEqualTo(new Expr.Lit(null, new Expr.Span(0, 4)));
        assertThat(ExprParser.parse("1.5")).isEqualTo(new Expr.Lit(1.5, new Expr.Span(0, 3)));
        assertThat(ExprParser.parse("'a'")).isEqualTo(new Expr.Lit("a", new Expr.Span(0, 3)));
        assertThat(ExprParser.parse("\"a\\\"b\\n\"")).isEqualTo(new Expr.Lit("a\"b\n", new Expr.Span(0, 8)));
    }

    @Test
    void recordsSpansOfCompositeExpressions() {
        assertThat(ExprParser.parse("{a} = 1").span()).isEqualTo(new Expr.Span(0, 7));
        assertThat(ExprParser.parse("  max(1, 2)").span()).isEqualTo(new Expr.Span(2, 11));
        assertThat(ExprParser.parse("[1, 2]").span()).isEqualTo(new Expr.Span(0, 6));
        assertThat(ExprParser.parse("not -1").span()).isEqualTo(new Expr.Span(0, 6));
    }

    // 语法错误：message 给问卷作者看，span 定位到具体字符

    @Test
    void chineseParenthesisAsksForEnglishOne() {
        assertError("（{a} = 1", 0, 1, "中文标点", "（", "改成英文", "(");
    }

    @Test
    void chineseQuoteAsksForEnglishOne() {
        assertError("{a} = “x”", 6, 7, "中文标点", "“", "改成英文", "\"");
    }

    @Test
    void otherChinesePunctuationIsAlsoExplained() {
        assertError("max(1，2)", 5, 6, "中文标点", "，", ",");
        assertError("{a} ＝ 1", 4, 5, "中文标点", "=");
        assertError("{a} in 【1】", 7, 8, "中文标点", "[");
        assertError("｛a｝", 0, 1, "中文标点", "{");
    }

    @Test
    void doubleEqualsIsExplained() {
        assertError("{a} == 1", 4, 6, "一个等号");
    }

    @Test
    void javaStyleLogicOperatorsAreExplained() {
        assertError("{a} = 1 && {b} = 2", 8, 10, "and");
        assertError("{a} = 1 || {b} = 2", 8, 10, "or");
    }

    @Test
    void chineseWordWithoutBracesIsExplained() {
        assertError("年级 = 1", 0, 2, "花括号", "{年级}");
    }

    @Test
    void englishWordWithoutBracesIsExplained() {
        assertError("grade = 1", 0, 5, "不是关键字", "{grade}");
    }

    @Test
    void unclosedQuoteIsReportedFromTheOpeningQuote() {
        assertError("\"abc", 0, 4, "引号");
        assertError("{a} = 'x", 6, 8, "引号");
    }

    @Test
    void unclosedBracketsAreReportedAtTheEnd() {
        assertError("(1 + 2", 6, 6, "右括号");
        assertError("max(1", 5, 5, "缺少 )");
        assertError("[1, 2", 5, 5, "缺少 ]");
    }

    @Test
    void unclosedBraceIsReportedFromTheOpeningBrace() {
        assertError("{a", 0, 2, "}");
        assertError("1 + {a", 4, 6, "}");
    }

    @Test
    void illegalVariableNamesAreRejected() {
        assertError("{}", 0, 2, "不合法");
        assertError("{a.b.c}", 0, 7, "不合法");
        assertError("{1a}", 0, 4, "不合法");
    }

    @Test
    void incompleteExpressionIsReportedAtTheEnd() {
        assertError("", 0, 0, "没有写完");
        assertError("{a} =", 5, 5, "没有写完");
        assertError("{a} and", 7, 7, "没有写完");
        assertError("not", 3, 3, "没有写完");
    }

    @Test
    void extraContentIsReportedAtTheFirstLeftoverToken() {
        assertError("1 2", 2, 3, "2", "多写了内容");
        assertError("{a} = 1 {b}", 8, 11, "{b}", "多写了内容");
        assertError("1 = 2 = 3", 6, 7, "多写了内容");
    }

    @Test
    void misplacedKeywordsAndSymbolsAreReported() {
        assertError("and 1", 0, 3, "and", "缺少内容");
        assertError(")", 0, 1, "不应该出现");
        assertError("{a} & 1", 4, 5, "不认识的符号");
        assertError("\"a\\q\"", 2, 4, "转义");
    }

    /** Character.isDigit 认全角数字，但 Double.valueOf 不认，全角数字也应该按语法错误提示。 */
    @Test
    void fullWidthDigitIsASyntaxErrorNotACrash() {
        syntaxError("{a} = １");
    }
}
