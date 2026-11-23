package com.wenqu.core.compiler;

import com.wenqu.core.compiler.CompileReport.ScaleUse;
import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.scale.ScaleDefinition.Option;
import com.wenqu.core.scale.ScaleDefinition.ResponseScale;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * SCL-05、SCL-06：使用成熟量表后原题不能改。题干、选项有变化，或者题目不全时，这组题降级为参照框架，
 * 报告里不能再说“使用了某某量表”，也不套用原量表的信度和常模。
 *
 * <p>只有量表库的授权允许内置时才能使用原题（SCL-07）。
 *
 * <p>量表附带的说明文字（origin.part）：题组指导语（prompt）和题目一样要逐字保留，放在它管的第一道题前面，
 * 缺了、改了或放错位置也算改动原题（比如 RAND-36 第 13～16 题和第 17～19 题题干相同，只靠指导语区分）；
 * 条款要求的署名（credit）缺了只提醒，不影响判定。
 */
final class ScaleIntegrityRule implements CheckRule {

    static final String INTACT = "intact";
    static final String DEGRADED = "degraded";

    @Override
    public void check(CompileContext context) {
        Map<String, List<Item>> groups = new LinkedHashMap<>();
        for (Item item : context.items.values()) {
            if (item.origin().isScale()) {
                groups.computeIfAbsent(item.origin().scaleId() + "@" + item.origin().scaleVersion(), key -> new ArrayList<>()).add(item);
            }
        }
        groups.values().forEach(items -> checkGroup(context, items));
    }

    private void checkGroup(CompileContext context, List<Item> group) {
        List<Item> items = group.stream().filter(item -> item.origin().isScaleItem()).toList();
        List<Item> parts = group.stream().filter(item -> !item.origin().isScaleItem()).toList();
        if (items.isEmpty()) {
            return;
        }
        String scaleId = items.get(0).origin().scaleId();
        String version = items.get(0).origin().scaleVersion();
        Location location = Location.of("survey", "scale:" + scaleId);
        Optional<ScaleDefinition> found = context.options.scales().find(scaleId, version);
        if (found.isEmpty()) {
            String issue = "量表库里没有这份量表的 " + version + " 版";
            context.warning("SCL-05", "“" + scaleId + "”：" + issue + "，无法核对原题，这组题按参照框架处理", location);
            context.scaleUses.add(new ScaleUse(scaleId, version, scaleId, DEGRADED, List.of(issue)));
            return;
        }
        ScaleDefinition scale = found.get();
        String name = text(scale.name());
        if (scale.license() != null && !"embed".equals(scale.license().usage())) {
            context.error("SCL-07", "“" + name + "”的授权不允许内置使用原题", location);
        }
        List<String> issues = compare(scale, items);
        issues.addAll(prompts(context, scale, items, parts));
        context.scaleUses.add(new ScaleUse(scaleId, version, name, issues.isEmpty() ? INTACT : DEGRADED, issues));
        if (!issues.isEmpty()) {
            context.warning("SCL-05", "“" + name + "”有 " + issues.size() + " 处和原量表不一致，这组题将按参照框架处理，报告里不能说使用了原量表。例如：" + issues.get(0), location);
        }
        String credit = scale.license() == null ? null : scale.license().creditLine();
        if (credit != null && parts.stream().noneMatch(part -> "credit".equals(part.origin().part()) && credit.equals(part.title()))) {
            context.warning("SCL-07", "“" + name + "”的使用条款要求向填写者注明：" + credit + "。插入量表时会自动加上，被删掉或改动了", location);
        }
    }

    /** 题组指导语：问卷里用了这组题中的任何一道，就要有逐字相同的指导语，并且放在其中第一道题前面。 */
    private static List<String> prompts(CompileContext context, ScaleDefinition scale, List<Item> items, List<Item> parts) {
        List<String> issues = new ArrayList<>();
        List<Item> order = new ArrayList<>(context.items.values());
        for (ScaleDefinition.Prompt prompt : scale.promptsOrEmpty()) {
            List<Item> covered = items.stream().filter(item -> prompt.items().contains(item.origin().itemId())).toList();
            if (covered.isEmpty()) {
                continue;
            }
            String range = prompt.items().get(0) + "～" + prompt.items().get(prompt.items().size() - 1);
            Optional<Item> note = parts.stream()
                    .filter(part -> "prompt".equals(part.origin().part()) && prompt.id().equals(part.origin().promptId())).findFirst();
            if (note.isEmpty()) {
                issues.add("题目 " + range + " 前面缺少原文的指导语");
                continue;
            }
            if (!text(prompt.text()).equals(note.get().title())) {
                issues.add("题目 " + range + " 的指导语被修改了");
            }
            int first = covered.stream().mapToInt(order::indexOf).min().orElseThrow();
            if (order.indexOf(note.get()) > first) {
                issues.add("题目 " + range + " 的指导语没有放在这组题前面");
            }
        }
        return issues;
    }

    private static List<String> compare(ScaleDefinition scale, List<Item> items) {
        List<String> issues = new ArrayList<>();
        Map<String, Item> byScaleItem = new HashMap<>();
        for (Item item : items) {
            if (byScaleItem.putIfAbsent(item.origin().itemId(), item) != null) {
                issues.add("题目 " + item.origin().itemId() + " 重复出现");
            }
        }
        Map<String, ResponseScale> responseScales = new HashMap<>();
        scale.responseScalesOrEmpty().forEach(responseScale -> responseScales.put(responseScale.id(), responseScale));
        Set<String> known = new HashSet<>();
        for (ScaleDefinition.Item scaleItem : scale.itemsOrEmpty()) {
            known.add(scaleItem.id());
            Item item = byScaleItem.get(scaleItem.id());
            if (item == null) {
                issues.add("缺少题目 " + scaleItem.id());
                continue;
            }
            String original = text(scaleItem.text());
            if (!original.equals(item.title()) || !ProvenanceRule.hash(original).equals(item.origin().textHash())) {
                issues.add("题目 " + scaleItem.id() + " 的题干被修改了");
            }
            if (!optionsMatch(item, responseScales.get(scaleItem.responseScale()))) {
                issues.add("题目 " + scaleItem.id() + " 的选项和原量表不一致");
            }
        }
        for (String itemId : byScaleItem.keySet()) {
            if (!known.contains(itemId)) {
                issues.add("原量表里没有题目 " + itemId);
            }
        }
        return issues;
    }

    private static boolean optionsMatch(Item item, ResponseScale responseScale) {
        if (responseScale == null || !(item.props().get("choices") instanceof List<?> choices) || choices.size() != responseScale.options().size()) {
            return false;
        }
        for (int i = 0; i < choices.size(); i++) {
            Option option = responseScale.options().get(i);
            if (!(choices.get(i) instanceof Map<?, ?> choice)) {
                return false;
            }
            boolean sameValue = String.valueOf(option.value()).equals(String.valueOf(choice.get("value")));
            if (!sameValue || !text(option.label()).equals(choice.get("label")) || !sameScore(option.score(), choice.get("score"))) {
                return false;
            }
        }
        return true;
    }

    /** 计分按量表定义进行，题目上没写分值不影响结果；写了就必须和原量表一致。 */
    private static boolean sameScore(Double expected, Object actual) {
        if (actual == null) {
            return true;
        }
        return expected != null && actual instanceof Number number && number.doubleValue() == expected;
    }

    /** 插入问卷时优先用中文修订版，没有时用原文。 */
    private static String text(Map<String, String> text) {
        return text.getOrDefault("zh", text.getOrDefault("en", ""));
    }
}
