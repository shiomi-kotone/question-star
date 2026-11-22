package com.wenqu.core.template;

import com.wenqu.core.compiler.CompileReport;
import com.wenqu.core.compiler.Diagnostic;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.FlowNode;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 模板卡片上的信息（MGT-13）：题数、预计用时、用了哪些量表、有哪些研究设计。全部由定义和编译报告算出，不靠人写，
 * 所以“约 5 分钟”“含 SUS 原题”这些话和模板内容一定对得上。
 */
public final class TemplateFacts {

    private static final QuestionTypes TYPES = QuestionTypes.builtIn();

    private TemplateFacts() {
    }

    /**
     * minMinutes、maxMinutes 来自编译器的路径耗时估算，算不出时为 null；scales 是“名称（完整/已降级）”；
     * features 是一组短标签；errors、warnings 是编译诊断的数量。
     */
    public record Facts(int blocks, int questions, Integer minMinutes, Integer maxMinutes, List<String> scales, List<String> features,
                        int errors, int warnings) {}

    public static Facts of(SurveyDefinition survey, CompileReport report) {
        int questions = 0;
        boolean consent = false;
        boolean interview = false;
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if (TYPES.find(item.type()).map(QuestionType::answerable).orElse(false)) {
                    questions++;
                }
                consent |= "consent".equals(item.type());
                interview |= "ai.interview".equals(item.type());
            }
        }
        Integer min = null;
        Integer max = null;
        if (!report.paths().isEmpty()) {
            int fastest = report.paths().stream().mapToInt(CompileReport.PathSummary::minSeconds).min().orElse(0);
            int slowest = report.paths().stream().mapToInt(CompileReport.PathSummary::maxSeconds).max().orElse(0);
            min = Math.max(1, (int) Math.ceil(fastest / 60.0));
            max = Math.max(min, (int) Math.ceil(slowest / 60.0));
        }
        List<String> scales = report.scales().stream()
                .map(use -> use.name() + ("intact".equals(use.status()) ? "" : "（已降级为参照框架）"))
                .toList();
        Set<String> features = new LinkedHashSet<>();
        if (consent) {
            features.add("知情同意");
        }
        if (randomized(survey.flow())) {
            features.add("随机分组");
        }
        if (!survey.researchQuestions().isEmpty()) {
            features.add("研究问题 " + survey.researchQuestions().size() + " 个");
        }
        if (!survey.variables().isEmpty()) {
            features.add("计算变量 " + survey.variables().size() + " 个");
        }
        if (interview) {
            features.add("AI 访谈题");
        }
        if (survey.settings().result() != null) {
            features.add("结果页");
        }
        if (survey.settings().echo() != null) {
            features.add("回声");
        }
        int errors = (int) report.diagnostics().stream().filter(Diagnostic::isError).count();
        int warnings = (int) report.diagnostics().stream().filter(diagnostic -> diagnostic.severity() == Diagnostic.Severity.WARNING).count();
        return new Facts(survey.blocks().size(), questions, min, max, scales, List.copyOf(new ArrayList<>(features)), errors, warnings);
    }

    private static boolean randomized(List<FlowNode> flow) {
        for (FlowNode node : flow) {
            switch (node) {
                case SurveyDefinition.FlowRandomizer randomizer -> {
                    if ("assign".equals(randomizer.mode())) {
                        return true;
                    }
                    for (SurveyDefinition.Arm arm : randomizer.arms()) {
                        if (randomized(arm.flow())) {
                            return true;
                        }
                    }
                }
                case SurveyDefinition.FlowBranch branch -> {
                    if (randomized(branch.then()) || (branch.otherwise() != null && randomized(branch.otherwise()))) {
                        return true;
                    }
                }
                default -> {
                }
            }
        }
        return false;
    }
}
