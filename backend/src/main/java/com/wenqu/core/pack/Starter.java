package com.wenqu.core.pack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 拼装起始内容用的小工具，生成的结构和问卷协议一致。 */
final class Starter {

    private final Map<String, Object> definition = new LinkedHashMap<>();
    private final List<Object> blocks = new ArrayList<>();
    private final List<Object> flow = new ArrayList<>();
    private final List<Object> endings = new ArrayList<>();

    Starter(String title, String kind, Map<String, Object> settings) {
        definition.put("protocolVersion", "1.0");
        definition.put("meta", map("title", title, "kind", kind, "language", "zh-CN"));
        definition.put("settings", settings);
    }

    Starter block(String id, String title, Object... items) {
        blocks.add(map("id", id, "title", title, "items", List.of(items)));
        return this;
    }

    Starter flow(Object... nodes) {
        flow.addAll(List.of(nodes));
        return this;
    }

    Starter ending(String id, String title, String body) {
        endings.add(map("id", id, "title", title, "body", body));
        return this;
    }

    Starter put(String key, Object value) {
        definition.put(key, value);
        return this;
    }

    Map<String, Object> build() {
        definition.put("blocks", List.copyOf(blocks));
        definition.put("flow", List.copyOf(flow));
        definition.put("endings", List.copyOf(endings));
        return definition;
    }

    static Map<String, Object> flowBlock(String block) {
        return map("type", "block", "block", block);
    }

    static Map<String, Object> flowEnd(String ending) {
        return map("type", "end", "ending", ending);
    }

    static Map<String, Object> note(String id, String text) {
        return map("id", id, "type", "note", "title", text);
    }

    /** 按顺序成对的键和值，保持插入顺序，方便读生成的 JSON。 */
    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }
}
