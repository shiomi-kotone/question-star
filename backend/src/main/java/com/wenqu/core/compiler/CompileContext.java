package com.wenqu.core.compiler;

import com.wenqu.core.pack.ScenarioPack;
import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.compiler.Diagnostic.Severity;
import com.wenqu.core.expr.Expr;
import com.wenqu.core.expr.ExprRange;
import com.wenqu.core.expr.ExprType;
import com.wenqu.core.expr.TypeChecker;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.SurveyDefinition;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 一次编译的全部中间结果，各条规则从这里读数据、往这里写诊断。 */
final class CompileContext implements TypeChecker.VarResolver {

    final SurveyDefinition survey;
    final CompileOptions options;
    /** 这份问卷所属的场景包（PKG-01），按 meta.kind 找，找不到时是调查包。 */
    final ScenarioPack pack;
    final Map<String, Symbol> symbols = new LinkedHashMap<>();
    final List<ExprSite> sites = new ArrayList<>();
    final Map<String, ExprSite> sitesByKey = new LinkedHashMap<>();
    final List<Diagnostic> diagnostics = new ArrayList<>();
    final ControlFlowGraph graph = new ControlFlowGraph();
    final Map<String, SurveyDefinition.Item> items = new LinkedHashMap<>();
    final Map<String, SurveyDefinition.Block> blocks = new LinkedHashMap<>();
    final Map<String, SurveyDefinition.Ending> endings = new LinkedHashMap<>();
    /** 被任意表达式引用过的变量，RES-03 用来判断题目是否参与了流程控制。 */
    final Set<String> referenced = new HashSet<>();
    /** 拓扑排序后的计算变量，靠前的不依赖靠后的。 */
    final List<SurveyDefinition.Variable> orderedVariables = new ArrayList<>();
    final List<CompileReport.ScaleUse> scaleUses = new ArrayList<>();
    /** 计算变量的取值范围，按依赖顺序第一次用到时才算。 */
    private Map<String, Optional<ExprRange.Bounds>> variableRanges;

    /** 名字的取值范围（PKG-06、CHK-10）：题目看题型给的范围，计算变量由表达式推出，隐藏字段和流程里赋值的名字不推断。 */
    final ExprRange.Resolver ranges = new ExprRange.Resolver() {
        @Override
        public Optional<ExprRange.Bounds> range(String name, String path) {
            Symbol symbol = symbols.get(name);
            if (symbol == null) {
                return Optional.empty();
            }
            return switch (symbol.kind()) {
                case QUESTION -> {
                    boolean matrix = symbol.shape() == QuestionType.Shape.MAP;
                    if (symbol.shape() == QuestionType.Shape.LIST || matrix != (path != null)) {
                        yield Optional.empty();
                    }
                    yield questionRange(symbol).map(ExprRange.Bounds::exact);
                }
                case VARIABLE -> variableRange(name);
                default -> Optional.empty();
            };
        }

        @Override
        public Optional<ExprRange.Cells> cells(String name) {
            Symbol symbol = symbols.get(name);
            if (symbol == null || symbol.kind() != Symbol.Kind.QUESTION || symbol.shape() != QuestionType.Shape.MAP) {
                return Optional.empty();
            }
            return questionRange(symbol).map(interval -> new ExprRange.Cells(ExprRange.Bounds.exact(interval), symbol.rows().size()));
        }
    };

    CompileContext(SurveyDefinition survey, CompileOptions options) {
        this.survey = survey;
        this.options = options;
        this.pack = options.packs().find(survey.meta().kind());
        for (SurveyDefinition.Block block : survey.blocks()) {
            blocks.putIfAbsent(block.id(), block);
            block.items().forEach(item -> items.putIfAbsent(item.id(), item));
        }
        survey.endings().forEach(ending -> endings.putIfAbsent(ending.id(), ending));
    }

    void report(String code, Severity severity, String message, Location location) {
        diagnostics.add(new Diagnostic(code, severity, message, location));
    }

    void error(String code, String message, Location location) {
        report(code, Severity.ERROR, message, location);
    }

    void warning(String code, String message, Location location) {
        report(code, Severity.WARNING, message, location);
    }

    void hint(String code, String message, Location location) {
        report(code, Severity.HINT, message, location);
    }

    boolean hasErrors() {
        return diagnostics.stream().anyMatch(Diagnostic::isError);
    }

    Optional<QuestionType> typeOf(SurveyDefinition.Item item) {
        return options.types().find(item.type());
    }

    boolean isAnswerable(SurveyDefinition.Item item) {
        return typeOf(item).map(QuestionType::answerable).orElse(false);
    }

    private Optional<ExprRange.Interval> questionRange(Symbol symbol) {
        SurveyDefinition.Item item = items.get(symbol.itemId());
        return item == null ? Optional.empty() : typeOf(item).flatMap(type -> type.valueRange(item.props()));
    }

    Optional<ExprRange.Bounds> variableRange(String name) {
        if (variableRanges == null) {
            variableRanges = new HashMap<>();
            for (SurveyDefinition.Variable variable : orderedVariables) {
                Expr expression = expression("variable:" + variable.name());
                Symbol symbol = symbols.get(variable.name());
                boolean numeric = symbol != null && symbol.kind() == Symbol.Kind.VARIABLE && symbol.type() == ExprType.NUMBER;
                variableRanges.put(variable.name(), numeric && expression != null ? ExprRange.of(expression, ranges) : Optional.empty());
            }
        }
        return variableRanges.getOrDefault(name, Optional.empty());
    }

    Expr expression(String key) {
        ExprSite site = sitesByKey.get(key);
        return site == null ? null : site.expression();
    }

    @Override
    public ExprType resolve(Expr.Var variable, List<TypeChecker.Problem> problems) {
        Symbol symbol = symbols.get(variable.name());
        if (symbol == null) {
            problems.add(new TypeChecker.Problem("CHK-03", "引用了不存在的变量 {" + variable.name() + "}", variable.span()));
            return ExprType.ANY;
        }
        if (variable.path() == null) {
            return symbol.type();
        }
        ExprType row = symbol.rows().get(variable.path());
        if (row == null) {
            String message = symbol.rows().isEmpty()
                    ? "“" + variable.name() + "”不是矩阵题，不能用点号访问"
                    : "矩阵“" + variable.name() + "”没有“" + variable.path() + "”这一行";
            problems.add(new TypeChecker.Problem("CHK-03", message, variable.span()));
            return ExprType.ANY;
        }
        return row;
    }
}
