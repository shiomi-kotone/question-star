package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;

/** CHK-07：每条路径都必须进入结束页。 */
final class TerminationRule implements CheckRule {

    @Override
    public void check(CompileContext context) {
        if (context.graph.entry() == null) {
            context.error("CHK-07", "流程是空的，请至少添加一个题组和一个结束页", Location.of("survey", "flow"));
            return;
        }
        for (CfgNode node : context.graph.reachable()) {
            boolean deadEnd = node.edges.stream().anyMatch(edge -> edge.to() == null);
            if (deadEnd) {
                context.error("CHK-07", "流程走到这里就断了，没有进入结束页。请在流程最后添加结束节点", CycleRule.locate(node));
            }
        }
    }
}
