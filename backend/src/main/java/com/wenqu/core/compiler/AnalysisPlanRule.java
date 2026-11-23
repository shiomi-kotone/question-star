package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.pack.ScenarioPack;
import com.wenqu.core.plan.AnalysisPlan;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * RES-06：研究问题下的计划分析要能执行。变量不存在、类型不对（比如拿文本题做交叉分析）时警告，
 * 不阻止发布：计划写错了，报告里这项分析会显示原因，其他内容照常。只对声明了研究问题对照的场景包检查。
 */
final class AnalysisPlanRule implements CheckRule {

    @Override
    public void check(CompileContext context) {
        if (!context.pack.has(ScenarioPack.RESEARCH_QUESTIONS)) {
            return;
        }
        List<AnalysisPlan.Planned> planned = AnalysisPlan.of(context.survey);
        if (planned.isEmpty()) {
            return;
        }
        List<ScaleDefinition> scales = usedScales(context);
        Set<String> seen = new LinkedHashSet<>();
        for (AnalysisPlan.Planned entry : planned) {
            String where = "研究问题的计划分析“" + AnalysisPlan.describe(context.survey, scales, entry.analysis()) + "”";
            for (String problem : AnalysisPlan.problems(context.survey, scales, entry.analysis())) {
                context.warning("RES-06", where + "：" + problem, Location.of("rq", entry.rq(), "analyses"));
            }
            if (!seen.add(entry.rq() + "|" + entry.key())) {
                context.warning("RES-06", where + "在同一个研究问题下写了两次", Location.of("rq", entry.rq(), "analyses"));
            }
        }
    }

    private static List<ScaleDefinition> usedScales(CompileContext context) {
        List<ScaleDefinition> scales = new ArrayList<>();
        Set<String> found = new LinkedHashSet<>();
        for (Item item : context.items.values()) {
            SurveyDefinition.Origin origin = item.origin();
            if (origin != null && origin.isScale() && found.add(origin.scaleId() + "@" + origin.scaleVersion())) {
                context.options.scales().find(origin.scaleId(), origin.scaleVersion()).ifPresent(scales::add);
            }
        }
        return scales;
    }
}
