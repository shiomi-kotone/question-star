package com.wenqu.core.runtime;

import com.wenqu.core.expr.Evaluator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 控制流图解释器。按当前答案走一遍问卷，得到实际路径、可见的题和结束页。
 * frontend/src/engine/walk.ts 是对应的另一份实现，两边都跑 protocol/conformance/ 的用例。
 *
 * <p>只读取走到的、可见的题的答案，所以被隐藏的题即使带着旧答案也不会影响后面的逻辑。
 *
 * <p>随机分组（LOG-15）走到时才分配：填写端、提交和发布前空跑用 {@code stopAtUnassigned}，
 * 走到还没有分配结果的 assign 随机分组就停下，pending 是它的节点编号，由服务端分配后再走。
 * 不停下时（作者预览、一致性用例）没有分配结果的随机分组按第一组走，这是协议原有的规则。
 * <p>对应功能：LOG-03 显示逻辑、LOG-04 跳转逻辑、LOG-05 条件结束、LOG-07 计算变量、LOG-08 题组逻辑、LOG-12 动态必填和禁用、LOG-14 题目和题组随机、QT-23 计算字段。
 */
public final class SurveyWalker {

    private static final int STEP_LIMIT = 100_000;

    /** 分组结果：assign 模式的值是分组 value，shuffle 模式的值是分组 value 的列表。 */
    public record Input(Map<String, Object> answers, Map<String, Object> hidden, Map<String, Object> assignments) {
    }

    public record VisibleItem(String id, boolean enabled, boolean required) {
    }

    /**
     * 轨迹里的一步（ANA-18）。题组节点 shown 表示显示条件成立，不成立就是“跳过”；题目节点 shown 表示题目可见。
     * viaJump 表示这一步是题目跳转到达的。跳进别的题组里的题时，会先补一步该题组的 block 节点。
     */
    public record Step(String node, boolean shown, boolean viaJump) {
    }

    /**
     * trace 按访问顺序记录走过的每个节点，水流图用它统计流向；pending 是停下时等待分配的随机分组节点，没停下时为 null。
     * 其余字段和 walk.ts 的结果一一对应。
     */
    public record Result(List<String> path, List<VisibleItem> items, String ending, Map<String, Object> values, Map<String, Object> computed, List<Step> trace,
            String pending) {
        public boolean finished() {
            return ending != null;
        }
    }

    private SurveyWalker() {
    }

    public static Result walk(Map<String, Object> compiled, Input input) {
        return walk(compiled, input, false);
    }

    /** @param stopAtUnassigned 走到还没有分配结果的 assign 随机分组时停下，而不是按第一组走 */
    public static Result walk(Map<String, Object> compiled, Input input, boolean stopAtUnassigned) {
        return new Run(compiled, input, stopAtUnassigned).execute();
    }

    private record Frame(List<Object> order, Map<String, Map<String, Object>> arms, String exit, int[] index) {
    }

    private static final class Run {
        private final Map<String, Object> compiled;
        private final Map<String, Map<String, Object>> nodes;
        private final Map<String, Map<String, Object>> symbols;
        private final Map<String, Map<String, Object>> itemsInfo;
        private final Map<String, Map<String, Object>> blocks;
        private final List<Map<String, Object>> variables;
        private final Input input;
        private final boolean stopAtUnassigned;
        private final Map<String, Object> scope = new LinkedHashMap<>();
        private final Map<String, Object> computed = new LinkedHashMap<>();
        private final List<String> path = new ArrayList<>();
        private final List<VisibleItem> visible = new ArrayList<>();
        private final Deque<Frame> frames = new ArrayDeque<>();
        private final List<Step> trace = new ArrayList<>();
        /** 轨迹里最近一次进入的题组，用来发现跳转直接进了别的题组。 */
        private String traceBlock;
        /** 上一步是题目跳转，下一步记 viaJump。 */
        private boolean jumped;
        private String ending;
        private String pending;

        @SuppressWarnings("unchecked")
        Run(Map<String, Object> compiled, Input input, boolean stopAtUnassigned) {
            this.compiled = compiled;
            this.nodes = (Map<String, Map<String, Object>>) compiled.get("nodes");
            this.symbols = (Map<String, Map<String, Object>>) compiled.get("symbols");
            this.itemsInfo = (Map<String, Map<String, Object>>) compiled.get("items");
            this.blocks = (Map<String, Map<String, Object>>) compiled.get("blocks");
            this.variables = (List<Map<String, Object>>) compiled.get("variables");
            this.input = input;
            this.stopAtUnassigned = stopAtUnassigned;
        }

