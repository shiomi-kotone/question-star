package com.wenqu.core.coding;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.coding.CodingAgreement.CodeAgreement;
import com.wenqu.core.coding.CodingAgreement.Decision;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 开放题编码（RSP-07、AI-15）：一致性和对模型输出的校验。κ 的期望值手算见各测试的注释。 */
class CodingTest {

    private static Decision d(Set<Long> ai, Set<Long> human) {
        return new Decision(ai, human);
    }

    /**
     * 10 条回答、两个编码：
     * 编码 1：a = 4，b = 1，c = 1，d = 4。po = 0.8，pe = 0.5·0.5 + 0.5·0.5 = 0.5，κ = 0.3 / 0.5 = 0.6。
     * 编码 2：a = 2，b = 0，c = 2，d = 6。po = 0.8，pe = 0.2·0.4 + 0.8·0.6 = 0.56，κ = 0.24 / 0.44 = 0.545。
     * 合计：a = 6，b = 1，c = 3，d = 10，n = 20。po = 0.8，pe = (7·9 + 13·11) / 400 = 0.515，κ = 0.285 / 0.485 = 0.588。
     */
    @Test
    void kappaPerCodeAndPooled() {
        List<Decision> decisions = List.of(
                d(Set.of(1L, 2L), Set.of(1L, 2L)), d(Set.of(1L, 2L), Set.of(1L, 2L)),
                d(Set.of(1L), Set.of(1L)), d(Set.of(1L), Set.of(1L)),
                d(Set.of(1L), Set.of()), d(Set.of(), Set.of(1L)),
                d(Set.of(), Set.of(2L)), d(Set.of(), Set.of(2L)),
                d(Set.of(), Set.of()), d(Set.of(), Set.of()));
        CodingAgreement.Result result = CodingAgreement.compute(List.of(1L, 2L), decisions);

        assertThat(result.answers()).isEqualTo(10);
        CodeAgreement first = result.codes().get(0);
        assertThat(first).isEqualTo(new CodeAgreement(1L, 4, 1, 1, 4, 0.6));
        assertThat(result.codes().get(1)).isEqualTo(new CodeAgreement(2L, 2, 0, 2, 6, 0.545));
        assertThat(result.kappa()).isEqualTo(0.588);
        assertThat(result.percent()).isEqualTo(80.0);
    }

    @Test
    void kappaIsUndefinedWhenBothSidesNeverVary() {
        // 两边都从没选过编码 3：pe = 0·0 + 1·1 = 1，κ 没有定义
        CodingAgreement.Result result = CodingAgreement.compute(List.of(3L), List.of(d(Set.of(), Set.of()), d(Set.of(), Set.of())));
        assertThat(result.codes().get(0).kappa()).isNull();
        assertThat(result.percent()).isEqualTo(100.0);
        // 没有可比的回答
        assertThat(CodingAgreement.compute(List.of(1L), List.of()).kappa()).isNull();
        assertThat(CodingAgreement.compute(List.of(1L), List.of()).percent()).isNull();
    }

    @Test
    void themesAreCleanedUp() {
        List<Map<String, Object>> themes = new ArrayList<>(List.of(
                Map.of("label", " 节省时间 ", "description", "提到效率"),
                Map.of("label", "节省时间", "description", "重复"),
                Map.of("label", "其他", "description", "不是主题"),
                Map.of("label", "担心抄袭", "description", "已经有了"),
                Map.of("label", "一个特别特别特别特别特别长的标签名字超过二十个字", "description", "太长"),
                Map.of("description", "没有标签")));
        for (int i = 0; i < 10; i++) {
            themes.add(Map.of("label", "主题" + i, "description", ""));
        }
        List<CodingSuggestions.Theme> cleaned = CodingSuggestions.themes(Map.of("themes", themes), Set.of("担心抄袭"));
        assertThat(cleaned).hasSize(CodingSuggestions.MAX_THEMES);
        assertThat(cleaned.get(0)).isEqualTo(new CodingSuggestions.Theme("节省时间", "提到效率"));
        assertThat(cleaned).extracting(CodingSuggestions.Theme::label).doesNotContain("其他", "担心抄袭").contains("主题0");
        assertThat(CodingSuggestions.themes("不是对象", Set.of())).isEmpty();
    }

    @Test
    void assignmentsKeepOnlySentIndicesAndKnownLabels() {
        Map<String, Object> data = Map.of("assignments", List.of(
                Map.of("index", 0, "codes", List.of("节省时间", "瞎编的", "节省时间")),
                Map.of("index", 1, "codes", List.of()),
                Map.of("index", 7, "codes", List.of("节省时间")),
                Map.of("index", 1.5, "codes", List.of("节省时间")),
                Map.of("codes", List.of("节省时间"))));
        Map<Integer, Set<String>> result = CodingSuggestions.assignments(data, 3, Set.of("节省时间", "担心抄袭"));
        assertThat(result).containsOnlyKeys(0, 1);
        assertThat(result.get(0)).containsExactly("节省时间");
        // 模型看过、认为不属于任何编码
        assertThat(result.get(1)).isEmpty();
    }

    @Test
    void payloadIsNumberedAndTruncated() {
        List<String> texts = new ArrayList<>();
        texts.add("  很好用  ");
        texts.add("长".repeat(CodingSuggestions.MAX_CHARS + 10));
        for (int i = 0; i < CodingSuggestions.MAX_ANSWERS + 5; i++) {
            texts.add("回答" + i);
        }
        List<Map<String, Object>> payload = CodingSuggestions.payload(texts);
        assertThat(payload).hasSize(CodingSuggestions.MAX_ANSWERS);
        assertThat(payload.get(0)).containsEntry("i", 0).containsEntry("text", "很好用");
        assertThat((String) payload.get(1).get("text")).hasSize(CodingSuggestions.MAX_CHARS + 1).endsWith("…");
    }

    /**
     * 6 条已复核回答：编码 1 被选 3 次（50.0%），编码 2 被选 1 次（1/6 = 16.7%），编码 3 被选 3 次（50.0%），
     * 一条都没选的 2 条。频数相同的 1 和 3 保持编码表顺序。
     */
    @Test
    void frequencyCountsReviewedAnswersOnly() {
        List<CodeFrequency.Code> codebook = List.of(new CodeFrequency.Code(1, "节省时间"), new CodeFrequency.Code(2, "担心"), new CodeFrequency.Code(3, "好懂"));
        CodeFrequency.Result result = CodeFrequency.of(codebook,
                List.of(Set.of(1L, 3L), Set.of(1L), Set.of(1L, 2L, 3L), Set.of(3L), Set.of(), Set.of()));
        assertThat(result.reviewed()).isEqualTo(6);
        assertThat(result.uncoded()).isEqualTo(2);
        assertThat(result.codes()).containsExactly(
                new CodeFrequency.Count(1, "节省时间", 3, 50.0),
                new CodeFrequency.Count(3, "好懂", 3, 50.0),
                new CodeFrequency.Count(2, "担心", 1, 16.7));
        // 还没有复核过的回答：占比为空
        assertThat(CodeFrequency.of(codebook, List.of()).codes()).allSatisfy(count -> assertThat(count.percent()).isNull());
    }
}
