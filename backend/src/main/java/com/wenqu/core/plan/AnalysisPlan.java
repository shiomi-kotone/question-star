package com.wenqu.core.plan;

import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.stats.ComparisonVariables;
import com.wenqu.core.stats.ComparisonVariables.Variable;
import com.wenqu.core.stats.Correlation;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyDefinition.PlannedAnalysis;
import com.wenqu.core.survey.SurveyDefinition.ResearchQuestion;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;

/**
 * 可执行的分析计划（RES-06）：研究问题下预先写明用什么方法分析哪些变量，报告按计划自动执行，并说明计划是什么时候写下的。
 *
 * <pre>
 * 三种分析  crosstab    交叉分析，row、column 是单值分类变量（单选、下拉、是否、李克特、星级、NPS、隐藏字段、随机分组）
 *           compare     组间比较，group 是分组变量，outcome 是数值结果（同 ANA-06）
 *           correlation 相关分析，variables 是 2～12 个数值结果，method 是 auto、pearson、spearman（同 ANA-13）
 * 同一项    按类型和变量认，不看挂在哪个研究问题下：从一个研究问题挪到另一个，仍是同一项分析
 * 何时写下  从目标版本往前找，连续包含这项分析的最早一个发布版本就是“写下的版本”；
 *           那个版本发布前已经有有效答卷，就不算预先计划（研究者可能看过数据），报告照实标出
 * </pre>
 * 预先写下分析方法，是为了避免看到数据后才挑结果显著的分析（HARKing）。这里只做标记，不阻止研究者改计划。
 */
public final class AnalysisPlan {

    public static final String CROSSTAB = "crosstab";
    public static final String COMPARE = "compare";
    public static final String CORRELATION = "correlation";
    private static final Set<String> CATEGORICAL_TYPES = Set.of("single_choice", "dropdown", "yes_no", "likert", "rating", "nps");

    private AnalysisPlan() {
    }

    /** 挂在某个研究问题下的一项计划分析。 */
    public record Planned(String rq, PlannedAnalysis analysis) {
        public String key() {
            return AnalysisPlan.key(analysis);
        }
    }

    /** 一个发布版本里有哪些计划分析（用 key 表示），publishedAt 是发布时间。 */
    public record VersionPlans(int number, LocalDateTime publishedAt, Set<String> keys) {}

    /** declaredIn 是写下这项分析的版本号，responsesBefore 是那个版本发布前已有的有效答卷数。 */
    public record Origin(int declaredIn, long responsesBefore) {
        public boolean preregistered() {
            return responsesBefore == 0;
        }
    }

    /** 全部研究问题下的计划分析，按研究问题和书写顺序。 */
    public static List<Planned> of(SurveyDefinition survey) {
        List<Planned> planned = new ArrayList<>();
        for (ResearchQuestion question : survey.researchQuestions()) {
            for (PlannedAnalysis analysis : question.analyses() == null ? List.<PlannedAnalysis>of() : question.analyses()) {
                planned.add(new Planned(question.id(), analysis));
            }
        }
        return planned;
    }

    /** 同一项分析的标识。相关分析的变量顺序和方法都算在内。 */
    public static String key(PlannedAnalysis analysis) {
        return switch (String.valueOf(analysis.type())) {
            case CROSSTAB -> "crosstab:" + analysis.row() + ":" + analysis.column();
            case COMPARE -> "compare:" + analysis.group() + ":" + analysis.outcome();
            case CORRELATION -> "correlation:" + String.join(",", variables(analysis)) + "|" + method(analysis);
            default -> "unknown:" + analysis.type();
        };
    }

    /** 分析结果和 AI 解读证据里的编号，同分析页（交叉 crosstab:行:列，组间 compare:分组:结果，相关 correlation:变量1,变量2,…）。 */
    public static String resultId(PlannedAnalysis analysis) {
        return CORRELATION.equals(analysis.type()) ? "correlation:" + String.join(",", variables(analysis)) : key(analysis);
    }

    public static String method(PlannedAnalysis analysis) {
        return analysis.method() == null || analysis.method().isBlank() ? "auto" : analysis.method();
    }

    private static List<String> variables(PlannedAnalysis analysis) {
        return analysis.variables() == null ? List.of() : analysis.variables();
    }

