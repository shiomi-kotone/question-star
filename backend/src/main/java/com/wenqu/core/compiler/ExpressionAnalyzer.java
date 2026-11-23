package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.compiler.ExprSite.Moment;
import com.wenqu.core.expr.Expr;
import com.wenqu.core.expr.ExprParser;
import com.wenqu.core.expr.ExprSyntaxException;
import com.wenqu.core.expr.ExprType;
import com.wenqu.core.expr.TypeChecker;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.FlowBranch;
import com.wenqu.core.survey.SurveyDefinition.FlowNode;
import com.wenqu.core.survey.SurveyDefinition.FlowRandomizer;
import com.wenqu.core.survey.SurveyDefinition.FlowSet;
import com.wenqu.core.survey.SurveyDefinition.HiddenField;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyDefinition.Jump;
import com.wenqu.core.survey.SurveyDefinition.Validation;
import com.wenqu.core.survey.SurveyDefinition.Variable;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 建符号表，解析每个表达式并做类型检查（CHK-02、CHK-03），再给计算变量排序（CHK-06）。 */
final class ExpressionAnalyzer {

    private final CompileContext context;

    ExpressionAnalyzer(CompileContext context) {
        this.context = context;
    }

    void run() {
        declareSymbols();
        checkAssignments(context.survey.flow());
        context.survey.variables().forEach(this::checkVariable);
        for (Block block : context.survey.blocks()) {
            checkBlock(block);
        }
        checkFlowConditions(context.survey.flow());
        orderVariables();
    }

    private void declareSymbols() {
        for (HiddenField field : context.survey.hiddenFields()) {
            ExprType type = field.defaultValue() instanceof Number ? ExprType.NUMBER
                    : field.defaultValue() instanceof Boolean ? ExprType.BOOLEAN : ExprType.STRING;
            declare(new Symbol(field.name(), Symbol.Kind.HIDDEN, type, null, QuestionType.Shape.SCALAR, Map.of(), Map.of(), field.defaultValue()));
        }
        for (Block block : context.survey.blocks()) {
            for (Item item : block.items()) {
                context.typeOf(item).filter(QuestionType::answerable).ifPresent(type -> {
                    if (item.code() != null) {
                        declare(new Symbol(item.code(), Symbol.Kind.QUESTION, type.valueType(item.props()), item.id(), type.shape(),
                                type.rows(item.props()), type.scores(item.props()), null));
                    }
                });
            }
        }
        for (Variable variable : context.survey.variables()) {
            declare(new Symbol(variable.name(), Symbol.Kind.VARIABLE, declaredType(variable.type()), null, QuestionType.Shape.SCALAR, Map.of(), Map.of(), null));
        }
        declareFlowNames(context.survey.flow());
    }

    private void declare(Symbol symbol) {
        context.symbols.putIfAbsent(symbol.name(), symbol);
    }

    private static ExprType declaredType(String type) {
        return switch (type) {
            case "number" -> ExprType.NUMBER;
            case "boolean" -> ExprType.BOOLEAN;
            default -> ExprType.STRING;
        };
    }

    private void declareFlowNames(List<FlowNode> flow) {
        for (FlowNode node : flow) {
            switch (node) {
                case FlowBranch branch -> {
                    declareFlowNames(branch.then());
                    if (branch.otherwise() != null) {
                        declareFlowNames(branch.otherwise());
                    }
                }
                case FlowRandomizer randomizer -> {
                    if (randomizer.saveAs() != null) {
                        declareAssigned(randomizer.saveAs(), ExprType.STRING, Location.of("flow", randomizer.id(), "saveAs"));
                    }
                    randomizer.arms().forEach(arm -> declareFlowNames(arm.flow()));
                }
                case FlowSet set -> declareAssigned(set.name(), ExprType.ANY, Location.of("flow", set.id(), "name"));
                default -> {
                }
            }
        }
    }

    private void declareAssigned(String name, ExprType type, Location location) {
        Symbol existing = context.symbols.get(name);
        if (existing != null && existing.kind() != Symbol.Kind.ASSIGNED) {
            context.error("CHK-03", "变量名“" + name + "”已经被题目或计算变量使用，不能再赋值", location);
            return;
        }
        declare(new Symbol(name, Symbol.Kind.ASSIGNED, type, null, QuestionType.Shape.SCALAR, Map.of(), Map.of(), null));
    }

