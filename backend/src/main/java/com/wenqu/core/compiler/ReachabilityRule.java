package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.Ending;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.List;
import java.util.Set;

/** CHK-05：从入口出发到不了的题和题组。 */
final class ReachabilityRule implements CheckRule {

    @Override
    public void check(CompileContext context) {
        Set<CfgNode> reachable = context.graph.reachable();
        for (Block block : context.survey.blocks()) {
            List<Item> lost = block.items().stream().filter(item -> !isReached(context, reachable, item)).toList();
            if (!context.graph.contains("block:" + block.id())) {
                context.error("CHK-05", "题组“" + title(block) + "”没有放进流程，里面的题不会出现", Location.of("block", block.id()));
            } else if (!lost.isEmpty() && lost.size() == block.items().size()) {
                context.error("CHK-05", "题组“" + title(block) + "”在任何路径上都不会出现", Location.of("block", block.id()));
            } else {
                lost.forEach(item -> context.error("CHK-05", "这道题在任何路径上都不会出现", Location.of("item", item.id())));
            }
        }
        for (Ending ending : context.survey.endings()) {
            CfgNode node = context.graph.node("ending:" + ending.id());
            if (!reachable.contains(node)) {
                context.warning("CHK-05", "结束页“" + ending.title() + "”不会被用到", Location.of("ending", ending.id()));
            }
        }
    }

    private static boolean isReached(CompileContext context, Set<CfgNode> reachable, Item item) {
        CfgNode node = context.graph.node("item:" + item.id());
        return node != null && reachable.contains(node);
    }

    private static String title(Block block) {
        return block.title() == null ? block.id() : block.title();
    }
}
