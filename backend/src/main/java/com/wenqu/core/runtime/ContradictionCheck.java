package com.wenqu.core.runtime;

import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 矛盾作答（SEC-06）：用成熟量表自带的反向题找前后矛盾的回答。
 *
 * <p>同一维度里，正向题（“我做事有条理”）和反向题（“我做事拖拉”）意思相反。如果一个人对两边都选了最高一档，
 * 或者都选了最低一档，说明他没有读题。规则：
 * <pre>
 * 范围   完整原题（编译报告里 status 为 intact）的量表；改动过的题意思可能变了，不检查
 * 条件   某个维度里至少答了一道正向题和一道反向题，正向题全部选了最高一档且反向题也全部选了最高一档，或者两边都是最低一档
 * 档位   按原始选项值判断（不是计分后的分值），最高、最低一档取这道题所用选项的最大、最小值
 * </pre>
 * 和其他质量信号一样只标记，不删除；是否剔除由研究者决定。
 */
public final class ContradictionCheck {

    public static final String CODE = "SEC-06";

    private ContradictionCheck() {
    }

    /** scales 只传完整原题的量表。 */
    public static List<QualityChecker.Flag> check(SurveyDefinition survey, List<ScaleDefinition> scales, Map<String, Object> answers) {
        List<String> findings = new ArrayList<>();
        for (ScaleDefinition scale : scales) {
            Map<String, Item> byScaleItem = new HashMap<>();
            for (SurveyDefinition.Block block : survey.blocks()) {
                for (Item item : block.items()) {
                    SurveyDefinition.Origin origin = item.origin();
                    if (origin != null && origin.isScaleItem() && scale.id().equals(origin.scaleId()) && scale.version().equals(origin.scaleVersion())) {
                        byScaleItem.put(origin.itemId(), item);
                    }
                }
            }
            Map<String, ScaleDefinition.ResponseScale> responseScales = new HashMap<>();
            scale.responseScalesOrEmpty().forEach(responseScale -> responseScales.put(responseScale.id(), responseScale));
            for (ScaleDefinition.Dimension dimension : scale.dimensionsOrEmpty()) {
                String extreme = extreme(scale, dimension, byScaleItem, responseScales, answers);
                if (extreme != null) {
                    findings.add("“" + text(scale.name()) + "”的" + text(dimension.name()) + "：意思相反的正向题和反向题都选了最" + extreme + "一档");
                }
            }
        }
        return findings.isEmpty() ? List.of() : List.of(new QualityChecker.Flag(CODE, String.join("；", findings) + "，前后矛盾"));
    }

    /** 两边都选了同一个极端时返回“高”或“低”，否则返回 null。 */
    private static String extreme(ScaleDefinition scale, ScaleDefinition.Dimension dimension, Map<String, Item> byScaleItem,
                                  Map<String, ScaleDefinition.ResponseScale> responseScales, Map<String, Object> answers) {
        int positives = 0;
        int reverses = 0;
        boolean allHigh = true;
        boolean allLow = true;
        for (ScaleDefinition.Item scaleItem : scale.itemsOrEmpty()) {
            if (!dimension.id().equals(scaleItem.dimension())) {
                continue;
            }
            Item item = byScaleItem.get(scaleItem.id());
            ScaleDefinition.ResponseScale responseScale = responseScales.get(scaleItem.responseScale());
            Integer value = item == null || responseScale == null ? null : value(answers.get(item.code()));
            if (value == null) {
                continue;
            }
            int max = responseScale.options().stream().mapToInt(ScaleDefinition.Option::value).max().orElseThrow();
            int min = responseScale.options().stream().mapToInt(ScaleDefinition.Option::value).min().orElseThrow();
            allHigh &= value == max;
            allLow &= value == min;
            if (scaleItem.isReverse()) {
                reverses++;
            } else {
                positives++;
            }
        }
        if (positives == 0 || reverses == 0) {
            return null;
        }
        return allHigh ? "高" : allLow ? "低" : null;
    }

    private static Integer value(Object answer) {
        Object value = answer instanceof Map<?, ?> map && map.containsKey("value") ? map.get("value") : answer;
        if (value instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue())) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text.strip());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static String text(Map<String, String> text) {
        return text == null ? "" : text.getOrDefault("zh", text.getOrDefault("en", ""));
    }
}
