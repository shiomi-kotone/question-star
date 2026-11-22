package com.wenqu.core.coding;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 开放题编码的 AI 建议（AI-15）：发给模型的材料和对模型输出的校验。模型只做建议，这里把不合规的部分丢掉，
 * 剩下的也只是“建议”，研究者确认后才算数。
 *
 * <pre>
 * 发送   只发这道题的回答文字，按出现顺序编号；不发答卷编号和其他题的答案。每条最多 MAX_CHARS 字，最多 MAX_ANSWERS 条
 *        （邮箱、手机号、长号码在 ModelRequest 构造时换成占位符，见 AI-08）
 * 编码表 标签去掉首尾空白，1～MAX_LABEL 个字，和已有编码、彼此之间不重复（不分大小写），最多 MAX_THEMES 个；“其他”这类不算主题
 * 归类   编号必须是发出去的，标签必须是编码表里的原文；一条回答可以归入零个或多个编码
 * </pre>
 */
public final class CodingSuggestions {

    public static final int MAX_ANSWERS = 150;
    public static final int MAX_CHARS = 300;
    public static final int MAX_LABEL = 20;
    public static final int MAX_THEMES = 8;
    private static final Set<String> NOT_THEMES = Set.of("其他", "其它", "无", "不知道", "other", "none", "n/a");

    private CodingSuggestions() {
    }

    public record Theme(String label, String description) {}

    /** 发给模型的回答列表：[{i, text}]，i 从 0 开始。 */
    public static List<Map<String, Object>> payload(List<String> texts) {
        List<Map<String, Object>> answers = new ArrayList<>();
        for (int i = 0; i < Math.min(texts.size(), MAX_ANSWERS); i++) {
            String text = texts.get(i).strip();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("i", i);
            entry.put("text", text.length() <= MAX_CHARS ? text : text.substring(0, MAX_CHARS) + "…");
            answers.add(entry);
        }
        return answers;
    }

    public static List<Theme> themes(Object data, Set<String> existing) {
        Set<String> seen = new HashSet<>();
        existing.forEach(label -> seen.add(label.toLowerCase(Locale.ROOT)));
        List<Theme> themes = new ArrayList<>();
        if (!(data instanceof Map<?, ?> map) || !(map.get("themes") instanceof List<?> list)) {
            return themes;
        }
        for (Object element : list) {
            if (themes.size() >= MAX_THEMES || !(element instanceof Map<?, ?> theme) || !(theme.get("label") instanceof String raw)) {
                continue;
            }
            String label = raw.strip();
            String key = label.toLowerCase(Locale.ROOT);
            if (label.isEmpty() || label.length() > MAX_LABEL || NOT_THEMES.contains(key) || !seen.add(key)) {
                continue;
            }
            String description = theme.get("description") instanceof String text ? text.strip() : "";
            themes.add(new Theme(label, description.length() > 200 ? description.substring(0, 200) : description));
        }
        return themes;
    }

    /** 编号 → 合规的标签；没有合规标签的编号也保留（空集合），表示模型看过、认为不属于任何编码。 */
    public static Map<Integer, Set<String>> assignments(Object data, int sent, Set<String> labels) {
        Map<Integer, Set<String>> result = new LinkedHashMap<>();
        if (!(data instanceof Map<?, ?> map) || !(map.get("assignments") instanceof List<?> list)) {
            return result;
        }
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> entry) || !(entry.get("index") instanceof Number number)) {
                continue;
            }
            int index = number.intValue();
            if (index < 0 || index >= sent || number.doubleValue() != index) {
                continue;
            }
            Set<String> chosen = result.computeIfAbsent(index, key -> new LinkedHashSet<>());
            if (entry.get("codes") instanceof List<?> codes) {
                for (Object code : codes) {
                    if (code instanceof String label && labels.contains(label.strip())) {
                        chosen.add(label.strip());
                    }
                }
            }
        }
        return result;
    }
}
