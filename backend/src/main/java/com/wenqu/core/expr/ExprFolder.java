package com.wenqu.core.expr;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 常量折叠，用于 CHK-10（恒真恒假）和裁剪控制流图上的死分支。 */
public final class ExprFolder {

    private ExprFolder() {
    }

    /** 条件的结果在编译时已经确定时返回它，否则返回空。 */
    public static Optional<Boolean> constantCondition(Expr expression) {
        Folded folded = fold(expression);
        if (folded.constant) {
            return Optional.of(Evaluator.isTrue(folded.value));
        }
        return contradicts(expression) ? Optional.of(false) : Optional.empty();
    }

    private record Folded(boolean constant, Object value) {
        static final Folded UNKNOWN = new Folded(false, null);
    }

    private static Folded fold(Expr expression) {
        return switch (expression) {
            case Expr.Lit literal -> new Folded(true, literal.value() instanceof Number n ? (Object) n.doubleValue() : literal.value());
            case Expr.Var ignored -> Folded.UNKNOWN;
            case Expr.ListOf list -> list.items().stream().allMatch(item -> fold(item).constant) ? compute(list) : Folded.UNKNOWN;
            case Expr.Op operation -> foldOperation(operation);
        };
    }

    private static Folded foldOperation(Expr.Op operation) {
        List<Folded> args = new ArrayList<>();
        operation.args().forEach(argument -> args.add(fold(argument)));
        if (operation.op().equals("and") && args.stream().anyMatch(arg -> arg.constant && !Evaluator.isTrue(arg.value))) {
            return new Folded(true, false);
        }
        if (operation.op().equals("or") && args.stream().anyMatch(arg -> arg.constant && Evaluator.isTrue(arg.value))) {
            return new Folded(true, true);
        }
        return args.stream().allMatch(Folded::constant) ? compute(operation) : Folded.UNKNOWN;
    }

    private static Folded compute(Expr expression) {
        return new Folded(true, Evaluator.evaluate(ExprTree.toTree(expression), Map.of()));
    }

    /** {x} = 1 and {x} = 2 这样的写法，同一个变量不可能同时等于两个不同的值。 */
    private static boolean contradicts(Expr expression) {
        List<Expr> terms = new ArrayList<>();
        collectAnd(expression, terms);
        Map<String, Object> required = new HashMap<>();
        for (Expr term : terms) {
            if (!(term instanceof Expr.Op op) || !op.op().equals("=")) {
                continue;
            }
            if (op.args().get(0) instanceof Expr.Var variable && op.args().get(1) instanceof Expr.Lit literal) {
                String key = variable.name() + "." + variable.path();
                Object value = literal.value() instanceof Number n ? (Object) n.doubleValue() : literal.value();
                Object previous = required.putIfAbsent(key, value);
                if (previous != null && !previous.equals(value)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void collectAnd(Expr expression, List<Expr> terms) {
        if (expression instanceof Expr.Op op && op.op().equals("and")) {
            op.args().forEach(argument -> collectAnd(argument, terms));
        } else {
            terms.add(expression);
        }
    }
}
