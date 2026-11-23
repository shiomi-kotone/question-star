package com.wenqu.core.compiler;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 回声设置的检查（FIL-16）。 */
class EchoSettingsRuleTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String survey(String kind, String items) {
        return """
                {
                  "protocolVersion": "1.0",
                  "meta": {"title": "回声检查", "kind": "%s"},
                  "settings": {"echo": {"enabled": true, "minResponses": 30, "items": %s}},
                  "blocks": [{"id": "b1", "title": "第一页", "items": [
                    {"id": "i_sat", "code": "满意", "type": "single_choice", "title": "你对这门课满意吗？", "props": {"choices": [{"value": "1", "label": "满意"}, {"value": "2", "label": "不满意"}]}},
                    {"id": "i_text", "code": "建议", "type": "short_text", "title": "还有什么建议？"},
                    {"id": "i_att", "code": "注意", "type": "single_choice", "title": "这题请选第二项", "tags": ["attention-check"], "props": {"choices": [{"value": "x", "label": "一"}, {"value": "y", "label": "二"}]}},
                    {"id": "i_phq", "code": "c1", "type": "likert", "title": "临床量表题", "props": {"levels": 4},
                     "origin": {"type": "scale", "scaleId": "t-clinical", "scaleVersion": "1", "itemId": "c1", "textHash": "x"}}
                  ]}],
                  "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_ok"}],
                  "endings": [{"id": "end_ok", "title": "结束"}]
                }""".formatted(kind, items);
    }

    private static final ScaleDefinition CLINICAL = new ScaleDefinition("1.0", "t-clinical", "1", "instrument", true, Map.of("zh", "临床测试量表"), null,
            null, new ScaleDefinition.Audience("clinical", false), null, List.of(), List.of(), List.of(), null, null);
    private static final ScaleCatalog CATALOG = (id, version) -> Optional.ofNullable(id.equals("t-clinical") ? CLINICAL : null);

    @SuppressWarnings("unchecked")
    private static List<Diagnostic> fil16(String source) {
        CompileReport report = new SurveyCompiler().compile(SurveyReader.read((Map<String, Object>) JSON.readValue(source, Map.class)),
                CompileOptions.defaults().withScales(CATALOG)).report();
        return report.diagnostics().stream().filter(diagnostic -> diagnostic.code().equals("FIL-16")).toList();
    }

    @Test
    void choiceItemsPass() {
        assertThat(fil16(survey("survey", "[\"满意\"]"))).isEmpty();
    }

    @Test
    void textAttentionChecksClinicalScalesAndUnknownCodesAreRejected() {
        List<Diagnostic> found = fil16(survey("survey", "[\"建议\", \"注意\", \"c1\", \"没有\"]"));
        assertThat(found).extracting(Diagnostic::message).containsExactly(
                "“还有什么建议？”不能放进回声：回声只汇总选择题和量表题，不展示文字答案",
                "“这题请选第二项”是注意力检查题，放进回声会暴露正确答案",
                "“临床量表题”来自不允许向填写者反馈结果的量表（比如临床量表），不能放进回声",
                "回声里的“没有”不是问卷里的题");
        assertThat(found).extracting(Diagnostic::severity).containsOnly(Diagnostic.Severity.ERROR);
        assertThat(found.get(0).location().id()).isEqualTo("i_text");
    }

    @Test
    void emptySelectionAndResearchSurveysAreWarned() {
        assertThat(fil16(survey("survey", "[]"))).extracting(Diagnostic::message).containsExactly("回声还没有选要展示的题，提交后不会显示汇总");
        List<Diagnostic> research = fil16(survey("research", "[\"满意\"]"));
        assertThat(research).extracting(Diagnostic::message).containsExactly("研究问卷开启回声要谨慎：后来的填写者看到前面的汇总，可能改变自己的回答");
        assertThat(research.get(0).severity()).isEqualTo(Diagnostic.Severity.WARNING);
    }

    @Test
    @SuppressWarnings("unchecked")
    void disabledEchoIsNotChecked() {
        String source = survey("survey", "[\"建议\"]").replace("\"enabled\": true", "\"enabled\": false");
        assertThat(fil16(source)).isEmpty();
    }
}
