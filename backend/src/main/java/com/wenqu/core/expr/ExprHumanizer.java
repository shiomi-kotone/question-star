package com.wenqu.core.expr;

import java.util.List;
import java.util.stream.Collectors;

/** 把表达式翻译成中文短句（LOG-20），用于路径名称、错误提示和流程图。翻译不了的部分保留原样。 */
public final class ExprHumanizer {

    private ExprHumanizer() {
    }

    public static String describe(Expr expression) {
        return switch (expression) {
            case Expr.Lit literal -> literal(literal.value());
            case Expr.Var variable -> variable(variable);
            case Expr.ListOf list -> list.items().stream().map(ExprHumanizer::describe).collect(Collectors.joining("、"));
            case Expr.Op operation -> operation(operation);
        };
    }

    /** 分支 else 一侧的描述。 */
    public static String describeNegation(Expr expression) {
        if (expression instanceof Expr.Op op && op.op().equals("=") && op.args().get(1) instanceof Expr.Lit lit && lit.value() instanceof Boolean bool) {
            return describe(op.args().get(0)) + "为" + (bool ? "否" : "是");
        }
        if (expression instanceof Expr.Op op && op.op().equals("=")) {
            return describe(op.args().get(0)) + "不为" + describe(op.args().get(1));
        }
        return "不满足（" + describe(expression) + "）";
    }

    private static String literal(Object value) {
        if (value == null) {
            return "空";
        }
        if (value instanceof Boolean bool) {
            return bool ? "是" : "否";
        }
        if (value instanceof Number number) {
            double amount = number.doubleValue();
            return amount == Math.rint(amount) ? Long.toString((long) amount) : Double.toString(amount);
        }
        return value.toString();
    }

    private static String variable(Expr.Var variable) {
        return variable.path() == null ? variable.name() : variable.name() + "的" + variable.path();
    }

    private static String operation(Expr.Op op) {
        List<Expr> args = op.args();
        return switch (op.op()) {
            case "and" -> describe(args.get(0)) + "，并且" + describe(args.get(1));
            case "or" -> describe(args.get(0)) + "，或者" + describe(args.get(1));
            case "not" -> "不满足（" + describe(args.get(0)) + "）";
            case "=" -> describe(args.get(0)) + "为" + describe(args.get(1));
            case "!=" -> describe(args.get(0)) + "不为" + describe(args.get(1));
            case ">" -> describe(args.get(0)) + "大于" + describe(args.get(1));
            case ">=" -> describe(args.get(0)) + "不小于" + describe(args.get(1));
            case "<" -> describe(args.get(0)) + "小于" + describe(args.get(1));
            case "<=" -> describe(args.get(0)) + "不大于" + describe(args.get(1));
            case "in" -> describe(args.get(0)) + "是" + describe(args.get(1)) + "之一";
            case "contains" -> describe(args.get(0)) + "包含" + describe(args.get(1));
            case "isEmpty" -> describe(args.get(0)) + "没有回答";
            case "+", "-", "*", "/", "%" -> describe(args.get(0)) + " " + op.op() + " " + describe(args.get(1));
            case "neg" -> "-" + describe(args.get(0));
            default -> op.op() + "(" + args.stream().map(ExprHumanizer::describe).collect(Collectors.joining(", ")) + ")";
        };
    }
}
