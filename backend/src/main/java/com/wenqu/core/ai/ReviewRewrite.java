package com.wenqu.core.ai;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 写法检查给出的改写（AI-10）要先过这里才返回给用户采纳：题干不能为空或过长，
 * 选项只对选项题保留且要能直接替换，和原题完全相同的改写没有意义，返回 null。
 */
public final class ReviewRewrite {

    public static final int TITLE_LIMIT = 300;
    public static final int MIN_OPTIONS = 2;
    public static final int MAX_OPTIONS = 30;

    /** options 为空表示选项不改。 */
    public record Rewrite(String title, List<String> options) {}

    private ReviewRewrite() {
    }

    /**
     * @param source 模型返回的 {title, options}
     * @param originalTitle 原题干
     * @param originalOptions 原选项文字；不是选项题时传 null
     */
    public static Rewrite check(Object source, String originalTitle, List<String> originalOptions) {
        if (!(source instanceof Map<?, ?> rewrite)) {
            return null;
        }
        String title = SurveyDraftConverter.text(rewrite.get("title"), "");
        if (title.isEmpty() || title.codePointCount(0, title.length()) > TITLE_LIMIT) {
            return null;
        }
        List<String> options = originalOptions == null ? List.of() : options(rewrite.get("options"));
        boolean sameTitle = title.equals(originalTitle == null ? "" : originalTitle.trim());
        boolean sameOptions = options.isEmpty() || options.equals(trimmed(originalOptions));
        if (sameTitle && sameOptions) {
            return null;
        }
        return new Rewrite(title, sameOptions ? List.of() : options);
    }

    private static List<String> options(Object value) {
        if (!(value instanceof List<?> list) || list.size() < MIN_OPTIONS || list.size() > MAX_OPTIONS) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Object entry : list) {
            String option = entry instanceof String text ? text.trim() : "";
            if (option.isEmpty() || !seen.add(option)) {
                return List.of();
            }
            options.add(option);
        }
        return options;
    }

    private static List<String> trimmed(List<String> options) {
        return options == null ? List.of() : options.stream().map(option -> option == null ? "" : option.trim()).toList();
    }
}