    /** 赋值的类型由右边的表达式决定，所以要比其他表达式先检查。 */
    private void checkAssignments(List<FlowNode> flow) {
        for (FlowNode node : flow) {
            switch (node) {
                case FlowSet set -> {
                    ExprType type = analyze("set:" + set.id() + ":value", set.value(), Location.of("flow", set.id(), "value"), "set:" + set.id(), Moment.BEFORE, false);
                    refineAssigned(set, type);
                }
                case FlowBranch branch -> {
                    checkAssignments(branch.then());
                    if (branch.otherwise() != null) {
                        checkAssignments(branch.otherwise());
                    }
                }
                case FlowRandomizer randomizer -> randomizer.arms().forEach(arm -> checkAssignments(arm.flow()));
                default -> {
                }
            }
        }
    }

    private void refineAssigned(FlowSet set, ExprType type) {
        Symbol symbol = context.symbols.get(set.name());
        if (symbol == null || symbol.kind() != Symbol.Kind.ASSIGNED || type.isFlexible()) {
            return;
        }
        if (symbol.type().isFlexible()) {
            context.symbols.put(set.name(), symbol.withType(type));
        } else if (symbol.type().kind() != type.kind()) {
            context.error("CHK-02", "变量“" + set.name() + "”被赋予了不同类型的值：" + symbol.type().label() + "和" + type.label(), Location.of("flow", set.id(), "value"));
        }
    }

    private void checkVariable(Variable variable) {
        Location location = Location.of("variable", variable.name(), "expr");
        ExprType type = analyze("variable:" + variable.name(), variable.expr(), location, null, Moment.NONE, false);
        if (!type.isFlexible() && type.kind() != declaredType(variable.type()).kind()) {
            context.error("CHK-02", "计算变量声明为" + declaredType(variable.type()).label() + "，表达式的结果却是" + type.label(), location);
        }
    }

    private void checkBlock(Block block) {
        if (block.visibleIf() != null) {
            analyzeCondition("block:" + block.id() + ":visibleIf", block.visibleIf(), Location.of("block", block.id(), "visibleIf"), "block:" + block.id(), Moment.BEFORE);
        }
        block.items().forEach(this::checkItem);
    }

    private void checkItem(Item item) {
        String node = "item:" + item.id();
        itemCondition(item, "visibleIf", item.visibleIf(), node);
        itemCondition(item, "enableIf", item.enableIf(), node);
        itemCondition(item, "requiredIf", item.requiredIf(), node);
        for (int i = 0; i < item.validations().size(); i++) {
            Validation validation = item.validations().get(i);
            analyzeCondition("item:" + item.id() + ":validation:" + i, validation.expr(), Location.of("item", item.id(), "validations[" + i + "]"), node, Moment.AFTER);
        }
        for (int i = 0; i < item.jumps().size(); i++) {
            Jump jump = item.jumps().get(i);
            analyzeCondition("item:" + item.id() + ":jump:" + i, jump.when(), Location.of("item", item.id(), "jumps[" + i + "]"), node, Moment.AFTER);
        }
        checkPipes(item, node);
        if (item.props().get("choices") instanceof List<?> choices) {
            for (Object element : choices) {
                if (element instanceof Map<?, ?> choice && choice.get("visibleIf") instanceof String condition) {
                    String value = String.valueOf(choice.get("value"));
                    analyzeCondition("item:" + item.id() + ":choice:" + value, condition, Location.of("item", item.id(), "choices." + value), node, Moment.BEFORE);
                }
            }
        }
    }

    /** 答案引用（LOG-11）：题干、说明、选项文字里的 {变量名}，{{ }} 是字面的大括号。和表达式同样的语法，在显示本题时求值。 */
    static final Pattern PIPE = Pattern.compile("(?<!\\{)\\{([\\p{L}_][\\p{L}\\p{N}_]*)(?:\\.([\\p{L}\\p{N}_]+))?\\}(?!\\})");

    private void checkPipes(Item item, String node) {
        List<String[]> texts = new ArrayList<>();
        texts.add(new String[] {"title", item.title()});
        texts.add(new String[] {"description", item.description()});
        // 选项、矩阵的行和列、多项填空的各个空都是给填写者看的文字，和填写端 pipeItem 处理的字段一致（外审第 19 条）。
        for (String key : List.of("choices", "rows", "columns")) {
            if (item.props().get(key) instanceof List<?> options) {
                for (Object element : options) {
                    if (element instanceof Map<?, ?> option && option.get("label") instanceof String label) {
                        texts.add(new String[] {key + "." + option.get("value"), label});
                    }
                }
            }
        }
        int index = 0;
        for (String[] entry : texts) {
            if (entry[1] == null || !entry[1].contains("{")) {
                continue;
            }
            Location location = Location.of("item", item.id(), entry[0]);
            Matcher matcher = PIPE.matcher(entry[1]);
            while (matcher.find()) {
                String name = matcher.group(1);
                Symbol symbol = context.symbols.get(name);
                if (symbol == null) {
                    context.error("LOG-11", "题目文字里引用了不存在的题目“" + name + "”。要写字面的大括号，请写成 {{ }}", location);
                } else if (symbol.kind() != Symbol.Kind.QUESTION) {
                    context.error("LOG-11", "题目文字里只能引用题目的答案，“" + name + "”是" + (symbol.kind() == Symbol.Kind.VARIABLE ? "计算变量" : "隐藏字段或流程里设的值"), location);
                } else if (name.equals(item.code())) {
                    context.error("LOG-11", "题目文字不能引用本题自己的答案", location);
                } else {
                    analyze("item:" + item.id() + ":pipe:" + index++, matcher.group(), location, node, Moment.BEFORE, false);
                }
            }
        }
    }

