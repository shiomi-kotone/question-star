package com.wenqu.core.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/** 用一份已保存的答卷构造表达式的取值范围，答卷筛选和按条件统计（ANA-07）用它，取值规则和 SurveyWalker 相同。 */
public final class ResponseScope {

    private ResponseScope() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> of(Map<String, Object> compiled, Map<String, Object> answers, Map<String, Object> computed, Map<String, Object> hidden) {
        Map<String, Map<String, Object>> symbols = (Map<String, Map<String, Object>>) compiled.get("symbols");
        Map<String, Object> scope = new LinkedHashMap<>();
        if (hidden != null) {
            scope.putAll(hidden);
        }
        if (answers != null) {
            answers.forEach((code, raw) -> {
                Object value = SurveyWalker.normalize(raw, symbols.get(code));
                if (value != null) {
                    scope.put(code, value);
                }
            });
        }
        if (computed != null) {
            scope.putAll(computed);
        }
        return scope;
    }
}
