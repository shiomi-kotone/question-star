package com.wenqu.core.expr;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 数值表达式的取值范围（区间分析）。结果页用它画出“总分 3～15”这样的范围，编译器用它找出永远不成立的条件（CHK-10）。
 *
 * <p>每个范围有两层：
 * <ul>
 *   <li>{@code full}：引用到的题都作答时的范围，结果页显示这个；</li>
 *   <li>{@code loose}：只要表达式有值就一定落在里面。sum、avg 这类聚合函数跳过没答的题，
 *       少答几题时总和可能低于 full 的下限，所以判断“永远不成立”只能用这一层。</li>
 * </ul>
 * 四则运算遇到空值整体为空，比较遇到空值为假（见 {@link Evaluator}），所以除了聚合函数，两层相同。
 * 算不出范围（文本、多选、隐藏字段、除数可能为 0 等）时返回空，调用方当作“不知道”。
 */
public final class ExprRange {

    /** 浮点误差的余量。只在明显超出范围时才断言条件不成立。 */
    private static final double EPSILON = 1e-9;

    private ExprRange() {
    }

    public record Interval(double min, double max) {
        public Interval {
            if (Double.isNaN(min) || Double.isNaN(max) || min > max) {
                throw new IllegalArgumentException("区间不合法：" + min + "～" + max);
            }
        }

        public static Interval of(double value) {
            return new Interval(value, value);
        }
    }

    public record Bounds(Interval full, Interval loose) {
        public static Bounds exact(Interval interval) {
            return new Bounds(interval, interval);
        }
    }

    /** 名字到范围。矩阵整题（{矩阵}）是多行，用 cells 给出每格的范围和行数。 */
    public interface Resolver {
        Optional<Bounds> range(String name, String path);

        default Optional<Cells> cells(String name) {
            return Optional.empty();
        }
    }

    public record Cells(Bounds each, int count) {}

    /** 不成立的那一处比较，以及两边的范围，用来写提示。 */
    public record Contradiction(Expr comparison, Bounds left, Bounds right) {}

    public static Optional<Bounds> of(Expr expression, Resolver resolver) {
        return switch (expression) {
            case Expr.Lit literal -> literal.value() instanceof Double value ? Optional.of(Bounds.exact(Interval.of(value))) : Optional.empty();
            case Expr.Var variable -> resolver.range(variable.name(), variable.path());
            case Expr.ListOf list -> Optional.empty();
            case Expr.Op operation -> operation(operation, resolver);
        };
    }

    /** 条件在任何答案下都不成立时，返回导致它不成立的比较。and 只要一边不成立，or 要两边都不成立。 */
    public static Optional<Contradiction> neverTrue(Expr condition, Resolver resolver) {
        if (!(condition instanceof Expr.Op op)) {
            return Optional.empty();
        }
        switch (op.op()) {
            case "and" -> {
                Optional<Contradiction> left = neverTrue(op.args().get(0), resolver);
                return left.isPresent() ? left : neverTrue(op.args().get(1), resolver);
            }
            case "or" -> {
                Optional<Contradiction> left = neverTrue(op.args().get(0), resolver);
                return left.isPresent() && neverTrue(op.args().get(1), resolver).isPresent() ? left : Optional.empty();
            }
            case ">", ">=", "<", "<=", "=" -> {
                Optional<Bounds> left = of(op.args().get(0), resolver);
                Optional<Bounds> right = of(op.args().get(1), resolver);
                if (left.isEmpty() || right.isEmpty()) {
                    return Optional.empty();
                }
                Interval a = left.get().loose();
                Interval b = right.get().loose();
                boolean impossible = switch (op.op()) {
                    case ">" -> a.max() <= b.min() + EPSILON;
                    case ">=" -> a.max() < b.min() - EPSILON;
                    case "<" -> a.min() >= b.max() - EPSILON;
                    case "<=" -> a.min() > b.max() + EPSILON;
                    default -> a.max() < b.min() - EPSILON || a.min() > b.max() + EPSILON;
                };
                return impossible ? Optional.of(new Contradiction(op, left.get(), right.get())) : Optional.empty();
            }
            default -> {
                return Optional.empty();
            }
        }
    }

    private static Optional<Bounds> operation(Expr.Op op, Resolver resolver) {
        return switch (op.op()) {
            case "neg" -> of(op.args().get(0), resolver).map(bounds -> map(bounds, ExprRange::negate));
            case "+", "-", "*", "/" -> {
                Optional<Bounds> left = of(op.args().get(0), resolver);
                Optional<Bounds> right = of(op.args().get(1), resolver);
                if (left.isEmpty() || right.isEmpty()) {
                    yield Optional.empty();
                }
                Optional<Interval> full = arithmetic(op.op(), left.get().full(), right.get().full());
                Optional<Interval> loose = arithmetic(op.op(), left.get().loose(), right.get().loose());
                yield full.isPresent() && loose.isPresent() ? Optional.of(new Bounds(full.get(), loose.get())) : Optional.empty();
            }
            case "round" -> round(op, resolver);
            case "sum", "avg", "min", "max" -> aggregate(op, resolver);
            default -> Optional.empty();
        };
    }

