package com.wenqu.core.template;

import com.wenqu.core.compiler.ProvenanceRule;
import com.wenqu.core.scale.ScaleDefinition;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 从量表库生成模板（MGT-13）。题干、选项逐字取自量表定义，origin 带上原文的哈希，
 * 用模板建出的问卷发布前照样核对原题（SCL-05），没有一个字是手写或模型写的。
 */
public final class ScaleTemplate {

    private ScaleTemplate() {
    }

    /**
     * @param intro 放在量表前面的普通题，可以为空；题目由调用方给出
     */
    public static Map<String, Object> build(ScaleDefinition scale, String title, String description, List<Map<String, Object>> intro) {
        if (!scale.isInstrument() || scale.license() == null || !"embed".equals(scale.license().usage())) {
            throw new IllegalArgumentException("量表“" + scale.id() + "”不能内置使用");
        }
        String prefix = scale.abbreviation() != null && !scale.abbreviation().isBlank() ? scale.abbreviation().replaceAll("[^\\p{L}\\p{N}_]", "") : scale.id();
        List<Map<String, Object>> items = new ArrayList<>();
        for (ScaleDefinition.Item item : scale.itemsOrEmpty()) {
            String text = text(item.text());
            Map<String, Object> question = new LinkedHashMap<>();
            question.put("id", "i_" + prefix.toLowerCase() + "_" + item.id());
            question.put("code", prefix + "_" + item.id());
            question.put("type", "single_choice");
            question.put("title", text);
            question.put("required", true);
            question.put("props", Map.of("choices", choices(scale, item)));
            question.put("origin", Map.of("type", "scale", "scaleId", scale.id(), "scaleVersion", scale.version(), "itemId", item.id(),
                    "textHash", ProvenanceRule.hash(text)));
            items.add(question);
        }
        List<Map<String, Object>> blocks = new ArrayList<>();
        List<Map<String, Object>> flow = new ArrayList<>();
        if (intro != null && !intro.isEmpty()) {
            blocks.add(Map.of("id", "b_intro", "title", "基本信息", "items", intro));
            flow.add(Map.of("type", "block", "block", "b_intro"));
        }
        blocks.add(Map.of("id", "b_scale", "title", text(scale.name()), "items", items));
        flow.add(Map.of("type", "block", "block", "b_scale"));
        flow.add(Map.of("type", "end", "ending", "end_done"));

        Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("protocolVersion", "1.0");
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("title", title);
        meta.put("kind", "survey");
        meta.put("language", "zh-CN");
        meta.put("description", description);
        definition.put("meta", meta);
        definition.put("settings", Map.of("displayMode", "page", "showProgress", true, "anonymity", "confidential"));
        definition.put("blocks", blocks);
        definition.put("flow", flow);
        definition.put("endings", List.of(Map.of("id", "end_done", "title", "感谢参与", "body", "你的回答已提交。")));
        return definition;
    }

    private static List<Map<String, Object>> choices(ScaleDefinition scale, ScaleDefinition.Item item) {
        List<Map<String, Object>> choices = new ArrayList<>();
        scale.responseScalesOrEmpty().stream()
                .filter(responseScale -> responseScale.id().equals(item.responseScale()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("题目 " + item.id() + " 的选项组不存在"))
                .options()
                .forEach(option -> {
                    Map<String, Object> choice = new LinkedHashMap<>();
                    choice.put("value", String.valueOf(option.value()));
                    choice.put("label", text(option.label()));
                    if (option.score() != null) {
                        choice.put("score", option.score());
                    }
                    choices.add(choice);
                });
        return choices;
    }

    /** 和 ScaleIntegrityRule 取原文的规则一致：有中文用中文，没有用英文原文。 */
    private static String text(Map<String, String> text) {
        return text == null ? "" : text.getOrDefault("zh", text.getOrDefault("en", ""));
    }
}