        Result execute() {
            symbols.forEach((name, symbol) -> {
                if ("hidden".equals(symbol.get("kind"))) {
                    Object given = input.hidden().get(name);
                    scope.put(name, given != null ? given : symbol.get("default"));
                }
            });
            updateVariables();
            String current = (String) compiled.get("entry");
            int steps = 0;
            while (current != null && steps++ < STEP_LIMIT) {
                current = step(current);
            }
            return new Result(path, visible, ending, scope, computed, trace, pending);
        }

        @SuppressWarnings("unchecked")
        private String step(String id) {
            Map<String, Object> node = nodes.get(id);
            boolean viaJump = jumped;
            jumped = false;
            return switch ((String) node.get("kind")) {
                case "block" -> block(id, node, viaJump);
                case "item" -> item(id, node, viaJump);
                case "branch" -> {
                    trace.add(new Step(id, true, viaJump));
                    yield (String) node.get(Evaluator.isTrue(Evaluator.evaluate(node.get("when"), scope)) ? "then" : "else");
                }
                case "randomizer" -> {
                    trace.add(new Step(id, true, viaJump));
                    yield randomizer(node);
                }
                case "arm_end" -> {
                    trace.add(new Step(id, true, viaJump));
                    yield armEnd(node);
                }
                case "set" -> {
                    trace.add(new Step(id, true, viaJump));
                    setValue((String) node.get("name"), Evaluator.evaluate(node.get("value"), scope));
                    yield (String) node.get("next");
                }
                case "end" -> {
                    trace.add(new Step(id, true, viaJump));
                    ending = (String) node.get("ending");
                    yield null;
                }
                default -> throw new IllegalArgumentException("未知节点：" + node.get("kind"));
            };
        }

        private String block(String nodeId, Map<String, Object> node, boolean viaJump) {
            String id = (String) node.get("block");
            Object condition = blocks.get(id).get("visibleIf");
            boolean shown = condition == null || Evaluator.isTrue(Evaluator.evaluate(condition, scope));
            trace.add(new Step(nodeId, shown, viaJump));
            traceBlock = id;
            if (!shown) {
                return (String) node.get("skip");
            }
            enterBlock(id);
            return (String) node.get("next");
        }

        private void enterBlock(String id) {
            if (path.isEmpty() || !path.get(path.size() - 1).equals(id)) {
                path.add(id);
            }
        }

        @SuppressWarnings("unchecked")
        private String item(String nodeId, Map<String, Object> node, boolean viaJump) {
            String id = (String) node.get("item");
            Map<String, Object> info = itemsInfo.get(id);
            String owner = (String) info.get("block");
            if (!owner.equals(traceBlock)) {
                // 跳转直接进了别的题组里的题，没有经过那个题组的 block 节点，在轨迹里补上。
                trace.add(new Step("block:" + owner, true, viaJump));
                traceBlock = owner;
            }
            enterBlock(owner);
            boolean shown = holds(info.get("visibleIf"), true);
            trace.add(new Step(nodeId, shown, viaJump));
            if (!shown) {
                return (String) node.get("next");
            }
            boolean enabled = holds(info.get("enableIf"), true);
            boolean required = enabled && (Boolean.TRUE.equals(info.get("required")) || holds(info.get("requiredIf"), false));
            visible.add(new VisibleItem(id, enabled, required));
            if (enabled && Boolean.TRUE.equals(info.get("answerable"))) {
                String code = (String) info.get("code");
                Object value = normalize(input.answers().get(code), symbols.get(code));
                if (value != null) {
                    scope.put(code, value);
                    updateVariables();
                }
            }
            Object jumps = node.get("jumps");
            if (jumps != null) {
                for (Map<String, Object> jump : (List<Map<String, Object>>) jumps) {
                    if (Evaluator.isTrue(Evaluator.evaluate(jump.get("when"), scope))) {
                        jumped = true;
                        return (String) jump.get("to");
                    }
                }
            }
            return (String) node.get("next");
        }

