package com.wenqu.core.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 找出每个题组位于哪个随机分组的哪一组（AI-22）。写法检查把它告诉模型，
 * 对照版本之间措辞方向不同是研究设计，不该报成诱导。流程是树，分支和随机分组可以嵌套。
 * 只看 mode 为 assign 的随机分组；shuffle 只打乱顺序，每个人都会看到全部分支，不是不同版本。
 */
public final class RandomGroups {

    private RandomGroups() {
    }

    /** 题组 id → “随机分组「x」的「y」组”，嵌套时由外到内用“，”连接。不在任何分组里的题组不出现。 */
    public static Map<String, String> byBlock(Map<String, Object> definition) {
        Map<String, String> groups = new LinkedHashMap<>();
        walk(definition.get("flow"), new ArrayList<>(), groups);
        return groups;
    }

    private static void walk(Object flow, List<String> path, Map<String, String> groups) {
        if (!(flow instanceof List<?> nodes)) {
            return;
        }
        for (Object entry : nodes) {
            if (!(entry instanceof Map<?, ?> node)) {
                continue;
            }
            switch (String.valueOf(node.get("type"))) {
                case "block" -> {
                    if (!path.isEmpty() && node.get("block") instanceof String block) {
                        groups.putIfAbsent(block, String.join("，", path));
                    }
                }
                case "branch" -> {
                    walk(node.get("then"), path, groups);
                    walk(node.get("else"), path, groups);
                }
                case "randomizer" -> randomizer(node, path, groups);
                default -> {
                }
            }
        }
    }

    private static void randomizer(Map<?, ?> node, List<String> path, Map<String, String> groups) {
        boolean assign = "assign".equals(node.get("mode"));
        String name = firstText(node.get("label"), node.get("saveAs"), node.get("id"));
        if (!(node.get("arms") instanceof List<?> arms)) {
            return;
        }
        for (Object entry : arms) {
            if (!(entry instanceof Map<?, ?> arm)) {
                continue;
            }
            List<String> inner = new ArrayList<>(path);
            if (assign) {
                inner.add("随机分组「" + name + "」的「" + firstText(arm.get("label"), arm.get("value")) + "」组");
            }
            walk(arm.get("flow"), inner, groups);
        }
    }

    private static String firstText(Object... values) {
        for (Object value : values) {
            if (value instanceof String text && !text.isBlank()) {
                return text.trim();
            }
        }
        return "";
    }
}
