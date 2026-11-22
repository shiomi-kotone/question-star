package com.wenqu.core.ai;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 把模型返回的简化草稿转成问卷协议（AI-04）。模型只决定内容，编号、流程、选项值由代码生成，
 * 每道题都标记为 AI 草拟，这样来源检查（CHK-20）能算出有多少题没有经过人修改。
 */
public final class SurveyDraftConverter {

    private static final Pattern CODE = Pattern.compile("^[\\p{L}_][\\p{L}\\p{N}_]{0,63}$");
    private static final Pattern RQ = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,63}$");
    public static final String BACKGROUND_TAG = "background";
    private static final List<String> MATRIX_COLUMNS = List.of("完全不符合", "比较不符合", "一般", "比较符合", "完全符合");

    private SurveyDraftConverter() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> toDefinition(Map<String, Object> draft, String model, String promptVersion) {
        Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("protocolVersion", "1.0");
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("title", text(draft.get("title"), "未命名问卷"));
        String description = text(draft.get("description"), "");
        if (!description.isEmpty()) {
            meta.put("description", description);
        }
        meta.put("kind", "research".equals(draft.get("kind")) ? "research" : "survey");
        meta.put("language", "zh-CN");
        definition.put("meta", meta);
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("displayMode", "page");
        settings.put("showProgress", true);
        settings.put("anonymity", "confidential");
        settings.put("aiEnabled", true);
        definition.put("settings", settings);

        List<Map<String, Object>> questions = new ArrayList<>();
        Set<String> questionIds = new HashSet<>();
        for (Map<String, Object> question : (List<Map<String, Object>>) draft.getOrDefault("researchQuestions", List.of())) {
            String id = String.valueOf(question.get("id"));
            if (RQ.matcher(id).matches() && questionIds.add(id)) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("id", id);
                entry.put("text", text(question.get("text"), id));
                questions.add(entry);
            }
        }
        if (!questions.isEmpty()) {
            definition.put("researchQuestions", questions);
        }

        List<Map<String, Object>> blocks = new ArrayList<>();
        List<Map<String, Object>> flow = new ArrayList<>();
        int itemCounter = 0;
        int pageCounter = 0;
        Set<String> codes = new HashSet<>();
        for (Map<String, Object> page : (List<Map<String, Object>>) draft.getOrDefault("pages", List.of())) {
            pageCounter++;
            String blockId = "b_" + pageCounter;
            List<Map<String, Object>> items = new ArrayList<>();
            for (Map<String, Object> source : (List<Map<String, Object>>) page.getOrDefault("items", List.of())) {
                itemCounter++;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", "i_" + itemCounter);
                item.putAll(toItem(source, itemCounter, codes, questionIds, model, promptVersion));
                items.add(item);
            }
            Map<String, Object> block = new LinkedHashMap<>();
            block.put("id", blockId);
            block.put("title", text(page.get("title"), "第 " + pageCounter + " 页"));
            block.put("items", items);
            blocks.add(block);
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("type", "block");
            node.put("block", blockId);
            flow.add(node);
        }
        definition.put("blocks", blocks);
        Map<String, Object> end = new LinkedHashMap<>();
        end.put("type", "end");
        end.put("ending", "end_done");
        flow.add(end);
        definition.put("flow", flow);
        Map<String, Object> ending = new LinkedHashMap<>();
        ending.put("id", "end_done");
        ending.put("title", "感谢参与");
        ending.put("body", "你的回答已提交。");
        definition.put("endings", List.of(ending));
        return definition;
    }

    /**
     * 把模型的一道题转成协议题目，不带 id（起草和补题共用，AI-04、AI-26）。
     * takenCodes 是已经占用的变量名，生成的 code 会加进去；questionIds 是存在的研究问题编号，其他编号丢掉。
     * background 为 true 的作答题打上 background 标签，结论体检把它当作样本构成（ANA-19）。
     */
    public static Map<String, Object> toItem(Map<String, Object> source, Set<String> takenCodes, Set<String> questionIds, String model, String promptVersion) {
        return toItem(source, takenCodes.size() + 1, takenCodes, questionIds, model, promptVersion);
    }

    private static Map<String, Object> toItem(Map<String, Object> source, int index, Set<String> codes, Set<String> questionIds, String model, String promptVersion) {
        String type = String.valueOf(source.get("type"));
        Map<String, Object> item = new LinkedHashMap<>();
        String title = text(source.get("title"), "未填写题干");
        if (!"note".equals(type)) {
            item.put("code", uniqueCode(source.get("code"), index, codes));
        }
        item.put("type", type);
        item.put("title", title);
        if (Boolean.TRUE.equals(source.get("required")) && !"note".equals(type)) {
            item.put("required", true);
        }
        String visibleIf = text(source.get("visibleIf"), "");
        if (!visibleIf.isEmpty()) {
            item.put("visibleIf", visibleIf);
        }
        Map<String, Object> props = props(type, source);
        if (!props.isEmpty()) {
            item.put("props", props);
        }
        if (Boolean.TRUE.equals(source.get("background")) && !"note".equals(type)) {
            item.put("tags", new ArrayList<>(List.of(BACKGROUND_TAG)));
        }
        List<String> rq = new ArrayList<>();
        if (source.get("rq") instanceof List<?> list) {
            list.stream().map(String::valueOf).filter(questionIds::contains).distinct().forEach(rq::add);
        }
        if (!rq.isEmpty()) {
            item.put("rq", rq);
        }
        String why = text(source.get("whyAsked"), "");
        if (!why.isEmpty()) {
            item.put("whyAsked", why);
        }
        Map<String, Object> origin = new LinkedHashMap<>();
        origin.put("type", "ai_draft");
        origin.put("model", model);
        origin.put("promptVersion", promptVersion);
        origin.put("draftHash", hash(title));
        item.put("origin", origin);
        return item;
    }

    private static String uniqueCode(Object requested, int index, Set<String> codes) {
        String code = requested instanceof String text && CODE.matcher(text.trim()).matches() ? text.trim() : "Q" + index;
        String unique = code;
        for (int suffix = 2; !codes.add(unique); suffix++) {
            unique = code + "_" + suffix;
        }
        return unique;
    }

    private static Map<String, Object> props(String type, Map<String, Object> source) {
        Map<String, Object> props = new LinkedHashMap<>();
        switch (type) {
            case "single_choice", "multiple_choice" -> props.put("choices", options(source.get("options")));
            case "likert" -> {
                props.put("levels", 5);
                props.put("minLabel", "完全不同意");
                props.put("maxLabel", "完全同意");
            }
            case "matrix_single" -> {
                props.put("rows", rows(source.get("rows")));
                props.put("columns", columns());
            }
            case "consent" -> {
                props.put("agreeLabel", "同意并开始");
                props.put("declineLabel", "不同意");
            }
            default -> {
            }
        }
        return props;
    }

    private static List<Map<String, Object>> options(Object labels) {
        List<Map<String, Object>> options = new ArrayList<>();
        if (labels instanceof List<?> list) {
            int value = 1;
            for (Object label : list) {
                // 空白选项丢掉，否则填写端会出现没有文字的选项。
                String text = text(label, "");
                if (text.isEmpty()) {
                    continue;
                }
                Map<String, Object> option = new LinkedHashMap<>();
                option.put("value", String.valueOf(value++));
                option.put("label", text);
                options.add(option);
            }
        }
        return options;
    }

    private static List<Map<String, Object>> rows(Object labels) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (labels instanceof List<?> list) {
            char value = 'a';
            for (Object label : list) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("value", String.valueOf(value++));
                row.put("label", String.valueOf(label));
                rows.add(row);
            }
        }
        return rows;
    }

    private static List<Map<String, Object>> columns() {
        List<Map<String, Object>> columns = new ArrayList<>();
        for (int i = 0; i < MATRIX_COLUMNS.size(); i++) {
            Map<String, Object> column = new LinkedHashMap<>();
            column.put("value", String.valueOf(i + 1));
            column.put("label", MATRIX_COLUMNS.get(i));
            column.put("score", i + 1);
            columns.add(column);
        }
        return columns;
    }

    static String text(Object value, String fallback) {
        return value instanceof String text && !text.isBlank() ? text.trim() : fallback;
    }

    /** 和 CHK-20 使用同样的算法。 */
    public static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
