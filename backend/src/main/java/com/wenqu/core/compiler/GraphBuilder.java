package com.wenqu.core.compiler;

import com.wenqu.core.compiler.CfgNode.ArmTarget;
import com.wenqu.core.compiler.CfgNode.Edge;
import com.wenqu.core.compiler.CfgNode.Kind;
import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.expr.Expr;
import com.wenqu.core.expr.ExprFolder;
import com.wenqu.core.expr.ExprHumanizer;
import com.wenqu.core.survey.SurveyDefinition.Arm;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.Ending;
import com.wenqu.core.survey.SurveyDefinition.FlowBlock;
import com.wenqu.core.survey.SurveyDefinition.FlowBranch;
import com.wenqu.core.survey.SurveyDefinition.FlowEnd;
import com.wenqu.core.survey.SurveyDefinition.FlowNode;
import com.wenqu.core.survey.SurveyDefinition.FlowRandomizer;
import com.wenqu.core.survey.SurveyDefinition.FlowSet;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyDefinition.Jump;
import com.wenqu.core.survey.SurveyDefinition.Target;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 把 flow 树和跳转合并成控制流图。结果恒定的条件会被裁掉一侧，这样死分支里的题能被 CHK-05 查出来。 */
final class GraphBuilder {

    private final CompileContext context;
    private final ControlFlowGraph graph;
    private final Set<String> placedBlocks = new HashSet<>();

    GraphBuilder(CompileContext context) {
        this.context = context;
        this.graph = context.graph;
    }

    void run() {
        for (Ending ending : context.survey.endings()) {
            CfgNode node = new CfgNode("ending:" + ending.id(), Kind.END);
            node.ending = ending;
            graph.add(node);
        }
        graph.setEntry(list(context.survey.flow(), null));
        for (CfgNode node : graph.nodes()) {
            if (node.kind == Kind.ITEM) {
                resolveJumps(node);
            }
            connect(node);
        }
    }

    /** 反向处理，这样每个节点创建时已经知道下一个节点。 */
    private String list(List<FlowNode> flow, String next) {
        String following = next;
        for (int i = flow.size() - 1; i >= 0; i--) {
            following = node(flow.get(i), following);
        }
        return following;
    }

    private String node(FlowNode flowNode, String next) {
        return switch (flowNode) {
            case FlowBlock block -> block(block, next);
            case FlowBranch branch -> branch(branch, next);
            case FlowRandomizer randomizer -> randomizer(randomizer, next);
            case FlowSet set -> set(set, next);
            case FlowEnd end -> end(end, next);
        };
    }

    private String block(FlowBlock flowBlock, String next) {
        Block block = context.blocks.get(flowBlock.block());
        if (block == null) {
            context.error("CHK-03", "流程引用了不存在的题组“" + flowBlock.block() + "”", Location.of("block", flowBlock.block()));
            return next;
        }
        if (!placedBlocks.add(block.id())) {
            context.error("CHK-03", "题组“" + block.id() + "”在流程里出现了多次，同一道题不能回答两遍", Location.of("block", block.id()));
            return next;
        }
        boolean conditional = block.visibleIf() != null || block.pickItems() != null;
        String following = next;
        List<Item> items = block.items();
        for (int i = items.size() - 1; i >= 0; i--) {
            CfgNode node = new CfgNode("item:" + items.get(i).id(), Kind.ITEM);
            node.item = items.get(i);
            node.block = block;
            node.next = following;
            node.conditionalBlock = conditional;
            graph.add(node);
            following = node.id;
        }
        CfgNode entry = new CfgNode("block:" + block.id(), Kind.BLOCK);
        entry.block = block;
        entry.next = following;
        entry.skip = next;
        graph.add(entry);
        return entry.id;
    }

    private String branch(FlowBranch branch, String next) {
        CfgNode node = new CfgNode("branch:" + branch.id(), Kind.BRANCH);
        node.branch = branch;
        node.thenTo = list(branch.then(), next);
        node.elseTo = branch.otherwise() == null ? next : list(branch.otherwise(), next);
        graph.add(node);
        return node.id;
    }

