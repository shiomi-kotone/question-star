package com.wenqu.core.report;

import com.wenqu.core.compiler.ProvenanceRule;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 研究报告（RES-04）：按研究问题分章，每道题写明来源。原则“每个结论能追溯到数据，每道题能追溯到来源”在这一页同时落地。
 *
 * <pre>
 * 分章      题目按 rq 归到研究问题下，挂靠多个研究问题的题在各章都出现；章的顺序同问卷里研究问题的顺序
 * 样本构成  带 background 标签的题（年级、专业）单列；它们挂靠了研究问题时也进那一章
 * 未挂靠    没有研究问题、也不是背景题的题单列，提醒研究者（RES-03 编译时也会警告）
 * 不进报告  知情同意题、注意力题（attention-check 标签）、前后测配对码（pair-code 标签）和不需要作答的题
 * 来源      scale       量表原题，核对通过（SCL-05）
 *           scale_degraded 改动过的量表题，已降级为参照框架，不能声称使用了原量表
 *           framework   参照框架自编
 *           ai_untouched AI 草拟、研究者没有改过（题干哈希等于草拟时的哈希，同 CHK-20）
 *           ai_edited   AI 草拟、研究者改过
 *           self        研究者自编
 * </pre>
 */
public final class ResearchReport {

    public static final String SCALE = "scale";
    public static final String SCALE_DEGRADED = "scale_degraded";
    public static final String FRAMEWORK = "framework";
    public static final String AI_UNTOUCHED = "ai_untouched";
    public static final String AI_EDITED = "ai_edited";
    public static final String SELF = "self";

    private static final QuestionTypes TYPES = QuestionTypes.builtIn();

    private ResearchReport() {
    }

    /** 编译报告里一份量表的状态：intact 完整原题，degraded 已降级。 */
    public record ScaleState(String scaleId, String version, String name, String status) {}

    /**
     * plans 是研究问题编号 → 分析计划，whyAsked 是题目变量名 → “这题为什么问”；这两项是问卷定义里的自由文字。
     * resultIds 是统计层有结果的编号（summary:变量名）。
     */
    public record Inputs(SurveyDefinition survey, Map<String, String> plans, Map<String, String> whyAsked, List<ScaleState> scales, Set<String> resultIds) {}

    /** origin 是上面六种来源之一；resultId 没有统计结果时为 null。 */
    public record Entry(String code, String title, String type, String resultId, String origin, String originLabel, String whyAsked) {}

    public record Chapter(String id, String text, String analysisPlan, List<Entry> items) {}

    /** provenance 是各种来源的题数，按上面的顺序，没有的为 0。 */
    public record Report(List<Chapter> chapters, List<Entry> background, List<Entry> unlinked, List<Chapter> empty, Map<String, Integer> provenance) {}

    public static Report build(Inputs inputs) {
        SurveyDefinition survey = inputs.survey();
        Map<String, List<Entry>> byQuestion = new LinkedHashMap<>();
        survey.researchQuestions().forEach(question -> byQuestion.put(question.id(), new ArrayList<>()));
        List<Entry> background = new ArrayList<>();
        List<Entry> unlinked = new ArrayList<>();
        Map<String, Integer> provenance = new LinkedHashMap<>();
        for (String kind : List.of(SCALE, SCALE_DEGRADED, FRAMEWORK, AI_UNTOUCHED, AI_EDITED, SELF)) {
            provenance.put(kind, 0);
        }
        Map<String, ScaleState> scales = new LinkedHashMap<>();
        inputs.scales().forEach(scale -> scales.put(scale.scaleId() + "@" + scale.version(), scale));

        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if (!reported(item)) {
                    continue;
                }
                String origin = origin(item, scales);
                provenance.merge(origin, 1, Integer::sum);
                String resultId = "summary:" + item.code();
                Entry entry = new Entry(item.code(), item.title(), item.type(), inputs.resultIds().contains(resultId) ? resultId : null, origin,
                        label(origin, item, scales), inputs.whyAsked().get(item.code()));
                boolean linked = false;
                for (String question : item.rq()) {
                    List<Entry> entries = byQuestion.get(question);
                    if (entries != null) {
                        entries.add(entry);
                        linked = true;
                    }
                }
                if (item.hasTag("background")) {
                    background.add(entry);
                } else if (!linked) {
                    unlinked.add(entry);
                }
            }
        }

        List<Chapter> chapters = new ArrayList<>();
        List<Chapter> empty = new ArrayList<>();
        for (SurveyDefinition.ResearchQuestion question : survey.researchQuestions()) {
            Chapter chapter = new Chapter(question.id(), question.text(), inputs.plans().get(question.id()), List.copyOf(byQuestion.get(question.id())));
            (chapter.items().isEmpty() ? empty : chapters).add(chapter);
        }
        return new Report(chapters, background, unlinked, empty, provenance);
    }

    private static boolean reported(Item item) {
        boolean answerable = TYPES.find(item.type()).map(QuestionType::answerable).orElse(false);
        return answerable && !"consent".equals(item.type()) && !item.hasTag("attention-check") && !item.hasTag("pair-code");
    }

    static String origin(Item item, Map<String, ScaleState> scales) {
        SurveyDefinition.Origin origin = item.origin();
        String type = origin == null ? SELF : origin.type();
        return switch (type == null ? SELF : type) {
            case "scale" -> {
                ScaleState state = scales.get(origin.scaleId() + "@" + origin.scaleVersion());
                yield state != null && "intact".equals(state.status()) ? SCALE : SCALE_DEGRADED;
            }
            case "framework" -> FRAMEWORK;
            case "ai_draft" -> ProvenanceRule.hash(item.title()).equals(origin.draftHash()) ? AI_UNTOUCHED : AI_EDITED;
            default -> SELF;
        };
    }

    private static String label(String origin, Item item, Map<String, ScaleState> scales) {
        SurveyDefinition.Origin source = item.origin();
        String name = source == null || source.scaleId() == null ? null : scaleName(source, scales);
        return switch (origin) {
            case SCALE -> "量表原题：" + name;
            case SCALE_DEGRADED -> "改自" + (name == null ? "成熟量表" : name) + "，已降级为参照框架";
            case FRAMEWORK -> name == null ? "参照框架自编" : "参照" + name + "的框架自编";
            case AI_UNTOUCHED -> "AI 草拟，研究者没有改过";
            case AI_EDITED -> "AI 草拟，研究者改过";
            default -> "自编";
        };
    }

    private static String scaleName(SurveyDefinition.Origin source, Map<String, ScaleState> scales) {
        ScaleState state = scales.get(source.scaleId() + "@" + source.scaleVersion());
        return state == null || state.name() == null ? source.scaleId() : state.name();
    }
}