        private boolean holds(Object condition, boolean whenMissing) {
            return condition == null ? whenMissing : Evaluator.isTrue(Evaluator.evaluate(condition, scope));
        }

        @SuppressWarnings("unchecked")
        private String randomizer(Map<String, Object> node) {
            Map<String, Map<String, Object>> arms = new LinkedHashMap<>();
            for (Map<String, Object> arm : (List<Map<String, Object>>) node.get("arms")) {
                arms.put((String) arm.get("value"), arm);
            }
            String saveAs = (String) node.get("saveAs");
            Object assignment = input.assignments().get(node.get("id"));
            if ("assign".equals(node.get("mode"))) {
                if (stopAtUnassigned && !arms.containsKey(assignment)) {
                    pending = (String) node.get("id");
                    return null;
                }
                Object chosen = arms.containsKey(assignment) ? assignment : arms.keySet().iterator().next();
                if (saveAs != null) {
                    setValue(saveAs, chosen);
                }
                return (String) arms.get(chosen).get("to");
            }
            List<Object> order = isOrderOf(assignment, arms) ? new ArrayList<>((Collection<?>) assignment) : new ArrayList<>(arms.keySet());
            if (saveAs != null) {
                setValue(saveAs, String.join(",", order.stream().map(String::valueOf).toList()));
            }
            frames.push(new Frame(order, arms, (String) node.get("next"), new int[] {0}));
            return (String) arms.get(order.get(0)).get("to");
        }

        /** 分配的顺序必须是全部分组的一个排列，否则按列出的顺序走。 */
        private static boolean isOrderOf(Object assignment, Map<String, Map<String, Object>> arms) {
            return assignment instanceof Collection<?> given && given.size() == arms.size() && new HashSet<>(given).equals(arms.keySet());
        }

        private String armEnd(Map<String, Object> node) {
            if (frames.isEmpty()) {
                return (String) node.get("next");
            }
            Frame frame = frames.peek();
            frame.index()[0]++;
            if (frame.index()[0] < frame.order().size()) {
                return (String) frame.arms().get(frame.order().get(frame.index()[0])).get("to");
            }
            frames.pop();
            return frame.exit();
        }

        private void setValue(String name, Object value) {
            scope.put(name, value);
            computed.put(name, value);
            updateVariables();
        }

        private void updateVariables() {
            for (Map<String, Object> variable : variables) {
                String name = (String) variable.get("name");
                Object value = Evaluator.evaluate(variable.get("expr"), scope);
                scope.put(name, value);
                computed.put(name, value);
            }
        }
    }

    /** 把原始答案转成表达式里的值：取出 {value, text} 的值，换算分值，空答案记为 null。 */
    @SuppressWarnings("unchecked")
    public static Object normalize(Object raw, Map<String, Object> symbol) {
        if (raw == null || symbol == null) {
            return null;
        }
        Map<String, Object> scores = (Map<String, Object>) symbol.get("scores");
        switch ((String) symbol.get("shape")) {
            case "list" -> {
                if (!(raw instanceof Collection<?> list) || list.isEmpty()) {
                    return null;
                }
                List<Object> values = new ArrayList<>();
                list.forEach(element -> values.add(unwrap(element)));
                return values;
            }
            case "map" -> {
                if (!(raw instanceof Map<?, ?> cells) || cells.isEmpty()) {
                    return null;
                }
                Map<String, Object> values = new LinkedHashMap<>();
                cells.forEach((row, cell) -> values.put(String.valueOf(row), score(unwrap(cell), scores)));
                return values;
            }
            default -> {
                Object value = score(unwrap(raw), scores);
                return "".equals(value) ? null : value;
            }
        }
    }

    /**
     * 答案是对象时取出参与表达式的那个值：带“其他”填写框的选项是 {value, text}，取 value；
     * AI 访谈题是 {text, turns}，取 text（编译器按字符串检查访谈题的类型）。前端 walk.ts 的 unwrap 同一规则。
     */
    private static Object unwrap(Object value) {
        if (value instanceof Map<?, ?> map) {
            if (map.containsKey("value")) {
                return map.get("value");
            }
            if (map.get("text") instanceof String text) {
                return text;
            }
        }
        return value;
    }

    private static Object score(Object value, Map<String, Object> scores) {
        if (value == null || scores == null) {
            return value;
        }
        return scores.get(String.valueOf(value));
    }
}
