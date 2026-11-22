package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.FlowBranch;
import com.wenqu.core.survey.SurveyDefinition.FlowNode;
import com.wenqu.core.survey.SurveyDefinition.FlowRandomizer;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.List;

/** CHK-21：随机呈现和跳转逻辑放在一起时，实际效果往往和作者设想的不同。 */
final class RandomizationRule implements CheckRule {

    @Override
    public void check(CompileContext context) {
        for (Block block : context.survey.blocks()) {
            if (!block.shuffleItems() && block.pickItems() == null) {
                continue;
            }
            for (Item item : block.items()) {
                if (!item.jumps().isEmpty()) {
                    context.warning("CHK-21", "所在题组会随机呈现题目，这道题的跳转可能跳过随机排在后面的题", Location.of("item", item.id(), "jumps"));
                }
            }
        }
        checkWeights(context, context.survey.flow());
    }

    private void checkWeights(CompileContext context, List<FlowNode> flow) {
        for (FlowNode node : flow) {
            if (node instanceof FlowBranch branch) {
                checkWeights(context, branch.then());
                if (branch.otherwise() != null) {
                    checkWeights(context, branch.otherwise());
                }
            } else if (node instanceof FlowRandomizer randomizer) {
                boolean missing = "weighted".equals(randomizer.balance()) && randomizer.arms().stream().anyMatch(arm -> arm.weight() == null);
                if (missing) {
                    context.error("CHK-21", "按权重分组时，每个分组都要设置权重", Location.of("flow", randomizer.id(), "arms"));
                }
                randomizer.arms().forEach(arm -> checkWeights(context, arm.flow()));
            }
        }
    }
}
