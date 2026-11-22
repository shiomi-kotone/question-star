package com.wenqu.core.compiler;

import com.wenqu.core.expr.Expr;
import com.wenqu.core.expr.ExprFolder;
import com.wenqu.core.expr.ExprRange;
import java.math.BigDecimal;
import java.util.Optional;

/**
 * CHK-10：结果在编译时就能确定的条件，通常是写错了。
 *
 * <p>两种情况：常量折叠后是固定值（{@code 1 > 2}）；按取值范围不可能成立（总分最高 15 分，条件写成 {@code {总分} >= 16}），
 * 测评按分数分档时最容易写出后一种。范围推断只报“永远不成立”：没答的题会让表达式为空、比较为假，“永远成立”说不准。
 */
final class ConstantConditionRule implements CheckRule {

    @Override
    public void check(CompileContext context) {
        for (ExprSite site : context.sites) {
            if (!site.condition()) {
                continue;
            }
            Optional<Boolean> constant = ExprFolder.constantCondition(site.expression());
            if (constant.isPresent()) {
                context.warning("CHK-10", "这个条件永远" + (constant.get() ? "成立" : "不成立") + "：" + site.source(), site.location());
                continue;
            }
            ExprRange.neverTrue(site.expression(), context.ranges).ifPresent(contradiction ->
                    context.warning("CHK-10", "这个条件永远不成立：" + reason(site.source(), contradiction) + "，条件是 " + site.source(), site.location()));
        }
    }

    /** 说清是哪一边的范围够不着：“{总分} 最大是 15”。 */
    static String reason(String source, ExprRange.Contradiction contradiction) {
        Expr.Op comparison = (Expr.Op) contradiction.comparison();
        Expr leftExpr = comparison.args().get(0);
        Expr rightExpr = comparison.args().get(1);
        ExprRange.Interval left = contradiction.left().loose();
        ExprRange.Interval right = contradiction.right().loose();
        String leftText = text(source, leftExpr);
        String rightText = text(source, rightExpr);
        boolean leftLiteral = leftExpr instanceof Expr.Lit;
        boolean rightLiteral = rightExpr instanceof Expr.Lit;
        return switch (comparison.op()) {
            case ">", ">=" -> describe(leftText, "最大是", left.max(), leftLiteral, rightText, "最小是", right.min(), rightLiteral);
            case "<", "<=" -> describe(leftText, "最小是", left.min(), leftLiteral, rightText, "最大是", right.max(), rightLiteral);
            default -> {
                String leftRange = leftText + " 在 " + number(left.min()) + "～" + number(left.max()) + " 之间";
                String rightRange = rightText + " 在 " + number(right.min()) + "～" + number(right.max()) + " 之间";
                yield leftLiteral ? rightRange : rightLiteral ? leftRange : leftRange + "，" + rightRange;
            }
        };
    }

    private static String describe(String leftText, String leftWord, double leftValue, boolean leftLiteral,
                                   String rightText, String rightWord, double rightValue, boolean rightLiteral) {
        String leftPart = leftText + " " + leftWord + " " + number(leftValue);
        String rightPart = rightText + " " + rightWord + " " + number(rightValue);
        return leftLiteral ? rightPart : rightLiteral ? leftPart : leftPart + "，" + rightPart;
    }

    private static String text(String source, Expr expression) {
        Expr.Span span = expression.span();
        return span.start() >= 0 && span.end() <= source.length() ? source.substring(span.start(), span.end()).trim() : "表达式";
    }

    static String number(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
