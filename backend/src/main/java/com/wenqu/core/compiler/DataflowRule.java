package com.wenqu.core.compiler;

import com.wenqu.core.compiler.CfgNode.Kind;
import com.wenqu.core.compiler.ExprSite.Moment;
import com.wenqu.core.expr.Expr;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.FlowBlock;
import com.wenqu.core.survey.SurveyDefinition.FlowBranch;
import com.wenqu.core.survey.SurveyDefinition.FlowNode;
import com.wenqu.core.survey.SurveyDefinition.FlowRandomizer;
import com.wenqu.core.survey.SurveyDefinition.FlowSet;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CHK-04 和 CHK-11，和 Java 的“变量必须先赋值”是同一个道理。
 *
 * <pre>
 * MAY(n)  = 走到 n 时至少有一条路径回答过的变量，前驱取并集
 * MUST(n) = 走到 n 时所有路径都回答过的变量，前驱取交集
 * </pre>
 */
final class DataflowRule implements CheckRule {

    private record Reference(String name, boolean guarded) {
    }

    private static final class State {
        Set<String> may = new HashSet<>();
        Set<String> must = new HashSet<>();

        State copy() {
            State state = new State();
            state.may = new HashSet<>(may);
            state.must = new HashSet<>(must);
            return state;
        }
    }

    @Override
    public void check(CompileContext context) {
        if (context.graph.entry() == null || !context.graph.backEdges().isEmpty()) {
            return;
        }
        Map<CfgNode, State> in = new HashMap<>();
        Map<CfgNode, State> out = new HashMap<>();
        analyze(context, in, out);
        Map<String, Set<String>> siblings = shuffledSiblings(context);
        Set<String> reported = new HashSet<>();
        for (ExprSite site : context.sites) {
            if (site.moment() == Moment.NONE) {
                continue;
            }
            CfgNode node = context.graph.node(site.nodeId());
            if (node == null || !in.containsKey(node)) {
                continue;
            }
            State state = site.moment() == Moment.BEFORE ? in.get(node) : out.get(node);
            List<Reference> references = new ArrayList<>();
            collect(site.expression(), false, references);
            Set<String> guarded = new HashSet<>();
            references.stream().filter(Reference::guarded).forEach(reference -> guarded.add(reference.name()));
            for (Reference reference : references) {
                if (reported.add(site.key() + "|" + reference.name())) {
                    checkReference(context, site, node, state, new Reference(reference.name(), guarded.contains(reference.name())),
                            siblings.getOrDefault(site.nodeId(), Set.of()));
                }
            }
        }
    }

    private static void analyze(CompileContext context, Map<CfgNode, State> in, Map<CfgNode, State> out) {
        Map<CfgNode, List<CfgNode>> predecessors = new HashMap<>();
        List<CfgNode> order = context.graph.topologicalOrder();
        for (CfgNode node : order) {
            for (CfgNode.Edge edge : node.edges) {
                if (edge.to() != null) {
                    predecessors.computeIfAbsent(context.graph.node(edge.to()), key -> new ArrayList<>()).add(node);
                }
            }
        }
        for (CfgNode node : order) {
            State entering = merge(predecessors.getOrDefault(node, List.of()), out);
            in.put(node, entering);
            State leaving = entering.copy();
            transfer(context, node, leaving);
            out.put(node, leaving);
        }
    }

    private static State merge(List<CfgNode> predecessors, Map<CfgNode, State> out) {
        State merged = new State();
        boolean first = true;
        for (CfgNode predecessor : predecessors) {
            State state = out.get(predecessor);
            merged.may.addAll(state.may);
            if (first) {
                merged.must.addAll(state.must);
                first = false;
            } else {
                merged.must.retainAll(state.must);
            }
        }
        return merged;
    }

    private static void transfer(CompileContext context, CfgNode node, State state) {
        if (node.kind == Kind.ITEM && context.isAnswerable(node.item) && node.item.code() != null) {
            state.may.add(node.item.code());
            if (node.item.required() && !node.item.isConditional() && !node.conditionalBlock) {
                state.must.add(node.item.code());
            }
        }
        if (node.kind == Kind.SET) {
            state.may.add(node.set.name());
            state.must.add(node.set.name());
        }
        if (node.kind == Kind.RANDOMIZER && node.randomizer.saveAs() != null) {
            state.may.add(node.randomizer.saveAs());
            state.must.add(node.randomizer.saveAs());
        }
    }

