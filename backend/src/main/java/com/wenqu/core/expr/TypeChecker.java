package com.wenqu.core.expr;

import com.wenqu.core.expr.ExprType.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 编译时类型检查，错误编号 CHK-02，未定义的变量由解析器报 CHK-03。 */
public final class TypeChecker {

    public record Problem(String code, String message, Expr.Span span) {
    }

    public record Result(ExprType type, List<Problem> problems) {
    }

    public interface VarResolver {
        /** 变量不存在时把问题加入 problems，并返回 ANY。 */
        ExprType resolve(Expr.Var variable, List<Problem> problems);
    }

    private static final Set<String> ARITHMETIC = Set.of("+", "-", "*", "/", "%");
    private static final Set<String> ORDER = Set.of(">", ">=", "<", "<=");
    private static final Set<String> AGGREGATE = Set.of("sum", "avg", "min", "max");

    private final VarResolver resolver;
    private final List<Problem> problems = new ArrayList<>();

    private TypeChecker(VarResolver resolver) {
        this.resolver = resolver;
    }

    public static Result check(Expr expression, VarResolver resolver) {
        TypeChecker checker = new TypeChecker(resolver);
        ExprType type = checker.visit(expression);
        return new Result(type, List.copyOf(checker.problems));
    }

    private ExprType visit(Expr expression) {
        return switch (expression) {
            case Expr.Lit literal -> literalType(literal.value());
            case Expr.Var variable -> resolver.resolve(variable, problems);
            case Expr.ListOf list -> list(list);
            case Expr.Op operation -> operation(operation);
        };
    }

    private static ExprType literalType(Object value) {
        if (value == null) {
            return ExprType.NULL;
        }
        if (value instanceof Boolean) {
            return ExprType.BOOLEAN;
        }
        return value instanceof Number ? ExprType.NUMBER : ExprType.STRING;
    }

    private ExprType list(Expr.ListOf list) {
        Kind element = null;
        for (Expr item : list.items()) {
            ExprType type = visit(item);
            if (type.isFlexible()) {
                continue;
            }
            if (element != null && element != type.kind()) {
                problem("列表里混用了不同类型的值", item);
            }
            if (element == null) {
                element = type.kind();
            }
        }
        return ExprType.listOf(element == null ? Kind.ANY : element);
    }

    private ExprType operation(Expr.Op operation) {
        String op = operation.op();
        if (op.equals("and") || op.equals("or") || op.equals("not")) {
            operation.args().forEach(argument -> requireCondition(argument, "“" + op + "”的操作对象应该是条件"));
            return ExprType.BOOLEAN;
        }
        if (op.equals("=") || op.equals("!=")) {
            return equality(operation);
        }
        if (ORDER.contains(op)) {
            return order(operation);
        }
        if (op.equals("in")) {
            return in(operation);
        }
        if (ARITHMETIC.contains(op) || op.equals("neg")) {
            operation.args().forEach(argument -> requireNumber(argument, "“" + displayName(op) + "”只能用于数字"));
            return ExprType.NUMBER;
        }
        return call(operation);
    }

    private static String displayName(String op) {
        return op.equals("neg") ? "负号" : op;
    }

    private ExprType equality(Expr.Op operation) {
        Expr left = operation.args().get(0);
        Expr right = operation.args().get(1);
        ExprType leftType = visit(left);
        ExprType rightType = visit(right);
        if (leftType.is(Kind.NULL) || rightType.is(Kind.NULL)) {
            problem("和空值比较的结果永远为假，判断没有回答请用 isEmpty()", operation);
        } else if (!leftType.isFlexible() && !rightType.isFlexible() && leftType.kind() != rightType.kind()) {
            problem(mismatchMessage(left, leftType, right, rightType), operation);
        }
        return ExprType.BOOLEAN;
    }

    private static String mismatchMessage(Expr left, ExprType leftType, Expr right, ExprType rightType) {
        if (left instanceof Expr.Var variable && right instanceof Expr.Lit) {
            String name = variable.path() == null ? variable.name() : variable.name() + "." + variable.path();
            if (leftType.is(Kind.STRING) && rightType.is(Kind.NUMBER)) {
                return "“" + name + "”的答案是文本，比较的值要加引号，例如 \"" + number(((Expr.Lit) right).value()) + "\"";
            }
            return "“" + name + "”的答案是" + leftType.label() + "，不能和" + rightType.label() + "比较";
        }
        return "不能把" + leftType.label() + "和" + rightType.label() + "比较";
    }

    private static String number(Object value) {
        double number = ((Number) value).doubleValue();
        return number == Math.rint(number) ? Long.toString((long) number) : Double.toString(number);
    }

    private ExprType order(Expr.Op operation) {
        ExprType left = visit(operation.args().get(0));
        ExprType right = visit(operation.args().get(1));
        boolean bothNumbers = left.accepts(Kind.NUMBER) && right.accepts(Kind.NUMBER);
        boolean bothStrings = left.accepts(Kind.STRING) && right.accepts(Kind.STRING);
        if (!bothNumbers && !bothStrings) {
            problem("“" + operation.op() + "”两边应该都是数字或都是日期，现在是" + left.label() + "和" + right.label(), operation);
        }
        return ExprType.BOOLEAN;
    }

