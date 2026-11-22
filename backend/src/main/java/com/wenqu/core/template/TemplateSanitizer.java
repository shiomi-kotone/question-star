package com.wenqu.core.template;

import com.wenqu.core.privacy.PersonalInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 存为模板（MGT-14）：把一份问卷定义变成可以反复使用、可以共享的模板。
 *
 * <ul>
 *   <li><b>去掉只属于原问卷的东西</b>：结束页的跳转地址（通常指向某个课题组的页面）、还没确认的 AI 归类建议。</li>
 *   <li><b>保留来源</b>：量表原题的 origin 和 AI 草拟的 origin 都留着，用模板建出的问卷照样受原题锁定（SCL-05）和来源检查（CHK-20）约束。</li>
 *   <li><b>查个人信息</b>：题目、选项、说明、结束页里的邮箱、手机号、长串证件号码列出来让保存的人决定；不自动删，
 *       因为“请联系 xxx@example.com”也可能是有意留下的。</li>
 * </ul>
 * 不访问数据库，不改动传入的定义。
 */
public final class TemplateSanitizer {

    private TemplateSanitizer() {
    }

    /** 一处可能的个人信息：在哪里、是什么、打码后的样子。 */
    public record Finding(String where, String kind, String masked) {}

    public record Report(List<String> removed, List<Finding> findings) {}

    public record Result(Map<String, Object> definition, Report report) {}

    public static Result sanitize(Map<String, Object> source, String name) {
        @SuppressWarnings("unchecked")
        Map<String, Object> definition = (Map<String, Object>) copy(source);
        List<String> removed = new ArrayList<>();
        List<Finding> findings = new ArrayList<>();

        Map<String, Object> meta = map(definition.get("meta"));
        if (name != null && !name.isBlank()) {
            meta.put("title", name.strip());
        }
        scan("问卷说明", meta.get("description"), findings);

        for (Map<String, Object> ending : list(definition.get("endings"))) {
            String title = text(ending.get("title"));
            if (ending.remove("redirectUrl") != null) {
                removed.add("结束页“" + title + "”的跳转地址");
            }
            scan("结束页“" + title + "”的标题", ending.get("title"), findings);
            scan("结束页“" + title + "”的内容", ending.get("body"), findings);
        }

        int suggestions = 0;
        for (Map<String, Object> block : list(definition.get("blocks"))) {
            scan("题组“" + text(block.get("title")) + "”的标题", block.get("title"), findings);
            for (Map<String, Object> item : list(block.get("items"))) {
                String label = label(item);
                if (item.get("classification") instanceof Map<?, ?> classification && "suggested".equals(classification.get("status"))) {
                    item.remove("classification");
                    suggestions++;
                }
                scan("题目“" + label + "”的题干", item.get("title"), findings);
                scan("题目“" + label + "”的说明", item.get("description"), findings);
                scan("题目“" + label + "”的“为什么问”", item.get("whyAsked"), findings);
                Map<String, Object> props = map(item.get("props"));
                for (String key : List.of("choices", "rows", "columns")) {
                    for (Map<String, Object> option : list(props.get(key))) {
                        scan("题目“" + label + "”的选项", option.get("label"), findings);
                    }
                }
                for (String key : List.of("placeholder", "minLabel", "maxLabel")) {
                    scan("题目“" + label + "”的提示文字", props.get(key), findings);
                }
            }
        }
        if (suggestions > 0) {
            removed.add(suggestions + " 条还没确认的 AI 归类建议");
        }
        for (Map<String, Object> question : list(definition.get("researchQuestions"))) {
            scan("研究问题", question.get("text"), findings);
            scan("研究问题的分析计划", question.get("analysisPlan"), findings);
        }
        return new Result(definition, new Report(List.copyOf(removed), List.copyOf(findings)));
    }

    private static void scan(String where, Object value, List<Finding> findings) {
        if (!(value instanceof String text) || text.isBlank()) {
            return;
        }
        // 识别规则和发给模型前的脱敏（AI-08）是同一套，见 PersonalInfo。
        for (PersonalInfo.Match match : PersonalInfo.find(text)) {
            findings.add(new Finding(where, match.kind(), PersonalInfo.mask(match)));
        }
    }

    private static String label(Map<String, Object> item) {
        String title = text(item.get("title"));
        String shown = title.isBlank() ? text(item.get("code")) : title;
        return shown.codePointCount(0, shown.length()) <= 20 ? shown : shown.substring(0, shown.offsetByCodePoints(0, 19)) + "…";
    }

    private static Object copy(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, element) -> copy.put(String.valueOf(key), copy(element)));
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>();
            list.forEach(element -> copy.add(copy(element)));
            return copy;
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object value) {
        List<Map<String, Object>> maps = new ArrayList<>();
        if (value instanceof List<?> list) {
            list.forEach(element -> {
                if (element instanceof Map<?, ?> map) {
                    maps.add((Map<String, Object>) map);
                }
            });
        }
        return maps;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