    private static void checkReference(CompileContext context, ExprSite site, CfgNode node, State state, Reference reference, Set<String> siblings) {
        Symbol symbol = context.symbols.get(reference.name());
        if (symbol == null || symbol.kind() == Symbol.Kind.HIDDEN) {
            return;
        }
        Set<String> names = symbol.kind() == Symbol.Kind.VARIABLE ? dependencies(context, reference.name(), new HashSet<>()) : Set.of(reference.name());
        if (names.isEmpty()) {
            return;
        }
        if (names.stream().anyMatch(siblings::contains)) {
            context.warning("CHK-11", "“" + reference.name() + "”在随机顺序的另一个分支里，走到这里时可能还没有回答", site.location());
            return;
        }
        boolean mayExist = names.stream().anyMatch(state.may::contains);
        boolean mustExist = state.must.containsAll(names);
        if (!mayExist) {
            context.error("CHK-04", "引用了“" + reference.name() + "”，但走到这里时它在任何路径上都还没有被回答", site.location());
            return;
        }
        boolean ownAnswer = site.moment() == Moment.AFTER && node.item != null && reference.name().equals(node.item.code());
        if (!mustExist && !reference.guarded() && !ownAnswer) {
            // 题目文字里的答案引用（LOG-11）不是条件，没答时显示占位，不用 isEmpty() 兜底
            String consequence = site.condition() ? "此时条件按不成立处理。如果这是预期行为，可以用 isEmpty() 明确写出"
                    : "这时题目文字里显示“____”。可以把它设为必答，或者只在答过时显示这道题";
            context.warning("CHK-11", "“" + reference.name() + "”在部分路径上可能没有值，" + consequence, site.location());
        }
    }

    /** 计算变量最终依赖哪些题目。隐藏字段总有值，不算在内。 */
    private static Set<String> dependencies(CompileContext context, String variable, Set<String> visited) {
        Set<String> result = new HashSet<>();
        Expr expression = context.expression("variable:" + variable);
        if (expression == null || !visited.add(variable)) {
            return result;
        }
        Set<String> direct = new HashSet<>();
        ExpressionAnalyzer.collectReferences(expression, direct);
        for (String name : direct) {
            Symbol symbol = context.symbols.get(name);
            if (symbol == null || symbol.kind() == Symbol.Kind.HIDDEN) {
                continue;
            }
            if (symbol.kind() == Symbol.Kind.VARIABLE) {
                result.addAll(dependencies(context, name, visited));
            } else {
                result.add(name);
            }
        }
        return result;
    }

    private static void collect(Expr expression, boolean guarded, List<Reference> into) {
        switch (expression) {
            case Expr.Var variable -> into.add(new Reference(variable.name(), guarded));
            case Expr.ListOf list -> list.items().forEach(item -> collect(item, guarded, into));
            case Expr.Op operation -> {
                boolean inner = guarded || operation.op().equals("isEmpty");
                operation.args().forEach(argument -> collect(argument, inner, into));
            }
            case Expr.Lit ignored -> {
            }
        }
    }

    /** 随机顺序的分支之间谁先谁后不确定。返回每个节点“兄弟分支里才有”的变量。 */
    private static Map<String, Set<String>> shuffledSiblings(CompileContext context) {
        Map<String, Set<String>> result = new HashMap<>();
        walkRandomizers(context, context.survey.flow(), result);
        return result;
    }

    private static void walkRandomizers(CompileContext context, List<FlowNode> flow, Map<String, Set<String>> result) {
        for (FlowNode node : flow) {
            if (node instanceof FlowBranch branch) {
                walkRandomizers(context, branch.then(), result);
                if (branch.otherwise() != null) {
                    walkRandomizers(context, branch.otherwise(), result);
                }
            } else if (node instanceof FlowRandomizer randomizer) {
                randomizer.arms().forEach(arm -> walkRandomizers(context, arm.flow(), result));
                if (!randomizer.isAssign()) {
                    recordSiblings(context, randomizer, result);
                }
            }
        }
    }

    private static void recordSiblings(CompileContext context, FlowRandomizer randomizer, Map<String, Set<String>> result) {
        int count = randomizer.arms().size();
        List<Set<String>> nodes = new ArrayList<>();
        List<Set<String>> names = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Set<String> armNodes = new HashSet<>();
            Set<String> armNames = new HashSet<>();
            collectArm(context, randomizer.arms().get(i).flow(), armNodes, armNames);
            nodes.add(armNodes);
            names.add(armNames);
        }
        for (int i = 0; i < count; i++) {
            Set<String> others = new HashSet<>();
            for (int j = 0; j < count; j++) {
                if (j != i) {
                    others.addAll(names.get(j));
                }
            }
            others.removeAll(names.get(i));
            for (String node : nodes.get(i)) {
                result.computeIfAbsent(node, key -> new HashSet<>()).addAll(others);
            }
        }
    }

    private static void collectArm(CompileContext context, List<FlowNode> flow, Set<String> nodes, Set<String> names) {
        for (FlowNode node : flow) {
            switch (node) {
                case FlowBlock flowBlock -> {
                    Block block = context.blocks.get(flowBlock.block());
                    if (block == null) {
                        continue;
                    }
                    nodes.add("block:" + block.id());
                    for (Item item : block.items()) {
                        nodes.add("item:" + item.id());
                        if (item.code() != null) {
                            names.add(item.code());
                        }
                    }
                }
                case FlowBranch branch -> {
                    nodes.add("branch:" + branch.id());
                    collectArm(context, branch.then(), nodes, names);
                    if (branch.otherwise() != null) {
                        collectArm(context, branch.otherwise(), nodes, names);
                    }
                }
                case FlowRandomizer inner -> {
                    nodes.add("randomizer:" + inner.id());
                    inner.arms().forEach(arm -> collectArm(context, arm.flow(), nodes, names));
                }
                case FlowSet set -> {
                    nodes.add("set:" + set.id());
                    names.add(set.name());
                }
                default -> {
                }
            }
        }
    }
}
