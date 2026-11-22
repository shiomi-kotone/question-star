package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ResponseScopeTest {

    private static final Map<String, Object> COMPILED = Map.of("symbols", Map.of(
            "年级", Map.of("kind", "question", "shape", "scalar"),
            "满意度", Map.of("kind", "question", "shape", "scalar", "scores", Map.of("a", 5.0)),
            "场景", Map.of("kind", "question", "shape", "list"),
            "依赖度", Map.of("kind", "question", "shape", "map", "scores", Map.of("2", 2.0, "4", 4.0)),
            "备注", Map.of("kind", "question", "shape", "scalar")));

    @Test
    void normalizesAnswersLikeTheWalker() {
        Map<String, Object> scope = ResponseScope.of(COMPILED, Map.of(
                "年级", Map.of("value", "3", "text", "补充"),
                "满意度", "a",
                "场景", List.of(Map.of("value", "code"), "write"),
                "依赖度", Map.of("x", "2", "y", "4"),
                "备注", ""), Map.of(), Map.of());

        assertThat(scope).containsEntry("年级", "3")
                .containsEntry("满意度", 5.0)
                .containsEntry("场景", List.of("code", "write"))
                .containsEntry("依赖度", Map.of("x", 2.0, "y", 4.0));
    }

    @Test
    void emptyAndUnknownAnswersAreLeftOut() {
        Map<String, Object> scope = ResponseScope.of(COMPILED, Map.of("备注", "", "场景", List.of(), "没有这题", "x"), Map.of(), Map.of());

        assertThat(scope).isEmpty();
    }

    @Test
    void computedAndHiddenValuesAreKeptAsIs() {
        Map<String, Object> scope = ResponseScope.of(COMPILED, Map.of(), Map.of("实验分组", "A", "得分", 3.5), Map.of("来源", "微信"));

        assertThat(scope).containsEntry("实验分组", "A").containsEntry("得分", 3.5).containsEntry("来源", "微信");
    }

    @Test
    void missingColumnsAreTreatedAsEmpty() {
        assertThat(ResponseScope.of(COMPILED, null, null, null)).isEmpty();
    }
}
