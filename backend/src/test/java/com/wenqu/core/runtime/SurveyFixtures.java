package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.compiler.SurveyCompiler;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** 运行时测试共用：用 JSON 写问卷，走真实编译器得到编译产物。 */
final class SurveyFixtures {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 6 个字，读题正好 1 秒。 */
    static final String SIX = "一二三四五六";

    private SurveyFixtures() {
    }

    record Built(SurveyDefinition survey, Map<String, Object> compiled) {
        SurveyWalker.Result walk(Map<String, Object> answers) {
            return SurveyWalker.walk(compiled, new SurveyWalker.Input(answers, Map.of(), Map.of()));
        }
    }

    @SuppressWarnings("unchecked")
    static Built build(String source) {
        SurveyDefinition survey = SurveyReader.read((Map<String, Object>) JSON.readValue(source, Map.class));
        SurveyCompiler.Result result = new SurveyCompiler().compile(survey, CompileOptions.defaults());
        assertThat(result.compiled()).as("问卷应该能编译通过：%s", result.report().diagnostics()).isNotNull();
        return new Built(survey, result.compiled());
    }

    static String seq(List<String> parts) {
        return "[" + String.join(", ", parts) + "]";
    }

    static String seq(String... parts) {
        return seq(List.of(parts));
    }

    static String quoted(String text) {
        return JSON.writeValueAsString(text);
    }

    static String field(String name, String expression) {
        return "\"" + name + "\": " + quoted(expression);
    }

    static String titled(String id, String type, String title, boolean required, String... fields) {
        String extra = fields.length == 0 ? "" : ", " + String.join(", ", fields);
        return "{\"id\": \"%s\", \"code\": \"%s\", \"type\": \"%s\", \"title\": %s, \"required\": %s%s}"
                .formatted(id, id, type, quoted(title), required, extra);
    }

    static String item(String id, String type, boolean required, String... fields) {
        return titled(id, type, SIX, required, fields);
    }

    static String props(String body) {
        return "\"props\": {" + body + "}";
    }

    static String choiceList(String... values) {
        List<String> options = new ArrayList<>();
        for (String value : values) {
            options.add("{\"value\": \"%s\", \"label\": \"%s\"}".formatted(value, value));
        }
        return "\"choices\": " + seq(options);
    }

    static String choices(String... values) {
        return props(choiceList(values));
    }

    /** rows 和 columns 是 value，列的 value 同时作为标签。 */
    static String matrixProps(List<String> rows, List<String> columns) {
        List<String> rowList = new ArrayList<>();
        rows.forEach(row -> rowList.add("{\"value\": \"%s\", \"label\": \"%s\"}".formatted(row, row)));
        List<String> columnList = new ArrayList<>();
        columns.forEach(column -> columnList.add("{\"value\": \"%s\", \"label\": \"%s\"}".formatted(column, column)));
        return props("\"rows\": " + seq(rowList) + ", \"columns\": " + seq(columnList));
    }

    static String block(String id, List<String> items) {
        return "{\"id\": \"%s\", \"title\": \"题组\", \"items\": %s}".formatted(id, seq(items));
    }

    static String blockIf(String id, String visibleIf, List<String> items) {
        return "{\"id\": \"%s\", \"title\": \"题组\", %s, \"items\": %s}".formatted(id, field("visibleIf", visibleIf), seq(items));
    }

    static String flowBlock(String id) {
        return "{\"type\": \"block\", \"block\": \"%s\"}".formatted(id);
    }

    static String flowEnd() {
        return "{\"type\": \"end\", \"ending\": \"end_ok\"}";
    }

    static String survey(String blocks, String flow) {
        return """
                {
                  "protocolVersion": "1.0",
                  "meta": {"title": "测试问卷"},
                  "settings": {},
                  "blocks": %s,
                  "flow": %s,
                  "endings": [{"id": "end_ok", "title": "结束"}]
                }""".formatted(blocks, flow);
    }

    /** 单题组问卷。 */
    static String one(List<String> items) {
        return survey(seq(block("b1", items)), seq(flowBlock("b1"), flowEnd()));
    }

    static String one(String... items) {
        return one(List.of(items));
    }

    /** 按顺序走多个题组。 */
    static String pages(String... blocks) {
        List<String> flow = new ArrayList<>();
        for (int i = 1; i <= blocks.length; i++) {
            flow.add(flowBlock("b" + i));
        }
        flow.add(flowEnd());
        return survey(seq(blocks), seq(flow));
    }
}
