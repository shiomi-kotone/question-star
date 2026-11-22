package com.wenqu.core.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.compiler.CompileReport;
import com.wenqu.core.compiler.Diagnostic;
import com.wenqu.core.compiler.SurveyCompiler;
import com.wenqu.core.survey.SurveyReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AI-04：模型只决定内容，编号、流程、选项值由代码生成，题目来源都标记为 AI 草拟（CHK-20）。 */
class SurveyDraftConverterTest {

    private static final String MODEL = "test-model";
    private static final String VERSION = "survey-draft-t";

    private static Map<String, Object> item(String code, String type, String title) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("code", code);
        item.put("type", type);
        item.put("title", title);
        item.put("required", true);
        item.put("options", List.of());
        item.put("rows", List.of());
        item.put("visibleIf", "");
        item.put("rq", List.of());
        item.put("whyAsked", "");
        return item;
    }

    private static Map<String, Object> with(Map<String, Object> item, String key, Object value) {
        item.put(key, value);
        return item;
    }

    private static Map<String, Object> page(String title, List<Map<String, Object>> items) {
        Map<String, Object> page = new LinkedHashMap<>();
        page.put("title", title);
        page.put("items", items);
        return page;
    }

    private static Map<String, Object> draft(String kind, List<Map<String, Object>> questions, Map<String, Object>... pages) {
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("title", "学习情况调查");
        draft.put("description", "一段说明");
        draft.put("kind", kind);
        draft.put("researchQuestions", questions);
        draft.put("pages", Arrays.asList(pages));
        return draft;
    }

    /** 一份各题型齐全的研究问卷。 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> research() {
        return draft("research", List.of(Map.of("id", "rq1", "text", "问题一"), Map.of("id", "rq2", "text", "问题二")),
                page("知情同意", List.of(
                        item("", "note", "这是一段说明文字。"),
                        item("同意", "consent", "我同意参与本次调查"))),
                page("基本情况", List.of(
                        with(with(item("年级", "single_choice", "你现在读几年级？"), "options", List.of("大一", "大二", "大三")), "rq", List.of("rq1")),
                        with(item("用过", "yes_no", "你用过生成式工具吗？"), "rq", List.of("rq1")),
                        with(with(item("次数", "number", "你每周使用几次？"), "visibleIf", "{用过} = true"), "rq", List.of("rq2")),
                        with(with(item("场景", "multiple_choice", "你在哪些场景使用？"), "options", List.of("写作", "编程")), "rq", List.of("rq2")),
                        with(item("认可", "likert", "这类工具对我的学习有帮助。"), "rq", List.of("rq1")),
                        with(with(item("依赖", "matrix_single", "请判断下列说法"), "rows", List.of("第一行", "第二行", "第三行")), "rq", List.of("rq1")),
                        with(item("推荐", "nps", "你有多大可能推荐给同学？"), "rq", List.of("rq2")))));
    }

    private static Map<String, Object> convert(Map<String, Object> draft) {
        return SurveyDraftConverter.toDefinition(draft, MODEL, VERSION);
    }

    private static CompileReport compile(Map<String, Object> definition) {
        return new SurveyCompiler().compile(SurveyReader.read(definition), CompileOptions.defaults()).report();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object value) {
        return (List<Map<String, Object>>) value;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private static List<Map<String, Object>> items(Map<String, Object> definition) {
        List<Map<String, Object>> all = new ArrayList<>();
        list(definition.get("blocks")).forEach(block -> all.addAll(list(block.get("items"))));
        return all;
    }

    private static Map<String, Object> single(Map<String, Object>... items) {
        return items(convert(draft("survey", List.of(), page("页", Arrays.asList(items))))).get(0);
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Object> codes(Map<String, Object> definition) {
        return items(definition).stream().map(item -> item.get("code")).toList();
    }

    // ---------- 能编译 ----------

    @Test
    void convertedDraftCompiles() {
        CompileReport report = compile(convert(research()));

        assertThat(report.diagnostics().stream().filter(Diagnostic::isError).toList()).isEmpty();
        assertThat(report.canPublish()).isTrue();
    }

    // ---------- 编号和流程 ----------

    @Test
    void idsAndFlowAreGenerated() {
        Map<String, Object> definition = convert(research());

        assertThat(list(definition.get("blocks"))).extracting(block -> block.get("id")).containsExactly("b_1", "b_2");
        assertThat(items(definition)).extracting(item -> item.get("id"))
                .containsExactly("i_1", "i_2", "i_3", "i_4", "i_5", "i_6", "i_7", "i_8", "i_9");
        assertThat(definition.get("flow")).isEqualTo(List.of(
                Map.of("type", "block", "block", "b_1"),
                Map.of("type", "block", "block", "b_2"),
                Map.of("type", "end", "ending", "end_done")));
        assertThat(list(definition.get("endings"))).extracting(ending -> ending.get("id")).containsExactly("end_done");
    }

    @Test
    void metaAndSettingsAreFilled() {
        Map<String, Object> definition = convert(research());

        assertThat(definition).containsEntry("protocolVersion", "1.0");
        assertThat(map(definition.get("meta")))
                .containsEntry("title", "学习情况调查")
                .containsEntry("description", "一段说明")
                .containsEntry("kind", "research");
        assertThat(map(definition.get("settings"))).containsEntry("aiEnabled", true);
    }

    @Test
    void missingContentFallsBack() {
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("title", "   ");
        draft.put("kind", "unknown");
        draft.put("pages", List.of(Map.of("items", List.of(Map.of("type", "short_text", "code", "甲")))));

        Map<String, Object> definition = convert(draft);

        assertThat(map(definition.get("meta"))).containsEntry("title", "未命名问卷").containsEntry("kind", "survey").doesNotContainKey("description");
        assertThat(definition).doesNotContainKey("researchQuestions");
        assertThat(list(definition.get("blocks")).get(0)).containsEntry("title", "第 1 页");
        assertThat(items(definition).get(0)).containsEntry("title", "未填写题干");
    }

    @Test
    void emptyTextFieldsAreOmitted() {
        Map<String, Object> item = single(item("甲", "short_text", "题干"));

        assertThat(item).doesNotContainKeys("visibleIf", "rq", "whyAsked", "props");
    }

    @Test
    void visibleIfAndWhyAskedArePreserved() {
        Map<String, Object> item = single(with(with(item("甲", "short_text", "题干"), "visibleIf", " {乙} = 1 "), "whyAsked", "原因"));

        assertThat(item).containsEntry("visibleIf", "{乙} = 1").containsEntry("whyAsked", "原因");
    }

    // ---------- code ----------

    @Test
    void duplicateCodesGetSuffixes() {
        Map<String, Object> definition = convert(draft("survey", List.of(), page("页", List.of(
                item("满意度", "short_text", "题一"),
                item("满意度", "short_text", "题二"),
                item("满意度", "short_text", "题三")))));

        assertThat(codes(definition)).containsExactly("满意度", "满意度_2", "满意度_3");
    }

    @Test
    void suffixSkipsCodesAlreadyTaken() {
        Map<String, Object> definition = convert(draft("survey", List.of(), page("页", List.of(
                item("甲_2", "short_text", "题一"),
                item("甲", "short_text", "题二"),
                item("甲", "short_text", "题三")))));

        assertThat(codes(definition)).containsExactly("甲_2", "甲", "甲_3");
    }

    @Test
    void invalidCodesFallBackToQuestionNumber() {
        Map<String, Object> blankCode = item("x", "short_text", "题三");
        blankCode.remove("code");
        Map<String, Object> definition = convert(draft("survey", List.of(), page("页", List.of(
                item("1abc", "short_text", "题一"),
                item("有 空格", "short_text", "题二"),
                blankCode,
                item("", "short_text", "题四"),
                item("a-b", "short_text", "题五")))));

        assertThat(codes(definition)).containsExactly("Q1", "Q2", "Q3", "Q4", "Q5");
    }

    @Test
    void fallbackCodeUsesItemIndexAcrossPages() {
        Map<String, Object> definition = convert(draft("survey", List.of(),
                page("一", List.of(item("甲", "short_text", "题一"))),
                page("二", List.of(item("非法!", "short_text", "题二")))));

        assertThat(codes(definition)).containsExactly("甲", "Q2");
    }

    @Test
    void fallbackCodeAvoidsCollision() {
        Map<String, Object> definition = convert(draft("survey", List.of(), page("页", List.of(
                item("Q2", "short_text", "题一"),
                item("非法!", "short_text", "题二")))));

        assertThat(codes(definition)).containsExactly("Q2", "Q2_2");
    }

    @Test
    void noteHasNoCodeOrRequired() {
        Map<String, Object> note = single(item("随便写", "note", "说明文字"));

        assertThat(note).doesNotContainKeys("code", "required").containsEntry("type", "note");
    }

    // ---------- 研究问题 ----------

    @Test
    void unknownResearchQuestionsAreDropped() {
        Map<String, Object> definition = convert(draft("research", List.of(Map.of("id", "rq1", "text", "问题一")), page("页", List.of(
                with(item("甲", "short_text", "题一"), "rq", List.of("rq1", "rq9", "rq1")),
                with(item("乙", "short_text", "题二"), "rq", List.of("rq9"))))));

        assertThat(items(definition).get(0)).containsEntry("rq", List.of("rq1"));
        assertThat(items(definition).get(1)).doesNotContainKey("rq");
    }

    @Test
    void invalidAndDuplicateResearchQuestionIdsAreRemoved() {
        Map<String, Object> definition = convert(draft("research", List.of(
                Map.of("id", "rq1", "text", "问题一"),
                Map.of("id", "rq1", "text", "重复的问题"),
                Map.of("id", "9x", "text", "非法编号")),
                page("页", List.of(item("甲", "short_text", "题一")))));

        assertThat(definition.get("researchQuestions")).isEqualTo(List.of(Map.of("id", "rq1", "text", "问题一")));
    }

    // ---------- 来源 ----------

    @Test
    void everyItemIsMarkedAiDraftWithIndependentHash() {
        for (Map<String, Object> item : items(convert(research()))) {
            assertThat(map(item.get("origin"))).isEqualTo(Map.of(
                    "type", "ai_draft",
                    "model", MODEL,
                    "promptVersion", VERSION,
                    "draftHash", sha256((String) item.get("title"))));
        }
    }

    @Test
    void hashIsComputedOnTrimmedTitle() {
        assertThat(map(single(item("甲", "short_text", "  题干  ")).get("origin"))).containsEntry("draftHash", sha256("题干"));
    }

    private static List<Diagnostic> chk20(CompileReport report) {
        return report.diagnostics().stream().filter(diagnostic -> "CHK-20".equals(diagnostic.code())).toList();
    }

    @Test
    void untouchedDraftIsCountedByProvenanceCheck() {
        // 9 道题里 1 道说明不算作答题，所以是 8/8。
        List<Diagnostic> diagnostics = chk20(compile(convert(research())));

        assertThat(diagnostics).hasSize(1);
        assertThat(diagnostics.get(0).severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(diagnostics.get(0).message()).contains("100%", "8/8");
    }

    @Test
    void editingATitleLowersTheProvenanceCount() {
        Map<String, Object> definition = convert(research());
        items(definition).get(2).put("title", "改过的题干");

        assertThat(chk20(compile(definition)).get(0).message()).contains("7/8");
    }

    @Test
    void nonResearchSurveyOnlyGetsAHint() {
        List<Diagnostic> diagnostics = chk20(compile(convert(draft("survey", List.of(), page("页", List.of(item("甲", "short_text", "请写下你的建议")))))));

        assertThat(diagnostics).hasSize(1);
        assertThat(diagnostics.get(0).severity()).isEqualTo(Diagnostic.Severity.HINT);
    }

    // ---------- 题型属性 ----------

    @Test
    void matrixRowsAndColumnsAreGenerated() {
        Map<String, Object> props = map(single(with(item("依赖", "matrix_single", "请判断"), "rows", List.of("第一行", "第二行", "第三行"))).get("props"));

        assertThat(props.get("rows")).isEqualTo(List.of(
                Map.of("value", "a", "label", "第一行"),
                Map.of("value", "b", "label", "第二行"),
                Map.of("value", "c", "label", "第三行")));
        assertThat(props.get("columns")).isEqualTo(List.of(
                Map.of("value", "1", "label", "完全不符合", "score", 1),
                Map.of("value", "2", "label", "比较不符合", "score", 2),
                Map.of("value", "3", "label", "一般", "score", 3),
                Map.of("value", "4", "label", "比较符合", "score", 4),
                Map.of("value", "5", "label", "完全符合", "score", 5)));
    }

    @Test
    void choiceValuesAreSequentialStrings() {
        Map<String, Object> props = map(single(with(item("甲", "single_choice", "题干"), "options", List.of("是", "否"))).get("props"));

        assertThat(props.get("choices")).isEqualTo(List.of(Map.of("value", "1", "label", "是"), Map.of("value", "2", "label", "否")));
    }

    @Test
    void likertAndConsentGetFixedProps() {
        assertThat(map(single(item("甲", "likert", "题干")).get("props")))
                .containsEntry("levels", 5).containsEntry("minLabel", "完全不同意").containsEntry("maxLabel", "完全同意");
        assertThat(map(single(item("甲", "consent", "题干")).get("props")))
                .containsEntry("agreeLabel", "同意并开始").containsEntry("declineLabel", "不同意");
    }

    // ---------- 背景题 ----------

    @Test
    void backgroundItemsAreTagged() {
        Map<String, Object> definition = convert(draft("survey", List.of(), page("页", List.of(
                with(with(item("年级", "single_choice", "你现在读几年级？"), "options", List.of("大一", "大二")), "background", true),
                with(item("感受", "short_text", "你的感受"), "background", false),
                item("未写", "short_text", "没有写 background"),
                with(item("", "note", "说明文字"), "background", true)))));

        List<Map<String, Object>> items = items(definition);
        assertThat(items.get(0)).containsEntry("tags", List.of("background"));
        assertThat(items.get(1)).doesNotContainKey("tags");
        assertThat(items.get(2)).doesNotContainKey("tags");
        assertThat(items.get(3)).doesNotContainKey("tags");
    }

    @Test
    void backgroundItemWithoutRqPassesResearchQuestionCheck() {
        Map<String, Object> definition = convert(draft("research", List.of(Map.of("id", "rq1", "text", "问题一")), page("页", List.of(
                item("同意", "consent", "我同意参与"),
                with(with(item("年级", "single_choice", "你现在读几年级？"), "options", List.of("大一", "大二")), "background", true),
                with(item("感受", "short_text", "你的感受"), "rq", List.of("rq1"))))));

        List<Diagnostic> orphans = compile(definition).diagnostics().stream()
                .filter(diagnostic -> "RES-03".equals(diagnostic.code()) && "item".equals(diagnostic.location().kind()))
                .toList();
        assertThat(orphans).isEmpty();
    }

    @Test
    void blankOptionsAreDroppedAndValuesStayContiguous() {
        Map<String, Object> props = map(single(with(item("甲", "single_choice", "题干"), "options", List.of(" 是 ", "  ", "", "否"))).get("props"));

        assertThat(props.get("choices")).isEqualTo(List.of(Map.of("value", "1", "label", "是"), Map.of("value", "2", "label", "否")));
    }

    // ---------- toItem ----------

    @Test
    void toItemHasNoIdAndAddsItsCode() {
        java.util.Set<String> taken = new java.util.HashSet<>(List.of("满意度"));

        Map<String, Object> item = SurveyDraftConverter.toItem(with(item("满意度", "likert", "总体满意"), "rq", List.of("rq1", "rq9")),
                taken, java.util.Set.of("rq1"), MODEL, VERSION);

        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("code", "满意度_2");
        expected.put("type", "likert");
        expected.put("title", "总体满意");
        expected.put("required", true);
        expected.put("props", Map.of("levels", 5, "minLabel", "完全不同意", "maxLabel", "完全同意"));
        expected.put("rq", List.of("rq1"));
        expected.put("origin", Map.of("type", "ai_draft", "model", MODEL, "promptVersion", VERSION, "draftHash", sha256("总体满意")));
        assertThat(item).isEqualTo(expected);
        assertThat(taken).containsExactlyInAnyOrder("满意度", "满意度_2");
    }
}