    /** 交叉分析可用的单值分类变量：题目（不含知情同意题和注意力题）、隐藏字段、随机分组。 */
    public static List<Variable> categoricals(SurveyDefinition survey) {
        List<Variable> variables = new ArrayList<>();
        ComparisonVariables.randomGroups(survey).keySet().forEach(code -> variables.add(new Variable(code, code, ComparisonVariables.RANDOM)));
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if (item.code() != null && CATEGORICAL_TYPES.contains(item.type()) && !item.hasTag("attention-check")) {
                    variables.add(new Variable(item.code(), item.title() == null || item.title().isBlank() ? item.code() : item.title(), ComparisonVariables.ITEM));
                }
            }
        }
        survey.hiddenFields().forEach(field -> variables.add(new Variable(field.name(), field.name(), ComparisonVariables.HIDDEN)));
        return variables;
    }

    /** 这项计划分析有什么问题，没有问题时为空。变量的规则和分析页相同。 */
    public static List<String> problems(SurveyDefinition survey, List<ScaleDefinition> scales, PlannedAnalysis analysis) {
        List<String> problems = new ArrayList<>();
        switch (String.valueOf(analysis.type())) {
            case CROSSTAB -> {
                List<String> codes = categoricals(survey).stream().map(Variable::code).toList();
                for (String code : new String[] {analysis.row(), analysis.column()}) {
                    if (code == null || code.isBlank()) {
                        problems.add("交叉分析要选行和列两个变量");
                        return problems;
                    }
                    if (!codes.contains(code)) {
                        problems.add("“" + code + "”不是单值分类变量，不能做交叉分析");
                    }
                }
                if (analysis.row().equals(analysis.column())) {
                    problems.add("交叉分析的行和列不能是同一个变量");
                }
            }
            case COMPARE -> {
                try {
                    ComparisonVariables.spec(survey, scales, analysis.group(), analysis.outcome());
                } catch (ComparisonVariables.InvalidVariable e) {
                    problems.add(e.getMessage());
                }
            }
            case CORRELATION -> {
                try {
                    Correlation.prepare(survey, scales, variables(analysis), analysis.method());
                } catch (Correlation.InvalidRequest e) {
                    problems.add(e.getMessage());
                }
            }
            default -> problems.add("不认识的分析类型“" + analysis.type() + "”，只能是交叉分析、组间比较或相关分析");
        }
        return problems;
    }

    /** 给人看的一句话，例如“交叉分析：年级 × 依赖度”。变量名找不到名称时照写变量名。 */
    public static String describe(SurveyDefinition survey, List<ScaleDefinition> scales, PlannedAnalysis analysis) {
        Map<String, String> labels = new LinkedHashMap<>();
        categoricals(survey).forEach(variable -> labels.putIfAbsent(variable.code(), variable.label()));
        ComparisonVariables.groups(survey).forEach(variable -> labels.putIfAbsent(variable.code(), variable.label()));
        ComparisonVariables.outcomes(survey, scales).forEach(variable -> labels.putIfAbsent(variable.code(), variable.label()));
        return switch (String.valueOf(analysis.type())) {
            case CROSSTAB -> "交叉分析：" + label(labels, analysis.row()) + " × " + label(labels, analysis.column());
            case COMPARE -> "组间比较：按" + label(labels, analysis.group()) + "比较" + label(labels, analysis.outcome());
            case CORRELATION -> "相关分析：" + String.join("、", variables(analysis).stream().map(code -> label(labels, code)).toList());
            default -> "未知分析";
        };
    }

    private static String label(Map<String, String> labels, String code) {
        return code == null ? "（未选）" : labels.getOrDefault(code, code);
    }

    /**
     * 目标版本（versions 的最后一项，按版本号升序）里每项计划分析是在哪个版本写下的。
     * responsesBefore 给出某个版本发布前已有的有效答卷数。
     */
    public static Map<String, Origin> origins(List<VersionPlans> versions, ToLongFunction<VersionPlans> responsesBefore) {
        Map<String, Origin> origins = new LinkedHashMap<>();
        if (versions.isEmpty()) {
            return origins;
        }
        VersionPlans target = versions.get(versions.size() - 1);
        for (String key : target.keys()) {
            int first = versions.size() - 1;
            while (first > 0 && versions.get(first - 1).keys().contains(key)) {
                first--;
            }
            VersionPlans declared = versions.get(first);
            origins.put(key, new Origin(declared.number(), responsesBefore.applyAsLong(declared)));
        }
        return origins;
    }
}
