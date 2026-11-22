package com.wenqu.core.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.export.ResponseTable.Column;
import com.wenqu.core.export.ResponseTable.Flag;
import com.wenqu.core.export.ResponseTable.Response;
import com.wenqu.core.export.ResponseTable.Table;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** RPT-01 导出表的列和值。期望值都是对着问卷手写的，不取被测代码的输出。 */
class ResponseTableTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** effort = e1、e2（反向，1～5），取均值。 */
    private static final ScaleDefinition SCALE = JSON.readValue("""
            {
              "schemaVersion": "1.0", "id": "t-export", "version": "1", "kind": "instrument", "demo": true,
              "name": { "zh": "测试量表" }, "abbreviation": "TU",
              "license": { "category": "public_domain", "usage": "embed", "publicRepoAllowed": true },
              "audience": { "sensitivity": "neutral", "feedbackAllowed": true },
              "transcription": { "status": "not_applicable" },
              "responseScales": [{ "id": "five", "options": [
                { "value": 1, "label": { "zh": "1" } }, { "value": 2, "label": { "zh": "2" } },
                { "value": 3, "label": { "zh": "3" } }, { "value": 4, "label": { "zh": "4" } },
                { "value": 5, "label": { "zh": "5" } }
              ] }],
              "dimensions": [{ "id": "effort", "name": { "zh": "努力" } }],
              "items": [
                { "id": "e1", "text": { "zh": "占位一" }, "dimension": "effort", "responseScale": "five" },
                { "id": "e2", "text": { "zh": "占位二" }, "dimension": "effort", "responseScale": "five", "reverse": true }
              ],
              "scoring": { "scores": [
                { "id": "effort", "label": { "zh": "努力" }, "source": { "dimension": "effort" }, "aggregate": "mean", "missing": { "policy": "require_all" } }
              ] }
            }""", ScaleDefinition.class);

    @SuppressWarnings("unchecked")
    private static final SurveyDefinition SURVEY = SurveyReader.read((Map<String, Object>) JSON.readValue("""
            {
              "protocolVersion": "1.0",
              "meta": {"title": "导出测试", "kind": "research"},
              "settings": {},
              "hiddenFields": [{"name": "渠道", "source": "url"}],
              "blocks": [{"id": "b1", "title": "第一页", "items": [
                {"id": "c1", "code": "同意", "type": "consent", "title": "是否同意参加？"},
                {"id": "q1", "code": "性别", "type": "single_choice", "title": "你的性别",
                 "props": {"choices": [{"value": "m", "label": "男"}, {"value": "f", "label": "女"}, {"value": "o", "label": "其他", "allowText": true}]}},
                {"id": "q2", "code": "爱好", "type": "multiple_choice", "title": "你的爱好",
                 "props": {"choices": [{"value": "r", "label": "阅读"}, {"value": "s", "label": "运动"}, {"value": "x", "label": "其他", "allowText": true}]}},
                {"id": "q3", "code": "满意度", "type": "matrix_single", "title": "食堂满意度",
                 "props": {"rows": [{"value": "food", "label": "饭菜"}, {"value": "env", "label": "环境"}],
                           "columns": [{"value": "1", "label": "不满意"}, {"value": "2", "label": "一般"}, {"value": "3", "label": "满意"}]}},
                {"id": "n1", "code": "说明", "type": "note", "title": "下面是基本信息"},
                {"id": "q4", "code": "年龄", "type": "number", "title": "你的年龄"},
                {"id": "q5", "code": "建议", "type": "short_text", "title": "你的建议"},
                {"id": "q6", "code": "住校", "type": "yes_no", "title": "是否住校", "props": {"yesLabel": "住", "noLabel": "不住"}},
                {"id": "s1", "code": "努力甲", "type": "likert", "title": "占位一", "props": {"levels": 5},
                 "origin": {"type": "scale", "scaleId": "t-export", "scaleVersion": "1", "itemId": "e1", "textHash": "x"}},
                {"id": "s2", "code": "努力乙", "type": "likert", "title": "占位二", "props": {"levels": 5},
                 "origin": {"type": "scale", "scaleId": "t-export", "scaleVersion": "1", "itemId": "e2", "textHash": "x"}}
              ]}],
              "flow": [
                {"type": "randomizer", "id": "r1", "mode": "assign", "saveAs": "组别",
                 "arms": [{"value": "A", "label": "对照组", "flow": []}, {"value": "B", "label": "实验组", "flow": []}]},
                {"type": "block", "block": "b1"},
                {"type": "end", "ending": "end"}
              ],
              "endings": [{"id": "end", "title": "结束"}]
            }""", Map.class));

    private static final LocalDateTime START = LocalDateTime.of(2026, 11, 1, 9, 0, 0);
    private static final LocalDateTime SUBMIT = LocalDateTime.of(2026, 11, 1, 9, 10, 0);
    private static final LocalDateTime LATE = LocalDateTime.of(2026, 11, 2, 23, 59, 59);

    private static Response full() {
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("同意", true);
        answers.put("性别", Map.of("value", "o", "text", "不便透露"));
        answers.put("爱好", List.of("r", Map.of("value", "x", "text", "下棋")));
        answers.put("满意度", Map.of("food", "3", "env", "1"));
        answers.put("年龄", 20);
        answers.put("建议", "=SUM(A1)");
        answers.put("住校", false);
        answers.put("努力甲", 4);
        answers.put("努力乙", 2);
        return new Response(101, "flagged", START, SUBMIT, 600_400L, "课堂二维码", answers, Map.of("组别", "B"), Map.of("渠道", "wx"),
                List.of(new Flag("SEC-03", "作答过快"), new Flag("SEC-05", "注意力题答错了")));
    }

    /** 只答了两题、还没提交的答卷：没答的题都是缺失（null）。 */
    private static Response sparse() {
        return new Response(102, "in_progress", LATE, null, null, null, Map.of("性别", "m", "满意度", Map.of("food", "2")), Map.of(), Map.of(), List.of());
    }

    @Test
    void columnsFollowTheSurveyInOrder() {
        Table table = ResponseTable.build(SURVEY, List.of(SCALE), List.of(), false);
        assertThat(table.columns()).extracting(Column::name).containsExactly(
                "答卷编号", "状态", "开始时间", "提交时间", "用时（秒）", "投放链接",
                "渠道", "组别",
                "同意", "性别", "性别_其他", "爱好", "爱好_其他", "满意度.food", "满意度.env", "年龄", "建议", "住校", "努力甲", "努力乙",
                "TU.effort", "质量标记");
        assertThat(table.rows()).isEmpty();
        Column matrixRow = table.columns().get(13);
        assertThat(matrixRow.title()).isEqualTo("食堂满意度 - 饭菜");
        assertThat(matrixRow.values()).isEqualTo("1=不满意；2=一般；3=满意");
        assertThat(table.columns().get(17).values()).isEqualTo("true=住；false=不住");
        assertThat(table.columns().get(7).values()).isEqualTo("A=对照组；B=实验组");
        assertThat(table.columns().get(20).title()).isEqualTo("测试量表 - 努力");
    }

    @Test
    void rawValuesKeepOptionValuesAndNumbers() {
        Table table = ResponseTable.build(SURVEY, List.of(SCALE), List.of(full(), sparse()), false);
        // 量表：e1 = 4，e2 = 2 反向后 1 + 5 - 2 = 4，均值 4。用时 600.4 秒四舍五入为 600。
        assertThat(table.rows().get(0)).containsExactly(
                101L, "flagged", START, SUBMIT, 600L, "课堂二维码",
                "wx", "B",
                "true", "o", "不便透露", "r;x", "下棋", 3L, 1L, 20L, "=SUM(A1)", "false", 4L, 2L,
                4.0, "SEC-03;SEC-05");
        assertThat(table.rows().get(1)).containsExactly(
                102L, "in_progress", LATE, null, null, null,
                null, null,
                null, "m", null, null, null, 2L, null, null, null, null, null, null,
                null, null);
    }

    @Test
    void labelModeUsesDisplayText() {
        Table table = ResponseTable.build(SURVEY, List.of(SCALE), List.of(full(), sparse()), true);
        assertThat(table.rows().get(0)).containsExactly(
                101L, "可疑", START, SUBMIT, 600L, "课堂二维码",
                "wx", "实验组",
                "同意", "其他", "不便透露", "阅读;其他", "下棋", "满意", "不满意", 20L, "=SUM(A1)", "不住", 4L, 2L,
                4.0, "作答过快;注意力题答错了");
        assertThat(table.rows().get(1)).containsExactly(
                102L, "进行中", LATE, null, null, null,
                null, null,
                null, "男", null, null, null, "一般", null, null, null, null, null, null,
                null, null);
    }

    @Test
    void incompleteScaleAnswersLeaveTheScoreEmpty() {
        Response half = new Response(103, "submitted", START, SUBMIT, 1000L, null, Map.of("努力甲", 5), Map.of(), Map.of(), List.of());
        Table table = ResponseTable.build(SURVEY, List.of(SCALE), List.of(half), false);
        // require_all：只答了 e1，分数缺失。
        assertThat(table.rows().get(0).get(20)).isNull();
        assertThat(table.rows().get(0).get(4)).isEqualTo(1L);
    }

    @Test
    void withoutScalesThereAreNoScoreColumns() {
        Table table = ResponseTable.build(SURVEY, List.of(), List.of(), false);
        assertThat(table.columns()).extracting(Column::name).doesNotContain("TU.effort").endsWith("努力乙", "质量标记");
    }

    @Test
    void scalarNormalizesNumbers() {
        assertThat(ResponseTable.scalar(20)).isEqualTo(20L);
        assertThat(ResponseTable.scalar(4.0)).isEqualTo(4L);
        assertThat(ResponseTable.scalar(20.5)).isEqualTo(20.5);
        assertThat(ResponseTable.scalar(true)).isEqualTo("true");
        assertThat(ResponseTable.optionScalar("3")).isEqualTo(3L);
        assertThat(ResponseTable.optionScalar("-1")).isEqualTo(-1L);
        assertThat(ResponseTable.optionScalar("2.5")).isEqualTo(2.5);
        // 有前导零的值不是规整的数字，保留文字，否则 "01" 和 "1" 会混在一起。
        assertThat(ResponseTable.optionScalar("01")).isEqualTo("01");
        assertThat(ResponseTable.optionScalar("a")).isEqualTo("a");
    }
}
