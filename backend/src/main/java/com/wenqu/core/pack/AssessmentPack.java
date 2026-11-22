package com.wenqu.core.pack;

import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 测评包（PKG-06）：按题目得分分档，提交后给填写者看对应的结果页（FIL-08、PKG-13）。
 *
 * <pre>
 * 起始内容  测评说明、三道示例量表题、“总分”计算变量，按总分分成两个结果页（总分 3～15，≥ 11 为较高）
 * 能力      结果反馈
 * 规则      PKG-13 用了不允许结果反馈的量表（比如抑郁、焦虑等临床量表）时报错，不能发布；
 *           PKG-06 只有一个结果页时提示（测评通常要分档）
 * </pre>
 *
 * 示例题只是占位，作者要换成自己的题目或从量表库插入；不替作者写任何量表原题。
 */
public final class AssessmentPack implements ScenarioPack {

    public static final String KIND = "assessment";
    static final int HIGH_THRESHOLD = 11;

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public String label() {
        return "测评";
    }

    @Override
    public String summary() {
        return "按得分分档，提交后给填写者看结果页。临床量表不能用于结果反馈。";
    }

    @Override
    public Set<String> features() {
        return Set.of(RESULT_FEEDBACK);
    }

    @Override
    public Map<String, Object> starter(String title) {
        // 结果页展示总分和允许反馈的量表得分（PKG-06、PKG-13）。
        Starter starter = new Starter(title, KIND, Starter.map("displayMode", "page", "showProgress", true, "anonymity", "confidential",
                        "result", Starter.map("variables", List.of("总分"), "scales", true)))
                .put("variables", List.of(Starter.map("name", "总分", "type", "number", "expr", "{q1} + {q2} + {q3}", "label", "总分")))
                .block("b_intro", "测评说明", Starter.note("i_intro", "请在这里说明测评的用途、大约用时，以及结果怎样解读。结果只供参考。"))
                .block("b_1", "第一页", sample(1), sample(2), sample(3))
                .flow(Starter.flowBlock("b_intro"), Starter.flowBlock("b_1"),
                        Starter.map("type", "branch", "id", "f_tier", "when", "{总分} >= " + HIGH_THRESHOLD,
                                "then", List.of(Starter.flowEnd("end_high")), "else", List.of(Starter.flowEnd("end_low"))))
                .ending("end_high", "结果：得分较高", "（在这里写这一档的解读和建议）")
                .ending("end_low", "结果：得分较低", "（在这里写这一档的解读和建议）");
        return starter.build();
    }

    private static Map<String, Object> sample(int number) {
        return Starter.map("id", "i_q" + number, "code", "q" + number, "type", "likert", "title", "示例题 " + number + "：请改成你的题目", "required", true,
                "props", Starter.map("levels", 5, "minLabel", "完全不符合", "maxLabel", "完全符合"));
    }

    @Override
    public List<PackRule> rules() {
        return List.of(AssessmentPack::noFeedbackForRestrictedScales, AssessmentPack::hasTiers);
    }

    /** PKG-13：临床量表、audience.feedbackAllowed 为 false 的量表，不能按得分给填写者显示结果。每份量表报一次。 */
    static void noFeedbackForRestrictedScales(PackRule.Check check) {
        Set<String> reported = new HashSet<>();
        for (Item item : check.itemsInFlowOrder()) {
            if (!item.origin().isScale() || !reported.add(item.origin().scaleId())) {
                continue;
            }
            Optional<ScaleDefinition> scale = check.scales().find(item.origin().scaleId(), item.origin().scaleVersion());
            if (scale.isPresent() && !scale.get().allowsFeedback()) {
                check.error("PKG-13", "测评会按得分给填写者显示结果，但量表“" + name(scale.get()) + "”不允许向填写者反馈结果（比如临床量表）。"
                        + "请去掉这份量表，或改用研究问卷", "item", item.id(), null);
            }
        }
    }

    /** PKG-06：测评通常按得分分档，只有一个结果页时提示。 */
    static void hasTiers(PackRule.Check check) {
        if (check.survey().endings().size() < 2) {
            check.warning("PKG-06", "测评通常按得分分档显示不同的结果页，这份问卷只有一个结果页", "survey", null, "endings");
        }
    }

    private static String name(ScaleDefinition scale) {
        if (scale.name() != null && scale.name().get("zh") != null) {
            return scale.name().get("zh");
        }
        return scale.abbreviation() != null ? scale.abbreviation() : scale.id();
    }
}
