package com.wenqu.core.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.export.ResponseTable.Column;
import com.wenqu.core.export.ResponseTable.Response;
import com.wenqu.core.export.ResponseTable.Table;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** AI-13：访谈题导出正文一列、追问一列，原始值和显示文字两种模式一样。期望值手写。 */
class ResponseTableInterviewTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @SuppressWarnings("unchecked")
    private static final SurveyDefinition SURVEY = SurveyReader.read((Map<String, Object>) JSON.readValue("""
            {
              "protocolVersion": "1.0",
              "meta": {"title": "访谈导出", "kind": "research"},
              "settings": {},
              "blocks": [{"id": "b1", "title": "第一页", "items": [
                {"id": "i1", "code": "担忧", "type": "ai.interview", "title": "你最担心什么？", "props": {"goal": "了解担忧", "maxFollowUps": 2}}
              ]}],
              "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end"}],
              "endings": [{"id": "end", "title": "结束"}]
            }""", Map.class));

    private static Response response(long id, Object answer) {
        return new Response(id, "submitted", null, null, null, null, answer == null ? Map.of() : Map.of("担忧", answer), Map.of(), Map.of(), List.of());
    }

    private static Object cell(Table table, int row, String column) {
        int index = table.columns().stream().map(Column::name).toList().indexOf(column);
        return table.rows().get(row).get(index);
    }

    @Test
    void interviewHasTextAndFollowUpColumns() {
        Map<String, Object> answer = Map.of("text", "怕自己不思考了", "turns", List.of(
                Map.of("question", "能具体说说吗？", "answer", "写作业直接抄", "model", "m", "promptVersion", "interview-1"),
                Map.of("question", "这种情况多吗？", "answer", "", "model", "m", "promptVersion", "interview-1")));
        List<Response> responses = List.of(response(1, answer), response(2, "旧数据的纯文字"), response(3, Map.of("text", "没有追问", "turns", List.of())),
                response(4, null));
        for (boolean labels : List.of(false, true)) {
            Table table = ResponseTable.build(SURVEY, List.of(), responses, labels);
            List<String> names = table.columns().stream().map(Column::name).toList();
            assertThat(names.indexOf("担忧_追问")).isEqualTo(names.indexOf("担忧") + 1);
            assertThat(cell(table, 0, "担忧")).isEqualTo("怕自己不思考了");
            assertThat(cell(table, 0, "担忧_追问")).isEqualTo("问：能具体说说吗？\n答：写作业直接抄\n问：这种情况多吗？\n答：（跳过）");
            assertThat(cell(table, 1, "担忧")).isEqualTo("旧数据的纯文字");
            assertThat(cell(table, 1, "担忧_追问")).isNull();
            assertThat(cell(table, 2, "担忧")).isEqualTo("没有追问");
            assertThat(cell(table, 2, "担忧_追问")).isNull();
            assertThat(cell(table, 3, "担忧")).isNull();
            assertThat(cell(table, 3, "担忧_追问")).isNull();
        }
    }
}
