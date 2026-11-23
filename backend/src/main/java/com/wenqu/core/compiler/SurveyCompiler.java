package com.wenqu.core.compiler;

import com.wenqu.core.expr.Expr;
import com.wenqu.core.expr.ExprParser;
import com.wenqu.core.expr.ExprSyntaxException;
import com.wenqu.core.expr.ExprType;
import com.wenqu.core.expr.TypeChecker;
import com.wenqu.core.survey.SurveyDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 问卷编译器：结构检查 → 表达式分析 → 控制流图 → 规则检查 → 路径分析 → 编译产物。 */
public final class SurveyCompiler {

    /** report 总是有值；compiled 只有在没有错误时才有值。 */
    public record Result(CompileReport report, Map<String, Object> compiled) {
    }

    private static final List<CheckRule> RULES = List.of(
            new ReachabilityRule(),
            new CycleRule(),
            new TerminationRule(),
            new DataflowRule(),
            new ConstantConditionRule(),
            new AnonymityRule(),
            new ResearchQuestionRule(),
            new AnalysisPlanRule(),
            new WordingRule(),
            new ProvenanceRule(),
            new RandomizationRule(),
            new ScaleIntegrityRule(),
            new AppearanceRule(),
            new ResultSettingsRule(),
            new EchoSettingsRule(),
            // 最后跑场景包自己的规则（PKG-01）。
            new PackRuleRunner());

    private static List<CompileReport.VariableRange> ranges(CompileContext context) {
        List<CompileReport.VariableRange> ranges = new ArrayList<>();
        for (SurveyDefinition.Variable variable : context.orderedVariables) {
            context.variableRange(variable.name()).ifPresent(bounds -> ranges.add(new CompileReport.VariableRange(variable.name(),
                    variable.label() == null || variable.label().isBlank() ? variable.name() : variable.label(), bounds.full().min(), bounds.full().max())));
        }
        return List.copyOf(ranges);
    }

    /**
     * 在一份问卷的变量表上检查一个外部条件（配额 DST-10 用）：语法、变量是否存在、类型是否对得上，结果要是真假值。
     * 和问卷里的显示条件用同一套类型规则。返回问题的说明，空列表表示可以用。
     */
    public static List<String> checkCondition(SurveyDefinition survey, CompileOptions options, String source) {
        Expr expression;
        try {
            expression = ExprParser.parse(source);
        } catch (ExprSyntaxException e) {
            return List.of(e.getMessage());
        }
        CompileContext context = new CompileContext(survey, options);
        new StructureChecker(context).run();
        new ExpressionAnalyzer(context).run();
        TypeChecker.Result result = TypeChecker.check(expression, context);
        if (!result.problems().isEmpty()) {
            return result.problems().stream().map(TypeChecker.Problem::message).toList();
        }
        if (!result.type().accepts(ExprType.Kind.BOOLEAN)) {
            return List.of("条件的结果要是“是”或“否”，现在的结果是" + result.type().label() + "，比如写成 {性别} = \"女\"");
        }
        return List.of();
    }

    public Result compile(SurveyDefinition survey, CompileOptions options) {
        CompileContext context = new CompileContext(survey, options);
        new StructureChecker(context).run();
        if (context.hasErrors()) {
            return new Result(new CompileReport(List.copyOf(context.diagnostics), List.of(), false, List.of(), List.of()), null);
        }
        new ExpressionAnalyzer(context).run();
        new GraphBuilder(context).run();
        RULES.forEach(rule -> rule.check(context));
        PathAnalyzer.Result paths = new PathAnalyzer(context).run();
        CompileReport report = new CompileReport(List.copyOf(context.diagnostics), paths.paths(), paths.truncated(), List.copyOf(context.scaleUses), ranges(context));
        return new Result(report, report.canPublish() ? new CompiledWriter(context).write() : null);
    }
}
