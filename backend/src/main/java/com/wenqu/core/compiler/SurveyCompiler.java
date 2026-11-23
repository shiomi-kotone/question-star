package com.wenqu.core.compiler;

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
