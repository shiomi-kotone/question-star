package com.wenqu.core.importing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 批量建题（EDT-12、EDT-13）。 */
class QuestionImportTest {

    @SuppressWarnings("unchecked")
    private static List<String> labels(Map<String, Object> item) {
        return ((List<Map<String, Object>>) ((Map<String, Object>) item.get("props")).get("choices")).stream()
                .map(choice -> (String) choice.get("label")).toList();
    }

    @Test
    void numberedQuestionsWithOptionsAndTags() {
        QuestionImport.Result result = QuestionImport.parseText("""
                1. 你目前的年级是？
                A. 大一
                B. 大二
                C. 大三
                2、你主要在哪些场景使用 AI？（多选）
                A.写作 B.编程 C.复习
                D. 其他（请注明）
                3) 说说你的感受（简答）（选答）
                （4）每天学习多少分钟？【数字】
                Q5. 你同意“AI 让学习更高效”吗？（量表）
                ○ 完全不同意
                ○ 不同意
                ○ 一般
                ○ 同意
                ○ 完全同意
                """);
        assertThat(result.warnings()).containsExactly("第 10 行的题是量表题，只保留两端的文字（完全不同意、完全同意）");
        List<Map<String, Object>> items = result.items();
        assertThat(items).extracting(item -> item.get("type"))
                .containsExactly("single_choice", "multiple_choice", "multi_line_text", "number", "likert");
        assertThat(items).extracting(item -> item.get("title"))
                .containsExactly("你目前的年级是？", "你主要在哪些场景使用 AI？", "说说你的感受", "每天学习多少分钟？", "你同意“AI 让学习更高效”吗？");
        assertThat(labels(items.get(0))).containsExactly("大一", "大二", "大三");
        assertThat(labels(items.get(1))).containsExactly("写作", "编程", "复习", "其他（请注明）");
        // “其他（请注明）”允许填写文字
        assertThat(items.get(1).toString()).contains("allowText=true");
        assertThat(items).extracting(item -> item.get("required")).containsExactly(true, true, false, true, true);
        assertThat(items.get(4).get("props")).isEqualTo(Map.of("levels", 5, "minLabel", "完全不同意", "maxLabel", "完全同意"));
    }

    @Test
    void unnumberedQuestionsSeparatedByBlankLinesAndInlineOptions() {
        QuestionImport.Result result = QuestionImport.parseText("""
                你的性别？A. 男 B. 女

                你最常用的 AI 工具是什么
                这道题写在两行里

                你是否用过 AI 写作业（是否）
                """);
        assertThat(result.items()).extracting(item -> item.get("title"))
                .containsExactly("你的性别？", "你最常用的 AI 工具是什么 这道题写在两行里", "你是否用过 AI 写作业");
        assertThat(labels(result.items().get(0))).containsExactly("男", "女");
        assertThat(result.items()).extracting(item -> item.get("type")).containsExactly("single_choice", "short_text", "yes_no");
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void problemsBecomeWarnings() {
        QuestionImport.Result result = QuestionImport.parseText("""
                A. 没有题目的选项
                1. 只有一个选项的单选（单选）
                A. 唯一
                2. 重复选项
                A. 是
                B. 是
                C. 否
                """);
        assertThat(result.warnings()).containsExactly(
                "第 1 行是选项，但前面没有题目，已跳过",
                "第 2 行的题是选择题但选项少于 2 个，改成单行文本，可以在编辑器里补选项",
                "第 2 行的题的题型不用选项，1 个选项没有导入",
                "第 4 行的题的选项“是”重复，只保留一个");
        assertThat(result.items()).extracting(item -> item.get("type")).containsExactly("short_text", "single_choice");
        assertThat(labels(result.items().get(1))).containsExactly("是", "否");
    }

    @Test
    void spreadsheetRows() {
        QuestionImport.Result result = QuestionImport.fromRows(List.of(
                List.of("题目", "题型", "选项", "必答", "变量名", "说明"),
                List.of("你的年级", "单选", "大一|大二|大三", "是", "grade", ""),
                List.of("用过哪些工具", "多选", "ChatGPT\n文心一言\n其他____", "否", "1bad", "可以多选"),
                List.of("", "", "", "", "", ""),
                List.of("建议", "奇怪的题型", "", "", "", "")));
        assertThat(result.items()).hasSize(3);
        assertThat(result.items().get(0)).containsEntry("type", "single_choice").containsEntry("code", "grade").containsEntry("required", true);
        assertThat(labels(result.items().get(0))).containsExactly("大一", "大二", "大三");
        assertThat(result.items().get(1)).containsEntry("type", "multiple_choice").containsEntry("required", false)
                .containsEntry("description", "可以多选").doesNotContainKey("code");
        assertThat(labels(result.items().get(1))).containsExactly("ChatGPT", "文心一言", "其他");
        assertThat(result.items().get(2)).containsEntry("type", "short_text");
        assertThat(result.warnings()).containsExactly(
                "第 3 行的变量名“1bad”只能用字母、数字和下划线（可以有中文），不能以数字开头，已改为自动生成",
                "第 5 行的题型“奇怪的题型”不认识，按有无选项判断");
        assertThat(QuestionImport.fromRows(List.of(List.of("名字", "选项"))).warnings()).singleElement().asString().contains("“题目”");
    }

    @Test
    void tooManyQuestionsAreCut() {
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= QuestionImport.MAX_ITEMS + 3; i++) {
            text.append(i).append(". 题目").append(i).append('\n');
        }
        QuestionImport.Result result = QuestionImport.parseText(text.toString());
        assertThat(result.items()).hasSize(QuestionImport.MAX_ITEMS);
        assertThat(result.warnings()).singleElement().asString().contains("后面的 3 题没有导入");
    }
}
