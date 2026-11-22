package com.wenqu.core.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.compiler.CompileReport;
import com.wenqu.core.compiler.Diagnostic;
import com.wenqu.core.compiler.SurveyCompiler;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.core.template.TemplateSanitizer.Finding;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 模板（MGT-13、MGT-14）：存为模板时的清理和个人信息检查、模板卡片上的信息、内置模板都能干净地编译。 */
class TemplateTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @SuppressWarnings("unchecked")
    private static Map<String, Object> resource(String name) throws IOException {
        try (InputStream in = TemplateTest.class.getResourceAsStream("/templates/" + name)) {
            return JSON.readValue(new String(in.readAllBytes(), StandardCharsets.UTF_8), LinkedHashMap.class);
        }
    }

    private static ScaleDefinition sus() throws IOException {
        return JSON.readValue(Files.readString(Path.of("..", "data", "scales", "public", "sus.json"), StandardCharsets.UTF_8), ScaleDefinition.class);
    }

    private static CompileReport compile(Map<String, Object> definition, ScaleCatalog catalog) {
        return new SurveyCompiler().compile(SurveyReader.read(definition), CompileOptions.defaults().withScales(catalog)).report();
    }

    @SuppressWarnings("unchecked")
    @Test
    void sanitizingRemovesInstanceDetailsButKeepsProvenance() {
        Map<String, Object> source = JSON.readValue("""
                {
                  "protocolVersion": "1.0",
                  "meta": {"title": "2026 秋 软件工程 课程反馈", "kind": "survey", "language": "zh-CN", "description": "有问题联系助教 ta.wang@example.edu.cn"},
                  "blocks": [{"id": "b1", "title": "第一页", "items": [
                    {"id": "i1", "code": "q1", "type": "single_choice", "title": "你满意吗？",
                     "classification": {"framework": "seeq", "status": "suggested"},
                     "origin": {"type": "ai_draft", "model": "m", "promptVersion": "p", "draftHash": "h"},
                     "props": {"choices": [{"value": "1", "label": "满意"}, {"value": "2", "label": "不满意，电话 13812345678"}]}},
                    {"id": "i2", "code": "q2", "type": "short_text", "title": "学号（如 20260001234567）",
                     "classification": {"framework": "seeq", "status": "confirmed"}},
                    {"id": "i3", "code": "s1", "type": "single_choice", "title": "I like it",
                     "origin": {"type": "scale", "scaleId": "x", "scaleVersion": "1", "itemId": "e1", "textHash": "abc"}}
                  ]}],
                  "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_ok"}],
                  "endings": [{"id": "end_ok", "title": "谢谢", "redirectUrl": "https://lab.example.edu.cn/thanks"}]
                }""", LinkedHashMap.class);

        TemplateSanitizer.Result result = TemplateSanitizer.sanitize(source, "课程反馈模板");
        Map<String, Object> definition = result.definition();

        assertThat(((Map<String, Object>) definition.get("meta")).get("title")).isEqualTo("课程反馈模板");
        assertThat(((List<Map<String, Object>>) definition.get("endings")).get(0)).doesNotContainKey("redirectUrl");
        List<Map<String, Object>> items = (List<Map<String, Object>>) ((List<Map<String, Object>>) definition.get("blocks")).get(0).get("items");
        // 没确认的 AI 归类去掉，确认过的留着；题目来源全部保留
        assertThat(items.get(0)).doesNotContainKey("classification").containsKey("origin");
        assertThat(items.get(1)).containsKey("classification");
        assertThat(((Map<String, Object>) items.get(2).get("origin")).get("textHash")).isEqualTo("abc");
        assertThat(result.report().removed()).containsExactly("结束页“谢谢”的跳转地址", "1 条还没确认的 AI 归类建议");

        // 个人信息只列出、打码，不自动删
        assertThat(result.report().findings()).extracting(Finding::where, Finding::kind, Finding::masked).containsExactly(
                org.assertj.core.groups.Tuple.tuple("问卷说明", "邮箱", "t***@example.edu.cn"),
                org.assertj.core.groups.Tuple.tuple("题目“你满意吗？”的选项", "手机号", "138****5678"),
                org.assertj.core.groups.Tuple.tuple("题目“学号（如 20260001234567）”的题干", "长串号码（可能是证件号或学号）", "20**********67"));
        assertThat(String.valueOf(definition)).contains("13812345678");

        // 原定义不受影响
        assertThat(((List<Map<String, Object>>) source.get("endings")).get(0)).containsKey("redirectUrl");
    }

    @Test
    void builtInTemplatesCompileWithoutErrorsOrWarnings() throws IOException {
        for (String name : List.of("course-feedback.json", "framing-experiment.json")) {
            CompileReport report = compile(resource(name), ScaleCatalog.EMPTY);
            assertThat(report.diagnostics()).as(name).filteredOn(diagnostic -> diagnostic.severity() != Diagnostic.Severity.HINT).isEmpty();
        }
    }

    @Test
    void factsAreDerivedFromTheDefinitionAndTheCompiler() throws IOException {
        Map<String, Object> experiment = resource("framing-experiment.json");
        SurveyDefinition survey = SurveyReader.read(experiment);
        TemplateFacts.Facts facts = TemplateFacts.of(survey, compile(experiment, ScaleCatalog.EMPTY));
        // 知情同意 1 + 年级 1 + 结果 4 = 6 道要作答的题；说明文字不算
        assertThat(facts.blocks()).isEqualTo(5);
        assertThat(facts.questions()).isEqualTo(6);
        assertThat(facts.features()).containsExactly("知情同意", "随机分组", "研究问题 1 个", "计算变量 1 个");
        assertThat(facts.minMinutes()).isNotNull();
        assertThat(facts.maxMinutes()).isGreaterThanOrEqualTo(facts.minMinutes());
        assertThat(facts.errors()).isZero();
        assertThat(facts.warnings()).isZero();

        TemplateFacts.Facts course = TemplateFacts.of(SurveyReader.read(resource("course-feedback.json")), compile(resource("course-feedback.json"), ScaleCatalog.EMPTY));
        assertThat(course.questions()).isEqualTo(9);
        assertThat(course.features()).containsExactly("计算变量 1 个", "回声");
    }

    @Test
    void scaleTemplatesUseTheLibraryTextVerbatim() throws IOException {
        ScaleDefinition sus = sus();
        Map<String, Object> intro = Map.of("id", "i_system", "code", "评价对象", "type", "short_text", "title", "你评价的是哪个系统或产品？", "required", true);
        Map<String, Object> definition = ScaleTemplate.build(sus, "系统可用性（SUS）", "用 SUS 原题评价一个系统。", List.of(intro));

        ScaleCatalog catalog = (id, version) -> Optional.ofNullable(id.equals(sus.id()) ? sus : null);
        CompileReport report = compile(definition, catalog);
        // 原题核对通过：量表完整，没有降级
        assertThat(report.scales()).singleElement().satisfies(use -> assertThat(use.status()).isEqualTo("intact"));
        assertThat(report.diagnostics()).filteredOn(diagnostic -> diagnostic.severity() != Diagnostic.Severity.HINT).isEmpty();

        TemplateFacts.Facts facts = TemplateFacts.of(SurveyReader.read(definition), report);
        assertThat(facts.questions()).isEqualTo(1 + sus.itemsOrEmpty().size());
        assertThat(facts.scales()).containsExactly(sus.name().getOrDefault("zh", sus.name().get("en")));

        // 只作参考的量表不能生成模板
        ScaleDefinition reference = JSON.readValue(JSON.writeValueAsString(sus).replace("\"embed\"", "\"reference_only\""), ScaleDefinition.class);
        assertThatThrownBy(() -> ScaleTemplate.build(reference, "x", "x", List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
