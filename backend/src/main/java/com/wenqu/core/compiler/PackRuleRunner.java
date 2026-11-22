package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.pack.PackRule;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.FlowBlock;
import com.wenqu.core.survey.SurveyDefinition.FlowBranch;
import com.wenqu.core.survey.SurveyDefinition.FlowNode;
import com.wenqu.core.survey.SurveyDefinition.FlowRandomizer;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 在通用规则之后跑当前场景包的规则（PKG-01），把编译器的内部结构包成 {@link PackRule.Check} 交给它。 */
final class PackRuleRunner implements CheckRule {

    @Override
    public void check(CompileContext context) {
        Adapter adapter = new Adapter(context);
        for (PackRule rule : context.pack.rules()) {
            rule.check(adapter);
        }
    }

    private static final class Adapter implements PackRule.Check {
        private final CompileContext context;
        private List<Item> ordered;

        Adapter(CompileContext context) {
            this.context = context;
        }

        @Override
        public SurveyDefinition survey() {
            return context.survey;
        }

        @Override
        public List<Item> itemsInFlowOrder() {
            if (ordered == null) {
                Set<String> blocks = new LinkedHashSet<>();
                walk(context.survey.flow(), blocks);
                List<Item> items = new ArrayList<>();
                for (String block : blocks) {
                    SurveyDefinition.Block found = context.blocks.get(block);
                    if (found != null) {
                        items.addAll(found.items());
                    }
                }
                ordered = List.copyOf(items);
            }
            return ordered;
        }

        private static void walk(List<FlowNode> flow, Set<String> blocks) {
            if (flow == null) {
                return;
            }
            for (FlowNode node : flow) {
                switch (node) {
                    case FlowBlock block -> blocks.add(block.block());
                    case FlowBranch branch -> {
                        walk(branch.then(), blocks);
                        walk(branch.otherwise(), blocks);
                    }
                    case FlowRandomizer randomizer -> randomizer.arms().forEach(arm -> walk(arm.flow(), blocks));
                    default -> {
                    }
                }
            }
        }

        @Override
        public boolean answerable(Item item) {
            return context.isAnswerable(item);
        }

        @Override
        public ScaleCatalog scales() {
            return context.options.scales();
        }

        @Override
        public void warning(String code, String message, String kind, String id, String field) {
            context.warning(code, message, Location.of(kind, id, field));
        }

        @Override
        public void error(String code, String message, String kind, String id, String field) {
            context.error(code, message, Location.of(kind, id, field));
        }
    }
}
