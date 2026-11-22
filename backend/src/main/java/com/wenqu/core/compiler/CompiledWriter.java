package com.wenqu.core.compiler;

import com.wenqu.core.compiler.CfgNode.ArmTarget;
import com.wenqu.core.expr.Expr;
import com.wenqu.core.expr.ExprTree;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyDefinition.Jump;
import com.wenqu.core.survey.SurveyDefinition.Validation;
import com.wenqu.core.survey.SurveyDefinition.Variable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 生成编译产物，存进 survey_version.compiled。
 * 后端的 SurveyWalker 和前端的 walk.ts 执行的都是这份结构，这是“同一份逻辑”的保证（CHK-09）。
 */
final class CompiledWriter {

    static final int ENGINE_VERSION = 1;

    private final CompileContext context;

    CompiledWriter(CompileContext context) {
        this.context = context;
    }

    Map<String, Object> write() {
        Map<String, Object> compiled = new LinkedHashMap<>();
        compiled.put("engine", ENGINE_VERSION);
        compiled.put("entry", context.graph.entry());
        Map<String, Object> nodes = new LinkedHashMap<>();
        context.graph.nodes().forEach(node -> nodes.put(node.id, node(node)));
        compiled.put("nodes", nodes);
        Map<String, Object> symbols = new LinkedHashMap<>();
        context.symbols.values().forEach(symbol -> symbols.put(symbol.name(), symbol(symbol)));
        compiled.put("symbols", symbols);
        compiled.put("variables", variables());
        Map<String, Object> items = new LinkedHashMap<>();
        Map<String, Object> blocks = new LinkedHashMap<>();
        for (Block block : context.survey.blocks()) {
            blocks.put(block.id(), block(block));
            block.items().forEach(item -> items.put(item.id(), item(item, block)));
        }
        compiled.put("items", items);
        compiled.put("blocks", blocks);
        return compiled;
    }

    private Map<String, Object> node(CfgNode node) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("kind", node.kind.name().toLowerCase());
        switch (node.kind) {
            case BLOCK -> {
                tree.put("block", node.block.id());
                tree.put("next", node.next);
                tree.put("skip", node.skip);
            }
            case ITEM -> {
                tree.put("item", node.item.id());
                tree.put("next", node.next);
                List<Map<String, Object>> jumps = new ArrayList<>();
                for (int i = 0; i < node.item.jumps().size(); i++) {
                    Jump jump = node.item.jumps().get(i);
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("when", tree(context.expression("item:" + node.item.id() + ":jump:" + i)));
                    entry.put("to", jump.to().kind() + ":" + jump.to().id());
                    jumps.add(entry);
                }
                if (!jumps.isEmpty()) {
                    tree.put("jumps", jumps);
                }
            }
            case BRANCH -> {
                tree.put("id", node.branch.id());
                tree.put("when", tree(context.expression("branch:" + node.branch.id() + ":when")));
                tree.put("then", node.thenTo);
                tree.put("else", node.elseTo);
            }
            case RANDOMIZER -> randomizer(node, tree);
            case ARM_END -> tree.put("next", node.next);
            case SET -> {
                tree.put("name", node.set.name());
                tree.put("value", tree(context.expression("set:" + node.set.id() + ":value")));
                tree.put("next", node.next);
            }
            case END -> tree.put("ending", node.ending.id());
        }
        return tree;
    }

    private void randomizer(CfgNode node, Map<String, Object> tree) {
        tree.put("id", node.randomizer.id());
        tree.put("mode", node.randomizer.mode());
        tree.put("balance", node.randomizer.balance());
        if (node.randomizer.saveAs() != null) {
            tree.put("saveAs", node.randomizer.saveAs());
        }
        List<Map<String, Object>> arms = new ArrayList<>();
        for (ArmTarget target : node.arms) {
            Map<String, Object> arm = new LinkedHashMap<>();
            arm.put("value", target.arm().value());
            arm.put("label", target.arm().label());
            if (target.arm().weight() != null) {
                arm.put("weight", target.arm().weight());
            }
            arm.put("to", target.entry());
            if (target.end() != null) {
                arm.put("end", target.end());
            }
            arms.add(arm);
        }
        tree.put("arms", arms);
        tree.put("next", node.next);
    }

    private static Map<String, Object> symbol(Symbol symbol) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("kind", symbol.kind().wire);
        tree.put("shape", shape(symbol.shape()));
        if (symbol.itemId() != null) {
            tree.put("item", symbol.itemId());
        }
        if (!symbol.scores().isEmpty()) {
            tree.put("scores", symbol.scores());
        }
        if (symbol.defaultValue() != null) {
            tree.put("default", symbol.defaultValue());
        }
        return tree;
    }

    private static String shape(QuestionType.Shape shape) {
        return shape.name().toLowerCase();
    }

    private List<Map<String, Object>> variables() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Variable variable : context.orderedVariables) {
            Map<String, Object> tree = new LinkedHashMap<>();
            tree.put("name", variable.name());
            tree.put("expr", tree(context.expression("variable:" + variable.name())));
            list.add(tree);
        }
        return list;
    }

    private Map<String, Object> block(Block block) {
        Map<String, Object> tree = new LinkedHashMap<>();
        Expr visible = context.expression("block:" + block.id() + ":visibleIf");
        if (visible != null) {
            tree.put("visibleIf", tree(visible));
        }
        return tree;
    }

    private Map<String, Object> item(Item item, Block block) {
        Map<String, Object> tree = new LinkedHashMap<>();
        if (item.code() != null) {
            tree.put("code", item.code());
        }
        tree.put("block", block.id());
        tree.put("answerable", context.isAnswerable(item));
        tree.put("required", item.required());
        putCondition(tree, item, "visibleIf");
        putCondition(tree, item, "enableIf");
        putCondition(tree, item, "requiredIf");
        if (!item.validations().isEmpty()) {
            List<Map<String, Object>> validations = new ArrayList<>();
            for (int i = 0; i < item.validations().size(); i++) {
                Validation validation = item.validations().get(i);
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("expr", tree(context.expression("item:" + item.id() + ":validation:" + i)));
                entry.put("message", validation.message());
                validations.add(entry);
            }
            tree.put("validations", validations);
        }
        Map<String, Object> choices = choiceConditions(item);
        if (!choices.isEmpty()) {
            tree.put("choices", choices);
        }
        return tree;
    }

    private void putCondition(Map<String, Object> tree, Item item, String field) {
        Expr expression = context.expression("item:" + item.id() + ":" + field);
        if (expression != null) {
            tree.put(field, tree(expression));
        }
    }

    private Map<String, Object> choiceConditions(Item item) {
        Map<String, Object> choices = new LinkedHashMap<>();
        if (item.props().get("choices") instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof Map<?, ?> choice && choice.get("visibleIf") != null) {
                    String value = String.valueOf(choice.get("value"));
                    choices.put(value, tree(context.expression("item:" + item.id() + ":choice:" + value)));
                }
            }
        }
        return choices;
    }

    private static Map<String, Object> tree(Expr expression) {
        return ExprTree.toTree(expression);
    }
}
