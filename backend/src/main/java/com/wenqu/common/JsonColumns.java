package com.wenqu.common;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 实体用 String 存 JSON 列，这里集中做文本和通用结构的转换。 */
@Component
public class JsonColumns {

    private final JsonMapper json;

    public JsonColumns(JsonMapper json) {
        this.json = json;
    }

    public String write(Object value) {
        return json.writeValueAsString(value);
    }

    /** 读成指定的记录类型，比如模板的 facts。 */
    public <T> T readValue(String text, Class<T> type) {
        return json.readValue(text, type);
    }

    public JsonNode node(String text) {
        return text == null ? null : json.readTree(text);
    }

    public Map<String, Object> toMap(JsonNode node) {
        return castMap(json.treeToValue(node, Map.class));
    }

    /** 列为空时返回空表，调用方不用判断。 */
    public Map<String, Object> map(String text) {
        return text == null ? new java.util.LinkedHashMap<>() : castMap(json.readValue(text, Map.class));
    }

    public List<Object> list(String text) {
        return text == null ? new java.util.ArrayList<>() : castList(json.readValue(text, List.class));
    }

    /** 数据库里的时间没有时区，按本机时区转换成 UTC 时刻输出。 */
    public static Instant instant(LocalDateTime time) {
        return time == null ? null : time.atZone(ZoneId.systemDefault()).toInstant();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> castList(List<?> value) {
        return (List<Object>) value;
    }
}
