package com.wenqu.template;

import com.wenqu.common.JsonColumns;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.template.ScaleTemplate;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 内置模板（MGT-13）。两份写在 resources/templates 里，题目是项目自己写的示例；
 * SUS 那份在第一次用到时从量表库生成，题干和选项逐字取自量表定义（{@link ScaleTemplate}），量表库里没有就不提供。
 */
@Component
public class BuiltInTemplates {

    public static final String PREFIX = "builtin:";
    private static final List<String> FILES = List.of("course-feedback", "framing-experiment");
    private static final String SUS_ID = "sus";
    private static final String SUS_VERSION = "1";

    /** 一个内置模板：key、名称、说明、类型、定义。 */
    public record BuiltIn(String key, String name, String description, String kind, Map<String, Object> definition) {}

    private final JsonColumns json;
    private final ScaleCatalog scales;
    private volatile List<BuiltIn> cached;

    public BuiltInTemplates(JsonColumns json, ScaleCatalog scales) {
        this.json = json;
        this.scales = scales;
    }

    public List<BuiltIn> all() {
        List<BuiltIn> list = cached;
        if (list == null) {
            list = load();
            // 量表库还没导入时不缓存，导入后下一次就能看到 SUS 模板。
            if (list.size() == FILES.size() + 1) {
                cached = list;
            }
        }
        return list;
    }

    public Optional<BuiltIn> find(String key) {
        return all().stream().filter(builtIn -> builtIn.key().equals(key)).findFirst();
    }

    private List<BuiltIn> load() {
        List<BuiltIn> list = new ArrayList<>();
        for (String file : FILES) {
            Map<String, Object> definition = read(file);
            list.add(of(PREFIX + file, definition));
        }
        scales.find(SUS_ID, SUS_VERSION).ifPresent(sus -> {
            Map<String, Object> intro = Map.of("id", "i_system", "code", "评价对象", "type", "short_text", "title", "你评价的是哪个系统或产品？", "required", true);
            Map<String, Object> definition = ScaleTemplate.build(sus, "系统可用性量表（SUS）",
                    "用 SUS 的 10 道原题评价一个系统或产品的可用性。题目是英文原文，没有授权的中文版，不能自行翻译；改动题目会降级为参照框架。",
                    List.of(intro));
            list.add(of(PREFIX + SUS_ID, definition));
        });
        return List.copyOf(list);
    }

    @SuppressWarnings("unchecked")
    private static BuiltIn of(String key, Map<String, Object> definition) {
        Map<String, Object> meta = (Map<String, Object>) definition.get("meta");
        return new BuiltIn(key, String.valueOf(meta.get("title")), meta.get("description") == null ? null : String.valueOf(meta.get("description")),
                String.valueOf(meta.get("kind")), definition);
    }

    private Map<String, Object> read(String file) {
        try (InputStream in = new ClassPathResource("templates/" + file + ".json").getInputStream()) {
            return json.map(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("读不到内置模板 " + file, e);
        }
    }
}
