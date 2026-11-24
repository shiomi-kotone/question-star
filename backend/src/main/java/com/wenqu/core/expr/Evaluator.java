package com.wenqu.core.expr;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 语法树解释器。frontend/src/engine/evaluate.ts 是逐行对应的另一份实现，
 * 两边都跑 protocol/conformance/ 里的用例，改动语义时要一起改。
 *
 * <p>值只有 null、Boolean、Double、String、List、Map 六种。
 * <p>对应功能：LOG-01 表达式语言。
 */
public final class Evaluator {

    private static final double EPSILON = 1e-9;

    private Evaluator() {
    }

    @SuppressWarnings("unchecked")
    public static Object evaluate(Object tree, Map<String, Object> scope) {
        Map<String, Object> node = (Map<String, Object>) tree;
        if (node.containsKey("lit")) {
            return number(node.get("lit"));
        }
        if (node.containsKey("var")) {
            return variable(node, scope);
        }
        if (node.containsKey("list")) {
            List<Object> values = new ArrayList<>();
            for (Object item : (List<Object>) node.get("list")) {
                values.add(evaluate(item, scope));
            }
            return values;
        }
        return operation((String) node.get("op"), (List<Object>) node.get("args"), scope);
    }

    public static boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value);
    }

    private static Object number(Object value) {
        return value instanceof Number number ? (Object) number.doubleValue() : value;
    }

    @SuppressWarnings("unchecked")
    private static Object variable(Map<String, Object> node, Map<String, Object> scope) {
        Object value = number(scope.get((String) node.get("var")));
        String path = (String) node.get("path");
        if (path == null) {
            return value;
        }
        return value instanceof Map<?, ?> map ? number(((Map<String, Object>) map).get(path)) : null;
    }

    private static Object operation(String op, List<Object> args, Map<String, Object> scope) {
        if (op.equals("if")) {
            return evaluate(args.get(isTrue(evaluate(args.get(0), scope)) ? 1 : 2), scope);
        }
        List<Object> values = new ArrayList<>(args.size());
        for (Object argument : args) {
            values.add(evaluate(argument, scope));
        }
        return apply(op, values);
    }

    private static Object apply(String op, List<Object> v) {
        return switch (op) {
            case "and" -> isTrue(v.get(0)) && isTrue(v.get(1));
            case "or" -> isTrue(v.get(0)) || isTrue(v.get(1));
            case "not" -> !isTrue(v.get(0));
            case "=" -> same(v.get(0), v.get(1));
            case "!=" -> v.get(0) != null && v.get(1) != null && !same(v.get(0), v.get(1));
            case ">", ">=", "<", "<=" -> order(op, v.get(0), v.get(1));
            case "in" -> v.get(0) != null && v.get(1) instanceof List<?> list && includes(list, v.get(0));
            case "+", "-", "*", "/", "%" -> arithmetic(op, v.get(0), v.get(1));
            case "neg" -> v.get(0) instanceof Double value ? (Object) (-value) : null;
            case "count" -> (double) flatten(v).size();
            case "sum", "avg", "min", "max" -> aggregate(op, numbers(v));
            case "round" -> round(v);
            case "len" -> length(v.get(0));
            case "contains" -> contains(v.get(0), v.get(1));
            case "isEmpty" -> isEmpty(v.get(0));
            default -> throw new IllegalArgumentException("未知运算：" + op);
        };
    }

    private static boolean same(Object left, Object right) {
        if (left instanceof Double a && right instanceof Double b) {
            return Math.abs(a - b) < EPSILON;
        }
        boolean comparable = (left instanceof String && right instanceof String) || (left instanceof Boolean && right instanceof Boolean);
        return comparable && left.equals(right);
    }

    private static boolean order(String op, Object left, Object right) {
        int sign;
        if (left instanceof Double a && right instanceof Double b) {
            // 不用 Double.compare：它把 -0.0 排在 0.0 前面，而这里要按数值比较。
            sign = a < b ? -1 : a > b ? 1 : 0;
        } else if (left instanceof String a && right instanceof String b) {
            sign = a.compareTo(b);
        } else {
            return false;
        }
        return switch (op) {
            case ">" -> sign > 0;
            case ">=" -> sign >= 0;
            case "<" -> sign < 0;
            default -> sign <= 0;
        };
    }

    private static boolean includes(Collection<?> list, Object value) {
        for (Object item : list) {
            if (same(number(item), value)) {
                return true;
            }
        }
        return false;
    }

    private static Object arithmetic(String op, Object left, Object right) {
        if (!(left instanceof Double a) || !(right instanceof Double b)) {
            return null;
        }
        if ((op.equals("/") || op.equals("%")) && b == 0) {
            return null;
        }
        double result = switch (op) {
            case "+" -> a + b;
            case "-" -> a - b;
            case "*" -> a * b;
            case "/" -> a / b;
            default -> a % b;
        };
        return Double.isFinite(result) ? (Object) result : null;
    }

    private static List<Object> flatten(List<Object> values) {
        List<Object> flat = new ArrayList<>();
        values.forEach(value -> collect(value, flat));
        return flat;
    }

    private static void collect(Object value, List<Object> into) {
        if (value instanceof Collection<?> list) {
            list.forEach(item -> collect(item, into));
        } else if (value instanceof Map<?, ?> map) {
            map.values().forEach(item -> collect(item, into));
        } else if (value != null) {
            into.add(number(value));
        }
    }

    private static List<Double> numbers(List<Object> values) {
        List<Double> result = new ArrayList<>();
        for (Object value : flatten(values)) {
            if (value instanceof Double number) {
                result.add(number);
            }
        }
        return result;
    }

    private static Object aggregate(String op, List<Double> values) {
        if (values.isEmpty()) {
            return null;
        }
        double total = 0;
        double smallest = Double.POSITIVE_INFINITY;
        double largest = Double.NEGATIVE_INFINITY;
        for (double value : values) {
            total += value;
            smallest = Math.min(smallest, value);
            largest = Math.max(largest, value);
        }
        return switch (op) {
            case "sum" -> total;
            case "avg" -> total / values.size();
            case "min" -> smallest;
            default -> largest;
        };
    }

    private static Object round(List<Object> values) {
        if (!(values.get(0) instanceof Double value)) {
            return null;
        }
        double digits = values.size() > 1 && values.get(1) instanceof Double given ? given : 0;
        double scale = Math.pow(10, digits);
        return Math.floor(value * scale + 0.5) / scale;
    }

    private static Object length(Object value) {
        if (value instanceof String text) {
            return (double) text.length();
        }
        if (value instanceof Collection<?> list) {
            return (double) list.size();
        }
        return value instanceof Map<?, ?> map ? (double) map.size() : 0.0;
    }

    private static boolean contains(Object haystack, Object needle) {
        if (needle == null) {
            return false;
        }
        if (haystack instanceof Collection<?> list) {
            return includes(list, needle);
        }
        return haystack instanceof String text && needle instanceof String part && text.contains(part);
    }

    private static boolean isEmpty(Object value) {
        return value == null
                || (value instanceof String text && text.isEmpty())
                || (value instanceof Collection<?> list && list.isEmpty())
                || (value instanceof Map<?, ?> map && map.isEmpty());
    }
}
