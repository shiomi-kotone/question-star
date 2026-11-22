package com.wenqu.core.pack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 场景包注册表（EXT-04）。按 meta.kind 找包，找不到时用调查包，旧问卷和未知类型照常能编辑、编译、发布。
 * 注册表不可变：{@link #with} 返回一个新的注册表，测试里加一个包不会影响别处。
 */
public final class ScenarioPacks {

    public static final String DEFAULT_KIND = SurveyPack.KIND;
    private static final Pattern KIND = Pattern.compile("^[a-z][a-z0-9-]*$");

    private final Map<String, ScenarioPack> packs;

    private ScenarioPacks(Map<String, ScenarioPack> packs) {
        this.packs = Collections.unmodifiableMap(packs);
    }

    /** 内置的三个包：调查（PKG-02）、研究（PKG-03、PKG-04）、测评（PKG-06）。 */
    public static ScenarioPacks builtIn() {
        return new ScenarioPacks(new LinkedHashMap<>()).with(new SurveyPack()).with(new ResearchPack()).with(new AssessmentPack());
    }

    public ScenarioPacks with(ScenarioPack pack) {
        if (!KIND.matcher(pack.kind()).matches()) {
            throw new IllegalArgumentException("场景包编号不合规：" + pack.kind());
        }
        if (packs.containsKey(pack.kind())) {
            throw new IllegalArgumentException("场景包编号重复：" + pack.kind());
        }
        Map<String, ScenarioPack> next = new LinkedHashMap<>(packs);
        next.put(pack.kind(), pack);
        return new ScenarioPacks(next);
    }

    /** kind 为空或没注册时返回调查包。 */
    public ScenarioPack find(String kind) {
        ScenarioPack pack = kind == null ? null : packs.get(kind);
        return pack != null ? pack : packs.get(DEFAULT_KIND);
    }

    public boolean contains(String kind) {
        return kind != null && packs.containsKey(kind);
    }

    public Collection<ScenarioPack> all() {
        return List.copyOf(new ArrayList<>(packs.values()));
    }
}