    private String randomizer(FlowRandomizer randomizer, String next) {
        CfgNode node = new CfgNode("randomizer:" + randomizer.id(), Kind.RANDOMIZER);
        node.randomizer = randomizer;
        node.next = next;
        graph.add(node);
        if (randomizer.isAssign()) {
            for (Arm arm : randomizer.arms()) {
                node.arms.add(new ArmTarget(arm, list(arm.flow(), next), null));
            }
            return node.id;
        }
        // 打乱顺序时所有分支都要走。静态分析按列出的顺序串起来，运行时由解释器按实际顺序执行。
        String following = next;
        ArmTarget[] targets = new ArmTarget[randomizer.arms().size()];
        for (int i = randomizer.arms().size() - 1; i >= 0; i--) {
            Arm arm = randomizer.arms().get(i);
            CfgNode end = new CfgNode("armEnd:" + randomizer.id() + ":" + arm.value(), Kind.ARM_END);
            end.next = following;
            graph.add(end);
            following = list(arm.flow(), end.id);
            targets[i] = new ArmTarget(arm, following, end.id);
        }
        node.arms.addAll(List.of(targets));
        return node.id;
    }

    private String set(FlowSet set, String next) {
        CfgNode node = new CfgNode("set:" + set.id(), Kind.SET);
        node.set = set;
        node.next = next;
        graph.add(node);
        return node.id;
    }

    private String end(FlowEnd end, String next) {
        String id = "ending:" + end.ending();
        if (!graph.contains(id)) {
            context.error("CHK-03", "流程引用了不存在的结束页“" + end.ending() + "”", Location.of("ending", end.ending()));
            return next;
        }
        return id;
    }

    private void resolveJumps(CfgNode node) {
        for (int i = 0; i < node.item.jumps().size(); i++) {
            Jump jump = node.item.jumps().get(i);
            Target target = jump.to();
            String id = target.kind() + ":" + target.id();
            Location location = Location.of("item", node.item.id(), "jumps[" + i + "]");
            if (!graph.contains(id)) {
                boolean exists = switch (target.kind()) {
                    case "item" -> context.items.containsKey(target.id());
                    case "block" -> context.blocks.containsKey(target.id());
                    default -> context.endings.containsKey(target.id());
                };
                context.error("CHK-03", exists ? "跳转目标“" + target.id() + "”没有放进流程" : "跳转目标“" + target.id() + "”不存在", location);
                node.jumpTargets.add(null);
            } else {
                node.jumpTargets.add(id);
            }
        }
    }

    private void connect(CfgNode node) {
        switch (node.kind) {
            case BLOCK -> connectBlock(node);
            case ITEM -> connectItem(node);
            case BRANCH -> connectBranch(node);
            case RANDOMIZER -> connectRandomizer(node);
            case ARM_END, SET -> node.edges.add(new Edge(node.next, null));
            case END -> {
            }
        }
    }

    private void connectBlock(CfgNode node) {
        Optional<Boolean> constant = constant("block:" + node.block.id() + ":visibleIf");
        if (constant.isEmpty() || constant.get()) {
            node.edges.add(new Edge(node.next, null));
        }
        if (node.block.visibleIf() != null && (constant.isEmpty() || !constant.get())) {
            node.edges.add(new Edge(node.skip, null));
        }
    }

    private void connectItem(CfgNode node) {
        boolean always = false;
        for (int i = 0; i < node.jumpTargets.size(); i++) {
            String key = "item:" + node.item.id() + ":jump:" + i;
            Optional<Boolean> constant = constant(key);
            if (constant.isPresent() && !constant.get()) {
                continue;
            }
            Expr expression = context.expression(key);
            String label = expression == null ? null : ExprHumanizer.describe(expression);
            String target = node.jumpTargets.get(i);
            if (target != null) {
                node.edges.add(new Edge(target, label));
            }
            if (constant.isPresent() && node.item.visibleIf() == null && !node.conditionalBlock) {
                always = true;
                break;
            }
        }
        if (!always) {
            node.edges.add(new Edge(node.next, null));
        }
    }

    private void connectBranch(CfgNode node) {
        String key = "branch:" + node.branch.id() + ":when";
        Optional<Boolean> constant = constant(key);
        Expr expression = context.expression(key);
        if (constant.isEmpty() || constant.get()) {
            node.edges.add(new Edge(node.thenTo, expression == null ? null : ExprHumanizer.describe(expression)));
        }
        if (constant.isEmpty() || !constant.get()) {
            node.edges.add(new Edge(node.elseTo, expression == null ? null : ExprHumanizer.describeNegation(expression)));
        }
    }

    private void connectRandomizer(CfgNode node) {
        if (node.randomizer.isAssign()) {
            node.arms.forEach(arm -> node.edges.add(new Edge(arm.entry(), arm.arm().label())));
        } else if (!node.arms.isEmpty()) {
            node.edges.add(new Edge(node.arms.get(0).entry(), null));
        }
    }

    private Optional<Boolean> constant(String key) {
        Expr expression = context.expression(key);
        return expression == null ? Optional.empty() : ExprFolder.constantCondition(expression);
    }
}
