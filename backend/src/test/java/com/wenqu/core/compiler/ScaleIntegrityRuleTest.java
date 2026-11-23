package com.wenqu.core.compiler;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.compiler.CompileReport.ScaleUse;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** SCL-05、SCL-06、SCL-07：原题被动过就降级，授权不允许时不能发布。量表是测试自拟的，不含任何真实题目。 */
class ScaleIntegrityRuleTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String Q1 = "测试题目甲";
    private static final String Q1_EN = "Test item one";
    private static final String Q2 = "测试题目乙";
    /** q3 只有英文，题干应该取 en。 */
    private static final String Q3_EN = "Test item three";

    private static final String SCALE = """
            {
              "schemaVersion": "1.0",
              "id": "t-scale",
              "version": "1",
              "kind": "instrument",
              "demo": true,
              "name": { "zh": "测试量表" },
              "license": { "category": "public_domain", "usage": "embed", "publicRepoAllowed": true },
              "audience": { "sensitivity": "neutral", "feedbackAllowed": true },
              "transcription": { "status": "not_applicable" },
              "responseScales": [{
                "id": "agree",
                "options": [
                  { "value": 1, "label": { "zh": "不同意" }, "score": 10 },
                  { "value": 2, "label": { "zh": "同意" }, "score": 20 }
                ]
              }],
              "dimensions": [{ "id": "d", "name": { "zh": "维度" } }],
              "items": [
                { "id": "q1", "text": { "zh": "测试题目甲", "en": "Test item one" }, "dimension": "d", "responseScale": "agree" },
                { "id": "q2", "text": { "zh": "测试题目乙" }, "dimension": "d", "responseScale": "agree" },
                { "id": "q3", "text": { "en": "Test item three" }, "dimension": "d", "responseScale": "agree" }
              ],
              "scoring": { "scores": [{
                "id": "total", "label": { "zh": "总分" }, "source": { "allItems": true },
                "aggregate": "mean", "missing": { "policy": "require_all" }
              }] }
            }""";

    private static final String CHOICES = """
            [{"value": "1", "label": "不同意"}, {"value": "2", "label": "同意"}]""";

    // ---------- 构造问卷 ----------

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 量表题。code 由 index 决定，所以 scaleItem 可以重复。 */
    private static String item(int index, String scaleItem, String title, String hash, String choices) {
        return """
                {"id": "i%d", "code": "c%d", "type": "single_choice", "title": "%s", "required": true,
                 "props": {"choices": %s},
                 "origin": {"type": "scale", "scaleId": "t-scale", "scaleVersion": "1", "itemId": "%s", "textHash": "%s"}}"""
                .formatted(index, index, title, choices, scaleItem, hash);
    }

    private static String item(int index, String scaleItem, String title) {
        return item(index, scaleItem, title, sha256(title), CHOICES);
    }

    private static String q1() {
        return item(1, "q1", Q1);
    }

    private static String q2() {
        return item(2, "q2", Q2);
    }

    private static String q3() {
        return item(3, "q3", Q3_EN);
    }

    private static String survey(List<String> items) {
        return """
                {"protocolVersion": "1.0", "meta": {"title": "测试问卷"},
                 "blocks": [{"id": "b", "title": "题组", "items": [%s]}],
                 "flow": [{"type": "block", "block": "b"}, {"type": "end", "ending": "end_ok"}],
                 "endings": [{"id": "end_ok", "title": "结束"}]}""".formatted(String.join(", ", items));
    }

    private static ScaleDefinition scale() {
        return JSON.readValue(SCALE, ScaleDefinition.class);
    }

    private static ScaleCatalog catalog(ScaleDefinition scale) {
        return (id, version) -> scale.id().equals(id) && scale.version().equals(version) ? Optional.of(scale) : Optional.empty();
    }

    @SuppressWarnings("unchecked")
    private static CompileReport compile(List<String> items, ScaleCatalog catalog) {
        return new SurveyCompiler()
                .compile(SurveyReader.read((Map<String, Object>) JSON.readValue(survey(items), Map.class)), CompileOptions.defaults().withScales(catalog))
                .report();
    }

    private static CompileReport compile(String... items) {
        return compile(List.of(items), catalog(scale()));
    }

    private static List<Diagnostic> diagnostics(CompileReport report, String code) {
        return report.diagnostics().stream().filter(diagnostic -> code.equals(diagnostic.code())).toList();
    }

    private static void assertDegraded(CompileReport report, String expectedIssue) {
        assertThat(report.scales()).hasSize(1);
        ScaleUse use = report.scales().get(0);
        assertThat(use.scaleId()).isEqualTo("t-scale");
        assertThat(use.status()).isEqualTo("degraded");
        assertThat(use.issues()).anyMatch(issue -> issue.contains(expectedIssue));
        assertThat(diagnostics(report, "SCL-05")).hasSize(1)
                .allMatch(diagnostic -> diagnostic.severity() == Diagnostic.Severity.WARNING);
        assertThat(report.canPublish()).isTrue();
    }

    // ---------- 完整 ----------

    @Test
    void completeUseIsIntact() {
        CompileReport report = compile(q1(), q2(), q3());

        assertThat(report.scales()).containsExactly(new ScaleUse("t-scale", "1", "测试量表", "intact", List.of()));
        assertThat(diagnostics(report, "SCL-05")).isEmpty();
        assertThat(report.canPublish()).isTrue();
    }

    @Test
    void reportTreeCarriesScaleStatus() {
        Map<String, Object> tree = compile(q1(), q2(), q3()).toTree();

        assertThat(tree.get("scales")).isEqualTo(List.of(Map.of("scaleId", "t-scale", "version", "1", "name", "测试量表", "status", "intact", "issues", List.of())));
    }

    @Test
    void surveyWithoutScalesHasNoScaleUse() {
        String plain = """
                {"id": "i1", "code": "c1", "type": "short_text", "title": "普通题干"}""";

        CompileReport report = compile(plain);

        assertThat(report.scales()).isEmpty();
        assertThat(diagnostics(report, "SCL-05")).isEmpty();
        assertThat(diagnostics(report, "SCL-07")).isEmpty();
    }

    // ---------- 降级 ----------

    static Stream<Arguments> degradedSurveys() {
        String changedText = "测试题目甲（改）";
        String labelChanged = """
                [{"value": "1", "label": "不赞成"}, {"value": "2", "label": "同意"}]""";
        String valueChanged = """
                [{"value": "1", "label": "不同意"}, {"value": "3", "label": "同意"}]""";
        String orderChanged = """
                [{"value": "2", "label": "同意"}, {"value": "1", "label": "不同意"}]""";
        String fewerChoices = """
                [{"value": "1", "label": "不同意"}]""";
        String extraChoice = """
                [{"value": "1", "label": "不同意"}, {"value": "2", "label": "同意"}, {"value": "3", "label": "其他"}]""";
        return Stream.of(
                Arguments.of("题干改了，哈希随之更新", List.of(item(1, "q1", changedText), q2(), q3()), "q1 的题干被修改了"),
                Arguments.of("题干改了，哈希还是原来的", List.of(item(1, "q1", changedText, sha256(Q1), CHOICES), q2(), q3()), "q1 的题干被修改了"),
                Arguments.of("题干没改，textHash 不符", List.of(item(1, "q1", Q1, sha256("别的文字"), CHOICES), q2(), q3()), "q1 的题干被修改了"),
                Arguments.of("有 zh 时用了 en 题干", List.of(item(1, "q1", Q1_EN), q2(), q3()), "q1 的题干被修改了"),
                Arguments.of("选项文字改动", List.of(item(1, "q1", Q1, sha256(Q1), labelChanged), q2(), q3()), "q1 的选项和原量表不一致"),
                Arguments.of("选项值改动", List.of(item(1, "q1", Q1, sha256(Q1), valueChanged), q2(), q3()), "q1 的选项和原量表不一致"),
                Arguments.of("选项顺序改动", List.of(item(1, "q1", Q1, sha256(Q1), orderChanged), q2(), q3()), "q1 的选项和原量表不一致"),
                Arguments.of("少了选项", List.of(item(1, "q1", Q1, sha256(Q1), fewerChoices), q2(), q3()), "q1 的选项和原量表不一致"),
                Arguments.of("多了选项", List.of(item(1, "q1", Q1, sha256(Q1), extraChoice), q2(), q3()), "q1 的选项和原量表不一致"),
                Arguments.of("缺题", List.of(q1(), q3()), "缺少题目 q2"),
                Arguments.of("重复题", List.of(q1(), q2(), q3(), item(4, "q1", Q1)), "题目 q1 重复出现"),
                Arguments.of("量表里不存在的题", List.of(q1(), q2(), q3(), item(4, "q9", "多出来的题")), "原量表里没有题目 q9"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("degradedSurveys")
    void changesDegradeTheScale(String name, List<String> items, String expectedIssue) {
        assertDegraded(compile(items, catalog(scale())), expectedIssue);
    }

    /** docs/量表格式.md 第六节：选项的值和计分值都要和原量表一致，否则降级。 */
    @Test
    void changedOptionScoreDegrades() {
        String scoreChanged = """
                [{"value": "1", "label": "不同意", "score": 99}, {"value": "2", "label": "同意", "score": 20}]""";

        assertDegraded(compile(item(1, "q1", Q1, sha256(Q1), scoreChanged), q2(), q3()), "q1 的选项和原量表不一致");
    }

    @Test
    void everyDifferenceIsListed() {
        List<String> issues = compile(item(1, "q1", "改过的题干"), q3()).scales().get(0).issues();

        assertThat(issues).hasSize(2);
        assertThat(String.join("\n", issues)).contains("q1", "q2");
    }

    @Test
    void scaleMissingFromLibraryIsDegraded() {
        assertDegraded(compile(List.of(q1(), q2(), q3()), ScaleCatalog.EMPTY), "量表库里没有这份量表");
    }

    @Test
    void otherVersionInLibraryCountsAsMissing() {
        ScaleDefinition other = JSON.readValue(SCALE.replace("\"version\": \"1\"", "\"version\": \"2\""), ScaleDefinition.class);

        assertDegraded(compile(List.of(q1(), q2(), q3()), catalog(other)), "1 版");
    }

    // ---------- 授权 ----------

    @ParameterizedTest
    @ValueSource(strings = {"reference_only", "excluded"})
    void onlyEmbeddableScalesCanBeUsed(String usage) {
        ScaleDefinition limited = JSON.readValue(SCALE.replace("\"usage\": \"embed\"", "\"usage\": \"" + usage + "\""), ScaleDefinition.class);

        CompileReport report = compile(new ArrayList<>(List.of(q1(), q2(), q3())), catalog(limited));

        assertThat(diagnostics(report, "SCL-07")).hasSize(1)
                .allMatch(diagnostic -> diagnostic.severity() == Diagnostic.Severity.ERROR);
        assertThat(report.canPublish()).isFalse();
    }

    // ---------- 题组指导语和署名 ----------

    /** 测试量表加上指导语（管 q2、q3）和条款要求的署名。 */
    @SuppressWarnings("unchecked")
    private static ScaleCatalog promptedCatalog() {
        Map<String, Object> tree = (Map<String, Object>) JSON.readValue(SCALE, Map.class);
        tree.put("prompts", List.of(Map.of("id", "p1", "text", Map.of("zh", "测试指导语"), "items", List.of("q2", "q3"))));
        ((Map<String, Object>) tree.get("license")).put("creditLine", "测试署名");
        return catalog(JSON.convertValue(tree, ScaleDefinition.class));
    }

    private static String note(int index, String part, String promptId, String title) {
        String prompt = promptId == null ? "" : ", \"promptId\": \"" + promptId + "\"";
        return """
                {"id": "n%d", "type": "note", "title": "%s",
                 "origin": {"type": "scale", "scaleId": "t-scale", "scaleVersion": "1", "part": "%s"%s}}""".formatted(index, title, part, prompt);
    }

    @Test
    void promptBeforeItsItemsAndCreditKeepTheScaleIntact() {
        CompileReport report = compile(List.of(q1(), note(1, "prompt", "p1", "测试指导语"), q2(), q3(), note(2, "credit", null, "测试署名")), promptedCatalog());
        assertThat(report.scales()).singleElement().satisfies(use -> assertThat(use.status()).isEqualTo("intact"));
        assertThat(diagnostics(report, "SCL-05")).isEmpty();
        assertThat(diagnostics(report, "SCL-07")).isEmpty();
    }

    @Test
    void missingChangedOrMisplacedPromptDegradesTheScale() {
        assertDegraded(compile(List.of(q1(), q2(), q3(), note(2, "credit", null, "测试署名")), promptedCatalog()), "题目 q2～q3 前面缺少原文的指导语");
        assertDegraded(compile(List.of(q1(), note(1, "prompt", "p1", "改过的指导语"), q2(), q3(), note(2, "credit", null, "测试署名")), promptedCatalog()),
                "指导语被修改了");
        assertDegraded(compile(List.of(q1(), q2(), note(1, "prompt", "p1", "测试指导语"), q3(), note(2, "credit", null, "测试署名")), promptedCatalog()),
                "没有放在这组题前面");
    }

    @Test
    void missingCreditOnlyWarns() {
        CompileReport report = compile(List.of(q1(), note(1, "prompt", "p1", "测试指导语"), q2(), q3()), promptedCatalog());
        assertThat(report.scales()).singleElement().satisfies(use -> assertThat(use.status()).isEqualTo("intact"));
        assertThat(diagnostics(report, "SCL-07")).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.severity()).isEqualTo(Diagnostic.Severity.WARNING);
            assertThat(diagnostic.message()).contains("测试署名");
        });
        assertThat(report.canPublish()).isTrue();
    }
}
