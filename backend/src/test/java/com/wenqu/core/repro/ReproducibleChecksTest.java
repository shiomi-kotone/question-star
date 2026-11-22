package com.wenqu.core.repro;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.stats.SurveyStatistics;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 可复现包（RPT-10）的数据列和核对清单。重算本身由 reproduce.py 做，见 ReproducibleIntegrationTest。 */
class ReproducibleChecksTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SurveyStatistics STATS = new SurveyStatistics(QuestionTypes.builtIn());

    private static SurveyDefinition survey() {
        String source = """
                {"meta": {"title": "复现测试", "kind": "survey"}, "settings": {},
                 "blocks": [{"id": "b1", "title": "第一页", "items": [
                   {"id": "i1", "code": "满意", "type": "likert", "title": "满意吗", "props": {"levels": 5}},
                   {"id": "i2", "code": "用途", "type": "multiple_choice", "title": "用来做什么", "props": {"choices": [{"value": "a", "label": "甲"}, {"value": "b", "label": "乙"}]}},
                   {"id": "i3", "code": "推荐", "type": "nps", "title": "会推荐吗"},
                   {"id": "i4", "code": "建议", "type": "short_text", "title": "建议"}
                 ]}]}""";
        @SuppressWarnings("unchecked")
        Map<String, Object> tree = JSON.readValue(source, Map.class);
        return SurveyReader.read(tree);
    }

    @Test
    @SuppressWarnings("unchecked")
    void columnsHoldTheValuesEachStatisticUsed() {
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(new HashMap<>(Map.of("满意", 4, "用途", List.of("a", "b"), "推荐", 10, "建议", "很好")));
        rows.add(new HashMap<>(Map.of("满意", 2.0, "用途", List.of(), "推荐", 6)));
        rows.add(new HashMap<>(Map.of("推荐", 9)));
        SurveyDefinition survey = survey();

        ReproducibleChecks.Built built = ReproducibleChecks.build(new ReproducibleChecks.Inputs(survey, List.of(11L, 12L, 13L), rows,
                STATS.summarize(survey, rows), List.of(), List.of(), null));

        assertThat(built.table().columns()).containsExactly("response_id", "cat:满意", "num:满意", "cat:用途", "cat:推荐", "num:推荐");
        // 4 和 4.0 都写成 4；多选写成 JSON 数组，空选择是 []，没答是空格子；文本题不进表
        assertThat(built.table().cells().get(0)).containsExactly("11", "4", "4", "[\"a\",\"b\"]", "10", "10");
        assertThat(built.table().cells().get(1)).containsExactly("12", "2", "2", "[]", "6", "6");
        assertThat(built.table().cells().get(2)).containsExactly("13", "", "", "", "9", "9");

        Map<String, Map<String, Object>> checks = new HashMap<>();
        built.checks().forEach(check -> checks.put(check.get("id") + "/" + check.get("kind"), check));
        assertThat(checks).containsOnlyKeys("summary:满意/options", "summary:满意/numeric", "summary:用途/multi", "summary:推荐/options",
                "summary:推荐/numeric", "summary:推荐#nps/nps");
        // 期望值就是统计层的结果：满意 4 和 2，均值 3.00，标准差 √2 = 1.41
        assertThat((Map<String, Object>) checks.get("summary:满意/numeric").get("expected"))
                .containsEntry("n", 2).containsEntry("mean", 3.0).containsEntry("sd", 1.41);
        assertThat((Map<String, Object>) checks.get("summary:用途/multi").get("expected")).containsEntry("answered", 2);
        // 推荐 10、6、9：推荐者 2，贬损者 1，净推荐值 (2 − 1) / 3 = 33.3
        assertThat((Map<String, Object>) checks.get("summary:推荐#nps/nps").get("expected")).containsEntry("score", 33.3);
    }

    @Test
    void csvQuotesOnlyWhenNeeded() {
        ReproducibleChecks.Table table = new ReproducibleChecks.Table(List.of("response_id", "cat:a"),
                List.of(List.of("1", "x,y"), List.of("2", "say \"hi\""), List.of("3", "plain")));
        assertThat(ReproducibleChecks.csv(table)).isEqualTo("response_id,cat:a\r\n1,\"x,y\"\r\n2,\"say \"\"hi\"\"\"\r\n3,plain\r\n");
        assertThat(ReproducibleChecks.number(4.0)).isEqualTo("4");
        assertThat(ReproducibleChecks.number(3.50)).isEqualTo("3.5");
        assertThat(ReproducibleChecks.number(-0.25)).isEqualTo("-0.25");
    }
}
