package com.wenqu.core.compiler;

import com.wenqu.core.pack.ScenarioPack;
import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyDefinition.ResearchQuestion;
import java.util.HashSet;
import java.util.Set;

/** RES-03：研究问卷里的每道题都应该回答某个研究问题，每个研究问题也都应该有题。只对声明了研究问题对照的场景包检查（PKG-01）。 */
final class ResearchQuestionRule implements CheckRule {

    @Override
    public void check(CompileContext context) {
        if (!context.pack.has(ScenarioPack.RESEARCH_QUESTIONS)) {
            return;
        }
        Set<String> covered = new HashSet<>();
        for (Item item : context.items.values()) {
            covered.addAll(item.rq());
            if (isOrphan(context, item)) {
                context.warning("RES-03", "这道题没有挂靠任何研究问题。如果它回答不了研究问题，可以考虑删掉", Location.of("item", item.id(), "rq"));
            }
        }
        for (ResearchQuestion question : context.survey.researchQuestions()) {
            if (!covered.contains(question.id())) {
                context.warning("RES-03", "研究问题“" + question.text() + "”还没有对应的题目", Location.of("rq", question.id()));
            }
        }
    }

    /** 知情同意、注意力题、背景题（描述样本构成）、前后测配对码（PKG-05）和只用于控制流程的题不用回答研究问题。 */
    private static boolean isOrphan(CompileContext context, Item item) {
        return context.isAnswerable(item)
                && item.rq().isEmpty()
                && !"consent".equals(item.type())
                && !item.hasTag("attention-check")
                && !item.hasTag("background")
                && !item.hasTag("pair-code")
                && !context.referenced.contains(item.code());
    }
}