    private ExprType in(Expr.Op operation) {
        Expr leftExpression = operation.args().get(0);
        ExprType left = visit(leftExpression);
        ExprType right = visit(operation.args().get(1));
        if (left.is(Kind.LIST) || left.is(Kind.MAP)) {
            problem("“in”的左边应该是单个值，判断多选题请用 contains()", leftExpression);
        }
        if (!right.accepts(Kind.LIST)) {
            problem("“in”的右边应该是列表，例如 [\"3\", \"4\"]", operation.args().get(1));
        } else if (right.is(Kind.LIST) && right.element() != Kind.ANY && !left.isFlexible()
                && !left.is(Kind.LIST) && !left.is(Kind.MAP) && left.kind() != right.element()) {
            problem("左边是" + left.label() + "，右边的列表却是" + right.label(), operation);
        }
        return ExprType.BOOLEAN;
    }

    private ExprType call(Expr.Op call) {
        String name = call.op();
        List<Expr> args = call.args();
        if (AGGREGATE.contains(name)) {
            requireCount(call, 1, Integer.MAX_VALUE);
            args.forEach(this::requireNumbers);
            return ExprType.NUMBER;
        }
        switch (name) {
            case "count" -> {
                requireCount(call, 1, Integer.MAX_VALUE);
                args.forEach(this::visit);
                return ExprType.NUMBER;
            }
            case "round" -> {
                requireCount(call, 1, 2);
                args.forEach(argument -> requireNumber(argument, "round() 的参数应该是数字"));
                return ExprType.NUMBER;
            }
            case "len" -> {
                requireCount(call, 1, 1);
                args.forEach(this::requireMeasurable);
                return ExprType.NUMBER;
            }
            case "contains" -> {
                requireCount(call, 2, 2);
                return contains(call);
            }
            case "isEmpty" -> {
                requireCount(call, 1, 1);
                args.forEach(this::visit);
                return ExprType.BOOLEAN;
            }
            case "if" -> {
                requireCount(call, 3, 3);
                return conditional(call);
            }
            default -> {
                problem("没有名为 " + name + " 的函数", call);
                args.forEach(this::visit);
                return ExprType.ANY;
            }
        }
    }

    private ExprType contains(Expr.Op call) {
        if (call.args().size() != 2) {
            call.args().forEach(this::visit);
            return ExprType.BOOLEAN;
        }
        ExprType haystack = visit(call.args().get(0));
        ExprType needle = visit(call.args().get(1));
        if (!haystack.accepts(Kind.LIST) && !haystack.accepts(Kind.STRING)) {
            problem("contains() 的第一个参数应该是多选题或文本", call.args().get(0));
        }
        if (haystack.is(Kind.LIST) && haystack.element() != Kind.ANY && !needle.isFlexible() && needle.kind() != haystack.element()) {
            problem("要查找的值是" + needle.label() + "，列表却是" + haystack.label(), call.args().get(1));
        }
        return ExprType.BOOLEAN;
    }

    private ExprType conditional(Expr.Op call) {
        if (call.args().size() != 3) {
            call.args().forEach(this::visit);
            return ExprType.ANY;
        }
        requireCondition(call.args().get(0), "if() 的第一个参数应该是条件");
        ExprType whenTrue = visit(call.args().get(1));
        ExprType whenFalse = visit(call.args().get(2));
        if (whenTrue.isFlexible()) {
            return whenFalse;
        }
        if (whenFalse.isFlexible() || whenTrue.kind() == whenFalse.kind()) {
            return whenTrue;
        }
        problem("if() 的两个结果类型不一致：" + whenTrue.label() + "和" + whenFalse.label(), call);
        return ExprType.ANY;
    }

    private void requireCount(Expr.Op call, int min, int max) {
        int actual = call.args().size();
        if (actual < min || actual > max) {
            String expected = max == Integer.MAX_VALUE ? "至少 " + min + " 个" : min == max ? min + " 个" : min + " 到 " + max + " 个";
            problem(call.op() + "() 需要 " + expected + "参数，现在有 " + actual + " 个", call);
        }
    }

    private void requireCondition(Expr expression, String message) {
        if (!visit(expression).accepts(Kind.BOOLEAN)) {
            problem(message, expression);
        }
    }

    private void requireNumber(Expr expression, String message) {
        if (!visit(expression).accepts(Kind.NUMBER)) {
            problem(message, expression);
        }
    }

    /** 聚合函数接受数字、数字列表和带分值的矩阵。 */
    private void requireNumbers(Expr expression) {
        ExprType type = visit(expression);
        boolean numeric = type.accepts(Kind.NUMBER) || type.is(Kind.MAP)
                || (type.is(Kind.LIST) && (type.element() == Kind.NUMBER || type.element() == Kind.ANY));
        if (!numeric) {
            problem("这里需要数字，现在是" + type.label(), expression);
        }
    }

    private void requireMeasurable(Expr expression) {
        ExprType type = visit(expression);
        if (!type.accepts(Kind.STRING) && !type.is(Kind.LIST) && !type.is(Kind.MAP)) {
            problem("len() 只能用于文本或多选题", expression);
        }
    }

    private void problem(String message, Expr at) {
        problems.add(new Problem("CHK-02", message, at.span()));
    }
}
