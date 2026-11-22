package com.wenqu.core.ai;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI 补题（AI-26）的服务端整理：模型给的候选题先在这里过滤，再由服务层插进草稿副本编译。
 * 只留允许的题型，题干和已有题目、前面的候选重复的丢掉，研究问题编号只留存在的，变量名不和已有的冲突。
 */
public final class ItemSuggestions {

    /** 补题不出知情同意和说明文字。 */
    public static final List<String> ALLOWED_TYPES = List.of(
            "single_choice", "multiple_choice", "yes_no", "short_text", "multi_line_text", "number", "likert", "nps", "matrix_single");
    public static final int REASON_LIMIT = 60;

    /** item 是不带 id 的协议题目。 */
    public record Candidate(Map<String, Object> item, String reason) {}

    /** kept 按模型给出的顺序；rejected 是因题型不允许、题干为空或重复而丢掉的个数。 */
    public record Prepared(List<Candidate> kept, int rejected) {}

    private ItemSuggestions() {
    }

    /**
     * @param existingTitles 草稿里已有题目的题干
     * @param takenCodes 已占用的变量名（题目 code、计算变量、隐藏字段），会加入新候选的 code
     * @param targetRq 请求指定的研究问题，候选没写 rq 时补上（背景题除外）；可以为 null
     */
    public static Prepared prepare(List<Map<String, Object>> sources, Collection<String> existingTitles, Set<String> takenCodes,
            Set<String> questionIds, String targetRq, String model, String promptVersion) {
        Set<String> titles = new HashSet<>();
        existingTitles.forEach(title -> titles.add(normalize(title)));
        List<Candidate> kept = new ArrayList<>();
        int rejected = 0;
        for (Map<String, Object> source : sources) {
            String title = SurveyDraftConverter.text(source.get("title"), "");
            if (!ALLOWED_TYPES.contains(String.valueOf(source.get("type"))) || title.isEmpty() || !titles.add(normalize(title))) {
                rejected++;
                continue;
            }
            Map<String, Object> item = SurveyDraftConverter.toItem(withoutVisibleIf(source), takenCodes, questionIds, model, promptVersion);
            boolean background = Boolean.TRUE.equals(source.get("background"));
            if (targetRq != null && questionIds.contains(targetRq) && !item.containsKey("rq") && !background) {
                item = insertRq(item, targetRq);
            }
            kept.add(new Candidate(item, reason(source.get("reason"))));
        }
        return new Prepared(kept, rejected);
    }

    /** 去掉首尾和中间的所有空白后比较，“你 是否 用过” 和 “你是否用过” 算同一题。 */
    public static String normalize(String title) {
        return title == null ? "" : title.replaceAll("\\s+", "");
    }

    private static Map<String, Object> withoutVisibleIf(Map<String, Object> source) {
        Map<String, Object> copy = new java.util.LinkedHashMap<>(source);
        copy.remove("visibleIf");
        return copy;
    }

    /** rq 放在 whyAsked、origin 前面，和起草的字段顺序一致。 */
    private static Map<String, Object> insertRq(Map<String, Object> item, String rq) {
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        item.forEach((key, value) -> {
            if (("whyAsked".equals(key) || "origin".equals(key)) && !result.containsKey("rq")) {
                result.put("rq", new ArrayList<>(List.of(rq)));
            }
            result.put(key, value);
        });
        return result;
    }

    private static String reason(Object value) {
        String reason = SurveyDraftConverter.text(value, "");
        return reason.codePointCount(0, reason.length()) <= REASON_LIMIT
                ? reason
                : reason.substring(0, reason.offsetByCodePoints(0, REASON_LIMIT));
    }
}
