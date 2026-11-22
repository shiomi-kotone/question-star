package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;

/** CHK-06：问卷不允许回到已经走过的地方，否则可能永远填不完。 */
final class CycleRule implements CheckRule {

    @Override
    public void check(CompileContext context) {
        for (ControlFlowGraph.BackEdge edge : context.graph.backEdges()) {
            String message = "从这里跳转到“" + describe(edge.to()) + "”会形成循环，填写者可能永远答不完";
            context.error("CHK-06", message, locate(edge.from()));
        }
    }

    private static String describe(CfgNode node) {
        if (node.item != null) {
            return node.item.code() != null ? node.item.code() : node.item.id();
        }
        return node.block != null && node.block.title() != null ? node.block.title() : node.id;
    }

    static Location locate(CfgNode node) {
        if (node.item != null) {
            return Location.of("item", node.item.id());
        }
        if (node.block != null) {
            return Location.of("block", node.block.id());
        }
        if (node.branch != null) {
            return Location.of("flow", node.branch.id());
        }
        if (node.randomizer != null) {
            return Location.of("flow", node.randomizer.id());
        }
        if (node.set != null) {
            return Location.of("flow", node.set.id());
        }
        return Location.of("flow", node.id);
    }
}