    private static Bounds map(Bounds bounds, java.util.function.UnaryOperator<Interval> function) {
        return new Bounds(function.apply(bounds.full()), function.apply(bounds.loose()));
    }

    private static Interval negate(Interval interval) {
        return new Interval(-interval.max(), -interval.min());
    }

    private static Optional<Interval> arithmetic(String op, Interval a, Interval b) {
        return switch (op) {
            case "+" -> Optional.of(new Interval(a.min() + b.min(), a.max() + b.max()));
            case "-" -> Optional.of(new Interval(a.min() - b.max(), a.max() - b.min()));
            case "*" -> Optional.of(hull(a.min() * b.min(), a.min() * b.max(), a.max() * b.min(), a.max() * b.max()));
            default -> {
                // 除数可能为 0 时结果为空值，范围说不清，不推断。
                if (b.min() <= 0 && b.max() >= 0) {
                    yield Optional.empty();
                }
                yield Optional.of(hull(a.min() / b.min(), a.min() / b.max(), a.max() / b.min(), a.max() / b.max()));
            }
        };
    }

    private static Interval hull(double... values) {
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (double value : values) {
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        return new Interval(low, high);
    }

    /** round(x) 或 round(x, 位数)，位数必须是字面量。取整是单调的，两端各自取整即可。 */
    private static Optional<Bounds> round(Expr.Op op, Resolver resolver) {
        double digits = 0;
        if (op.args().size() > 1) {
            if (!(op.args().get(1) instanceof Expr.Lit literal) || !(literal.value() instanceof Double given)) {
                return Optional.empty();
            }
            digits = given;
        }
        double scale = Math.pow(10, digits);
        return of(op.args().get(0), resolver).map(bounds -> map(bounds,
                interval -> new Interval(Math.floor(interval.min() * scale + 0.5) / scale, Math.floor(interval.max() * scale + 0.5) / scale)));
    }

    /**
     * 聚合函数的参数可以是几个值、列表或矩阵整题，先展开成一组范围。
     * full 按全部作答算；loose 按“任意非空的一部分作答”算：avg、min、max 落在各项范围的并集里，
     * sum 是各项可正可负部分之和（全为正时至少有一项，下限是最小的那一项）。
     */
    private static Optional<Bounds> aggregate(Expr.Op op, Resolver resolver) {
        List<Bounds> parts = new ArrayList<>();
        for (Expr argument : op.args()) {
            if (!collect(argument, resolver, parts)) {
                return Optional.empty();
            }
        }
        if (parts.isEmpty()) {
            return Optional.empty();
        }
        Interval full = switch (op.op()) {
            case "sum" -> new Interval(parts.stream().mapToDouble(part -> part.full().min()).sum(), parts.stream().mapToDouble(part -> part.full().max()).sum());
            case "avg" -> new Interval(parts.stream().mapToDouble(part -> part.full().min()).average().orElseThrow(),
                    parts.stream().mapToDouble(part -> part.full().max()).average().orElseThrow());
            case "min" -> new Interval(parts.stream().mapToDouble(part -> part.full().min()).min().orElseThrow(),
                    parts.stream().mapToDouble(part -> part.full().max()).min().orElseThrow());
            default -> new Interval(parts.stream().mapToDouble(part -> part.full().min()).max().orElseThrow(),
                    parts.stream().mapToDouble(part -> part.full().max()).max().orElseThrow());
        };
        double lowest = parts.stream().mapToDouble(part -> part.loose().min()).min().orElseThrow();
        double highest = parts.stream().mapToDouble(part -> part.loose().max()).max().orElseThrow();
        Interval loose;
        if (op.op().equals("sum")) {
            double low = lowest >= 0 ? lowest : parts.stream().mapToDouble(part -> Math.min(part.loose().min(), 0)).sum();
            double high = highest <= 0 ? highest : parts.stream().mapToDouble(part -> Math.max(part.loose().max(), 0)).sum();
            loose = new Interval(low, high);
        } else {
            loose = new Interval(lowest, highest);
        }
        return Optional.of(new Bounds(full, loose));
    }

    private static boolean collect(Expr argument, Resolver resolver, List<Bounds> into) {
        if (argument instanceof Expr.ListOf list) {
            for (Expr element : list.items()) {
                if (!collect(element, resolver, into)) {
                    return false;
                }
            }
            return true;
        }
        if (argument instanceof Expr.Var variable && variable.path() == null) {
            Optional<Cells> cells = resolver.cells(variable.name());
            if (cells.isPresent()) {
                for (int i = 0; i < cells.get().count(); i++) {
                    into.add(cells.get().each());
                }
                return cells.get().count() > 0;
            }
        }
        Optional<Bounds> bounds = of(argument, resolver);
        bounds.ifPresent(into::add);
        return bounds.isPresent();
    }
}
