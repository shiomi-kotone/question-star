package com.wenqu.core.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** AI-26：补题候选在服务端的整理。期望值都是手写的。 */
class ItemSuggestionsTest {

    private static final String MODEL = "test-model";
    private static final String VERSION = "item-suggest-t";
    private static final Set<String> QUESTIONS = Set.of("rq1", "rq2");

    private static Map<String, Object> candidate(String code, String type, String title) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("code", code);
        item.put("type", type);
        item.put("title", title);
        item.put("required", false);
        item.put("options", List.of());
        item.put("rows", List.of());
        item.put("rq", List.of());
        item.put("whyAsked", "");
        item.put("background", false);
        item.put("reason", "补上缺口");
        return item;
    }

    private static Map<String, Object> with(Map<String, Object> item, String key, Object value) {
        item.put(key, value);
        return item;
    }

    private static ItemSuggestions.Prepared prepare(List<Map<String, Object>> sources, List<String> titles, Set<String> codes, String rq) {
        return ItemSuggestions.prepare(sources, titles, codes, QUESTIONS, rq, MODEL, VERSION);
    }

    private static ItemSuggestions.Prepared prepare(List<Map<String, Object>> sources) {
        return prepare(sources, List.of(), new HashSet<>(), null);
    }

    private static List<String> titles(ItemSuggestions.Prepared prepared) {
        return prepared.kept().stream().map(candidate -> (String) candidate.item().get("title")).toList();
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void disallowedTypesAndBlankTitlesAreRejected() {
        ItemSuggestions.Prepared prepared = prepare(List.of(
                candidate("甲", "consent", "我同意参与"),
                candidate("乙", "note", "一段说明"),
                candidate("丙", "rating_stars", "不存在的题型"),
                candidate("丁", "short_text", "   "),
                candidate("戊", "short_text", "保留的题")));

        assertThat(titles(prepared)).containsExactly("保留的题");
        assertThat(prepared.rejected()).isEqualTo(4);
    }

    @Test
    void titlesDuplicatingExistingOrEarlierCandidatesAreRejected() {
        ItemSuggestions.Prepared prepared = prepare(List.of(
                        candidate("甲", "short_text", "  你 每周 学习 几小时？ "),
                        candidate("乙", "short_text", "你最常用的工具是什么？"),
                        candidate("丙", "short_text", "你最常用的\t工具是什么？"),
                        candidate("丁", "short_text", "你还有什么建议？")),
                List.of("你每周学习几小时？"), new HashSet<>(), null);

        assertThat(titles(prepared)).containsExactly("你最常用的工具是什么？", "你还有什么建议？");
        assertThat(prepared.rejected()).isEqualTo(2);
    }

    @Test
    void codesAvoidExistingCodesAndEarlierCandidates() {
        Set<String> taken = new HashSet<>(List.of("时长", "时长_2", "渠道"));

        ItemSuggestions.Prepared prepared = prepare(List.of(
                        candidate("时长", "number", "题一"),
                        candidate("时长", "number", "题二"),
                        candidate("新题", "short_text", "题三")),
                List.of(), taken, null);

        assertThat(prepared.kept()).extracting(candidate -> candidate.item().get("code")).containsExactly("时长_3", "时长_4", "新题");
        assertThat(taken).containsExactlyInAnyOrder("时长", "时长_2", "渠道", "时长_3", "时长_4", "新题");
    }

    @Test
    void unknownRqIsDroppedAndTargetRqFillsTheGap() {
        ItemSuggestions.Prepared prepared = prepare(List.of(
                        with(candidate("甲", "short_text", "写了存在的编号"), "rq", List.of("rq2", "rq9")),
                        with(candidate("乙", "short_text", "只写了不存在的编号"), "rq", List.of("rq9")),
                        candidate("丙", "short_text", "没写编号"),
                        with(candidate("丁", "single_choice", "你的性别"), "background", true)),
                List.of(), new HashSet<>(), "rq1");

        List<Map<String, Object>> items = prepared.kept().stream().map(ItemSuggestions.Candidate::item).toList();
        assertThat(items.get(0)).containsEntry("rq", List.of("rq2"));
        assertThat(items.get(1)).containsEntry("rq", List.of("rq1"));
        assertThat(items.get(2)).containsEntry("rq", List.of("rq1"));
        // 背景题不用回答研究问题，不补。
        assertThat(items.get(3)).doesNotContainKey("rq");
    }

    @Test
    void withoutTargetRqNothingIsFilled() {
        Map<String, Object> item = prepare(List.of(candidate("甲", "short_text", "没写编号"))).kept().get(0).item();

        assertThat(item).doesNotContainKey("rq");
    }

    @Test
    void fullItemShapeWithBackgroundTagAndOrigin() {
        Map<String, Object> source = with(with(candidate("年级", "single_choice", " 你现在读几年级？ "), "options", List.of("大一", "大二")), "background", true);
        source.put("visibleIf", "{甲} = 1");
        source.put("whyAsked", "了解样本构成");

        ItemSuggestions.Candidate candidate = prepare(List.of(source)).kept().get(0);

        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("code", "年级");
        expected.put("type", "single_choice");
        expected.put("title", "你现在读几年级？");
        expected.put("props", Map.of("choices", List.of(Map.of("value", "1", "label", "大一"), Map.of("value", "2", "label", "大二"))));
        expected.put("tags", List.of("background"));
        expected.put("whyAsked", "了解样本构成");
        expected.put("origin", Map.of("type", "ai_draft", "model", MODEL, "promptVersion", VERSION, "draftHash", sha256("你现在读几年级？")));
        assertThat(candidate.item()).isEqualTo(expected);
        assertThat(candidate.item()).doesNotContainKeys("id", "visibleIf");
        assertThat(candidate.reason()).isEqualTo("补上缺口");
    }

    @Test
    void longReasonIsCutTo60Characters() {
        String reason = "缺".repeat(70);

        String kept = prepare(List.of(with(candidate("甲", "short_text", "题"), "reason", reason))).kept().get(0).reason();

        assertThat(kept).isEqualTo("缺".repeat(60));
    }
}
