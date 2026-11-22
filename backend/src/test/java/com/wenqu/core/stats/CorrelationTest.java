package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * 相关分析（ANA-13）。期望值都由手算或公式独立算出：
 * x = 1～10，y = 2,1,4,3,6,5,8,7,10,9 时 Sxy = 77.5、Sxx = Syy = 82.5，r = 77.5 / 82.5 = 0.9394；
 * t = r·√(8/(1−r²)) = 7.75，自由度 8，查表 t(0.0005, 8) = 5.041，所以双侧 p &lt; 0.001；
 * Fisher z = atanh(0.9394) = 1.7329，±1.96/√7，换回 r 得 95% 区间 [0.758, 0.986]。
 */
class CorrelationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static SurveyDefinition survey() {
        String source = """
                {
                  "protocolVersion": "1.0",
                  "meta": {"title": "相关测试", "kind": "survey"},
                  "variables": [{"name": "总分", "type": "number", "expr": "{甲} + {乙}"}],
                  "blocks": [{"id": "b1", "title": "第一页", "items": [
                    {"id": "i1", "code": "甲", "type": "likert", "title": "甲题", "props": {"levels": 10}},
                    {"id": "i2", "code": "乙", "type": "likert", "title": "乙题", "props": {"levels": 10}},
                    {"id": "i3", "code": "时长", "type": "number", "title": "每周学习几小时"},
                    {"id": "i4", "code": "天数", "type": "number", "title": "每周学习几天"},
                    {"id": "i5", "code": "常数", "type": "number", "title": "大家都一样的题"}
                  ]}],
                  "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_ok"}],
                  "endings": [{"id": "end_ok", "title": "结束"}]
                }""";
        @SuppressWarnings("unchecked")
        Map<String, Object> tree = JSON.readValue(source, Map.class);
        return SurveyReader.read(tree);
    }

    /** 时长 = 1～10，天数 = 2,1,4,3,…；甲同时长，乙同天数；总分 = 甲 + 乙；常数全是 3。 */
    private static List<Map<String, Object>> rows() {
        int[] days = {2, 1, 4, 3, 6, 5, 8, 7, 10, 9};
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Map<String, Object> row = new HashMap<>();
            row.put("时长", (double) (i + 1));
            row.put("天数", (double) days[i]);
            row.put("甲", i + 1);
            row.put("乙", days[i]);
            row.put("总分", (double) (i + 1 + days[i]));
            row.put("常数", 3.0);
            rows.add(row);
        }
        return rows;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> pair(Map<String, Object> result, String a, String b) {
        return ((List<Map<String, Object>>) result.get("pairs")).stream()
                .filter(pair -> pair.get("a").equals(a) && pair.get("b").equals(b)).findFirst().orElseThrow();
    }

    @Test
    void pearsonValuePValueAndConfidenceInterval() {
        Map<String, Object> result = Correlation.run(survey(), List.of(), List.of("时长", "天数"), "auto", rows());
        // 两个都是数字题：自动选皮尔逊
        assertThat(result.get("method")).isEqualTo("pearson");
        Map<String, Object> pair = pair(result, "时长", "天数");
        assertThat(pair.get("n")).isEqualTo(10);
        assertThat(pair.get("r")).isEqualTo(0.939);
        assertThat(pair.get("strength")).isEqualTo("strong");
        assertThat((Double) pair.get("p")).isPositive().isLessThan(0.001);
        assertThat(pair.get("ciLow")).isEqualTo(0.758);
        assertThat(pair.get("ciHigh")).isEqualTo(0.986);
        // 只有一对，Holm 校正后不变
        assertThat(pair.get("pAdjusted")).isEqualTo(pair.get("p"));
    }

    @Test
    void ordinalItemsSwitchToSpearmanAndTiesGetAverageRanks() {
        assertThat(Correlation.ranks(new double[] {10, 20, 20, 30})).containsExactly(1, 2.5, 2.5, 4);
        // 甲、乙是李克特题：自动选斯皮尔曼；数据没有并列，秩就是原值，结果和皮尔逊相同
        Map<String, Object> result = Correlation.run(survey(), List.of(), List.of("甲", "乙"), "auto", rows());
        assertThat(result.get("method")).isEqualTo("spearman");
        assertThat(pair(result, "甲", "乙").get("r")).isEqualTo(0.939);
        assertThat(pair(result, "甲", "乙")).doesNotContainKey("ciLow");

        // 有并列：y = 1,1,2,2,3,3,4,4,5,5 的平均秩 1.5,1.5,3.5,3.5,…；Sxy = 80，Sxx = 82.5，Syy = 80，ρ = 80/√6600 = 0.985
        List<Map<String, Object>> tied = rows();
        for (int i = 0; i < 10; i++) {
            tied.get(i).put("乙", i / 2 + 1);
        }
        assertThat(pair(Correlation.run(survey(), List.of(), List.of("甲", "乙"), "spearman", tied), "甲", "乙").get("r")).isEqualTo(0.985);
    }

    @Test
    @SuppressWarnings("unchecked")
    void partWholePairsAreFlaggedAndLeftOutOfHolm() {
        Map<String, Object> result = Correlation.run(survey(), List.of(), List.of("总分", "甲", "时长"), "pearson", rows());
        Map<String, Object> whole = pair(result, "总分", "甲");
        assertThat(whole.get("partWhole")).isEqualTo("“甲题”参与计算“总分”");
        assertThat(whole).doesNotContainKey("pAdjusted");
        // 甲和时长不共用题：正常检验；两对进入 Holm（总分—时长、甲—时长）
        assertThat(pair(result, "甲", "时长").get("partWhole")).isNull();
        assertThat(pair(result, "甲", "时长")).containsKey("pAdjusted");
        assertThat((List<String>) result.get("notes")).anyMatch(note -> note.contains("包含关系"));
        assertThat((List<String>) result.get("notes")).anyMatch(note -> note.contains("2 对"));
    }

    @Test
    void constantColumnsAndSmallSamplesAreGuarded() {
        Map<String, Object> constant = pair(Correlation.run(survey(), List.of(), List.of("时长", "常数"), "pearson", rows()), "时长", "常数");
        assertThat(constant.get("r")).isNull();
        assertThat(constant.get("note")).isEqualTo("有一项所有人回答都一样，算不出相关");

        // 只有 5 份同时作答：给 r，不给 p。x = 1～5，y = 2,1,4,3,6 → Sxy = 10，Sxx = 10，Syy = 14.8，r = 10/√148 = 0.822
        List<Map<String, Object>> few = rows().subList(0, 5);
        Map<String, Object> small = pair(Correlation.run(survey(), List.of(), List.of("时长", "天数"), "pearson", few), "时长", "天数");
        assertThat(small.get("r")).isEqualTo(0.822);
        assertThat(small.get("p")).isNull();
        assertThat(small.get("note")).isEqualTo("同时作答的不到 10 份，只看方向，不报 p 值");

        // 缺失按对删除：两份没答天数，这一对 n = 8
        List<Map<String, Object>> missing = rows();
        missing.get(0).remove("天数");
        missing.get(1).remove("天数");
        assertThat(pair(Correlation.run(survey(), List.of(), List.of("时长", "天数"), "pearson", missing), "时长", "天数").get("n")).isEqualTo(8);
    }

    @Test
    void invalidRequestsAreRejected() {
        assertThatThrownBy(() -> Correlation.run(survey(), List.of(), List.of("时长"), "auto", rows())).hasMessageContaining("至少选两个");
        assertThatThrownBy(() -> Correlation.run(survey(), List.of(), List.of("时长", "没有"), "auto", rows())).hasMessageContaining("不是数值结果");
        assertThatThrownBy(() -> Correlation.run(survey(), List.of(), List.of("时长", "天数"), "kendall", rows())).hasMessageContaining("方法");
        assertThat(Correlation.strength(0.05)).isEqualTo("negligible");
        assertThat(Correlation.strength(-0.2)).isEqualTo("weak");
        assertThat(Correlation.strength(0.35)).isEqualTo("moderate");
    }

    @Test
    void evidenceHasOneEntryPerUsablePair() {
        List<Map<String, Object>> evidence = Correlation.evidence(Correlation.run(survey(), List.of(), List.of("时长", "天数"), "auto", rows()));
        assertThat(evidence).hasSize(1);
        Map<String, Object> entry = evidence.get(0);
        assertThat(entry).containsEntry("id", "correlation:时长~天数").containsEntry("type", "correlation").containsEntry("method", "pearson")
                .containsEntry("aLabel", "每周学习几小时").containsEntry("r", 0.939).containsEntry("significant", true)
                .containsEntry("ciLow", 0.758).containsEntry("testedPairs", 1);
        // 只有一对，Holm 校正后不变；给模型的 pValue 是校正后的
        assertThat(entry.get("pValue")).isEqualTo(entry.get("pUnadjusted"));

        // 包含关系（总分 = 甲 + 乙）不给模型；总分—时长、甲—时长照常
        List<Map<String, Object>> withWhole = Correlation.evidence(Correlation.run(survey(), List.of(), List.of("总分", "甲", "时长"), "pearson", rows()));
        assertThat(withWhole).extracting(item -> item.get("id")).containsExactly("correlation:总分~时长", "correlation:甲~时长");

        // 少于 10 份：没有 pValue，significant 为 false，解读校验会拦住“显著”
        Map<String, Object> small = Correlation.evidence(Correlation.run(survey(), List.of(), List.of("时长", "天数"), "pearson", rows().subList(0, 5))).get(0);
        assertThat(small).doesNotContainKey("pValue").containsEntry("significant", false).containsEntry("r", 0.822);
        assertThat(String.valueOf(small.get("note"))).contains("只看方向");
    }
}