    private void itemCondition(Item item, String field, String source, String node) {
        if (source != null) {
            analyzeCondition("item:" + item.id() + ":" + field, source, Location.of("item", item.id(), field), node, Moment.BEFORE);
        }
    }

    private void checkFlowConditions(List<FlowNode> flow) {
        for (FlowNode node : flow) {
            switch (node) {
                case FlowBranch branch -> {
                    analyzeCondition("branch:" + branch.id() + ":when", branch.when(), Location.of("flow", branch.id(), "when"), "branch:" + branch.id(), Moment.BEFORE);
                    checkFlowConditions(branch.then());
                    if (branch.otherwise() != null) {
                        checkFlowConditions(branch.otherwise());
                    }
                }
                case FlowRandomizer randomizer -> randomizer.arms().forEach(arm -> checkFlowConditions(arm.flow()));
                default -> {
                }
            }
        }
    }

    private void analyzeCondition(String key, String source, Location location, String nodeId, Moment moment) {
        ExprType type = analyze(key, source, location, nodeId, moment, true);
        if (!type.accepts(ExprType.Kind.BOOLEAN)) {
            context.error("CHK-02", "这里需要一个条件，现在的结果是" + type.label(), location);
        }
    }

    private ExprType analyze(String key, String source, Location location, String nodeId, Moment moment, boolean condition) {
        Expr expression;
        try {
            expression = ExprParser.parse(source);
        } catch (ExprSyntaxException e) {
            context.error("CHK-02", e.getMessage(), at(location, e.span()));
            return ExprType.ANY;
        }
        TypeChecker.Result result = TypeChecker.check(expression, context);
        result.problems().forEach(problem -> context.error(problem.code(), problem.message(), at(location, problem.span())));
        collectReferences(expression, context.referenced);
        if (!result.problems().isEmpty()) {
            // 有错的表达式不进入后续分析，否则常量折叠可能算到不存在的函数上。
            return result.type();
        }
        ExprSite site = new ExprSite(key, source, expression, location, nodeId, moment, condition);
        context.sites.add(site);
        context.sitesByKey.put(key, site);
        return result.type();
    }

    private static Location at(Location location, Expr.Span span) {
        return new Location(location.kind(), location.id(), location.field(), span.start(), span.length());
    }

    static void collectReferences(Expr expression, Set<String> into) {
        switch (expression) {
            case Expr.Var variable -> into.add(variable.name());
            case Expr.ListOf list -> list.items().forEach(item -> collectReferences(item, into));
            case Expr.Op operation -> operation.args().forEach(argument -> collectReferences(argument, into));
            case Expr.Lit ignored -> {
            }
        }
    }

    /** Kahn 拓扑排序。排不完说明计算变量之间互相引用。 */
    private void orderVariables() {
        Map<String, Variable> byName = new HashMap<>();
        context.survey.variables().forEach(variable -> byName.put(variable.name(), variable));
        Map<String, Set<String>> dependencies = new HashMap<>();
        for (Variable variable : context.survey.variables()) {
            Set<String> names = new HashSet<>();
            Expr expression = context.expression("variable:" + variable.name());
            if (expression != null) {
                collectReferences(expression, names);
            }
            names.retainAll(byName.keySet());
            dependencies.put(variable.name(), names);
        }
        List<Variable> remaining = new ArrayList<>(context.survey.variables());
        Set<String> placed = new HashSet<>();
        boolean progress = true;
        while (!remaining.isEmpty() && progress) {
            progress = false;
            for (Variable variable : List.copyOf(remaining)) {
                if (placed.containsAll(dependencies.get(variable.name()))) {
                    context.orderedVariables.add(variable);
                    placed.add(variable.name());
                    remaining.remove(variable);
                    progress = true;
                }
            }
        }
        for (Variable variable : remaining) {
            context.error("CHK-06", "计算变量“" + variable.name() + "”和其他变量互相引用，无法计算", Location.of("variable", variable.name(), "expr"));
        }
    }
}
