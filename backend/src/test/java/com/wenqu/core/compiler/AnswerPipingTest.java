package com.wenqu.core.compiler;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.survey.SurveyReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 答案引用（LOG-11）：题目文字里的 {变量名} 和表达式一样检查存在、在前面答过。 */
class AnswerPipingTest {

    private static final Map<String, Object> CHOICES = Map.of("choices", List.of(Map.of("value", "1", "label", "大一"), Map.of("value", "2", "label", "大二")));

    private static Map<String, Object> item(String id, String code, String type, String title, boolean required, Map<String, Object> props) {
        Map<String, Object> item = new LinkedHashMap<>(Map.of("id", id, "code", code, "type", type, "title", title, "required", required, "props", props));
        return item;
    }

    /** 第一页：年级（必答）、昵称（选答）、矩阵；第二页是被测的题。 */
    private static List<Diagnostic> compile(Map<String, Object> tested, boolean withVariable) {
        List<Map<String, Object>> first = new ArrayList<>(List.of(
                item("i1", "年级", "single_choice", "你的年级", true, CHOICES),
                item("i2", "昵称", "short_text", "昵称", false, Map.of()),
                item("i3", "依赖", "matrix_single", "依赖", true, Map.of("rows", List.of(Map.of("value", "a", "label", "先问 AI")),
                        "columns", List.of(Map.of("value", "1", "label", "不符合"), Map.of("value", "5", "label", "符合"))))));
        Map<String, Object> tree = new LinkedHashMap<>(Map.of(
                "protocolVersion", "1.0",
                "meta", Map.of("title", "引用测试"),
                "settings", Map.of(),
                "blocks", List.of(Map.of("id", "b1", "title", "一", "items", first), Map.of("id", "b2", "title", "二", "items", List.of(tested,
                        item("i9", "后面", "short_text", "后面的题", true, Map.of())))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "block", "block", "b2"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束"))));
        if (withVariable) {
            tree.put("variables", List.of(Map.of("name", "总分", "type", "number", "expr", "1")));
        }
        return new SurveyCompiler().compile(SurveyReader.read(tree), CompileOptions.defaults()).report().diagnostics().stream()
                .filter(diagnostic -> List.of("LOG-11", "CHK-04", "CHK-11", "CHK-02", "CHK-03").contains(diagnostic.code())).toList();
    }

    private static List<Diagnostic> compileTitle(String title) {
        return compile(item("i5", "被测", "short_text", title, true, Map.of()), true);
    }

    @Test
    void requiredEarlierAnswersAndMatrixRowsAreFine() {
        assertThat(compileTitle("你是{年级}的同学，你说“{依赖.a}”，原因是？")).isEmpty();
        // 双大括号是字面的大括号
        assertThat(compileTitle("格式写成 {{变量}}")).isEmpty();
        // 选项文字和说明也检查
        Map<String, Object> choice = item("i5", "被测", "single_choice", "为什么", true,
                Map.of("choices", List.of(Map.of("value", "1", "label", "因为{年级}课多"), Map.of("value", "2", "label", "其他"))));
        choice.put("description", "{不存在}");
        assertThat(compile(choice, false)).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isEqualTo("LOG-11");
            assertThat(diagnostic.location().field()).isEqualTo("description");
        });
    }

    @Test
    void wrongReferencesAreErrors() {
        assertThat(compileTitle("{没有这题}")).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isEqualTo("LOG-11");
            assertThat(diagnostic.message()).contains("不存在的题目“没有这题”").contains("{{ }}");
        });
        assertThat(compileTitle("{总分}")).singleElement().satisfies(diagnostic -> assertThat(diagnostic.message()).contains("计算变量"));
        assertThat(compileTitle("{被测}")).singleElement().satisfies(diagnostic -> assertThat(diagnostic.message()).contains("本题自己"));
        // 引用后面才答的题：走到这里时一定还没答
        assertThat(compileTitle("{后面}")).singleElement().satisfies(diagnostic -> assertThat(diagnostic.code()).isEqualTo("CHK-04"));
    }

    @Test
    void optionalAnswerWarnsAboutThePlaceholder() {
        assertThat(compileTitle("{昵称}，你好")).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isEqualTo("CHK-11");
            assertThat(diagnostic.severity()).isEqualTo(Diagnostic.Severity.WARNING);
            assertThat(diagnostic.message()).contains("显示“____”").doesNotContain("isEmpty");
        });
    }
}
