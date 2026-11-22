package com.wenqu.core.scale;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * SCL-04、SCL-10。期望值手算，算式写在注释里，并用 Python statistics 模块独立核对过。
 * 量表结构：effort = e1、e2（反向）；focus = f1；选项 1～5，都取均值。
 */
class ScaleUsageAnalyzerTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ScaleUsageAnalyzer ANALYZER = new ScaleUsageAnalyzer();

    private static final ScaleDefinition SCALE = ScaleFixtures.parse("""
            {
              "schemaVersion": "1.0", "id": "t-usage", "version": "1", "kind": "instrument", "demo": true,
              "name": { "zh": "测试量表" }, "abbreviation": "TU",
              "license": { "category": "public_domain", "usage": "embed", "publicRepoAllowed": true },
              "audience": { "sensitivity": "neutral", "feedbackAllowed": true },
              "transcription": { "status": "not_applicable" },
              "responseScales": [{ "id": "five", "options": [
                { "value": 1, "label": { "zh": "1" } }, { "value": 2, "label": { "zh": "2" } },
                { "value": 3, "label": { "zh": "3" } }, { "value": 4, "label": { "zh": "4" } },
                { "value": 5, "label": { "zh": "5" } }
              ] }],
              "dimensions": [
                { "id": "effort", "name": { "zh": "努力" }, "reliability": { "alpha": 0.81, "source": "测试" } },
                { "id": "focus", "name": { "zh": "专注" } }
              ],
              "items": [
                { "id": "e1", "text": { "zh": "占位一" }, "dimension": "effort", "responseScale": "five" },
                { "id": "e2", "text": { "zh": "占位二" }, "dimension": "effort", "responseScale": "five", "reverse": true },
                { "id": "f1", "text": { "zh": "占位三" }, "dimension": "focus", "responseScale": "five" }
              ],
              "scoring": { "scores": [
                { "id": "effort", "label": { "zh": "努力" }, "source": { "dimension": "effort" }, "aggregate": "mean", "missing": { "policy": "require_all" } },
                { "id": "focus", "label": { "zh": "专注" }, "source": { "dimension": "focus" }, "aggregate": "mean", "missing": { "policy": "require_all" } }
              ] }
            }""");

    @SuppressWarnings("unchecked")
    private static final SurveyDefinition SURVEY = SurveyReader.read((Map<String, Object>) JSON.readValue("""
            {"protocolVersion": "1.0", "meta": {"title": "测试"},
             "blocks": [{"id": "b", "title": "页", "items": [
               {"id": "i1", "code": "努力甲", "type": "single_choice", "title": "占位一", "origin": {"type": "scale", "scaleId": "t-usage", "scaleVersion": "1", "itemId": "e1", "textHash": "x"}},
               {"id": "i2", "code": "努力乙", "type": "single_choice", "title": "占位二", "origin": {"type": "scale", "scaleId": "t-usage", "scaleVersion": "1", "itemId": "e2", "textHash": "x"}},
               {"id": "i3", "code": "专注", "type": "single_choice", "title": "占位三", "origin": {"type": "scale", "scaleId": "t-usage", "scaleVersion": "1", "itemId": "f1", "textHash": "x"}},
               {"id": "i4", "code": "年级", "type": "short_text", "title": "你的年级", "origin": {"type": "self"}},
               {"id": "i5", "code": "别的量表", "type": "single_choice", "title": "占位", "origin": {"type": "scale", "scaleId": "other", "scaleVersion": "1", "itemId": "e1", "textHash": "x"}}
             ]}], "flow": [], "endings": []}""", Map.class));

    private static Map<String, Object> answers(Object effortA, Object effortB, Object focus) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("努力甲", effortA);
        response.put("努力乙", effortB);
        response.put("专注", focus);
        return response;
    }

    private static Map<String, Object> analyze(String status, List<Map<String, Object>> responses) {
        return ANALYZER.analyze(SURVEY, SCALE, status, "intact".equals(status) ? List.of() : List.of("有题目被修改"), responses);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> score(Map<String, Object> result, String id) {
        return ((List<Map<String, Object>>) result.get("scores")).stream()
                .filter(entry -> id.equals(entry.get("scoreId")))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> postCheck(Map<String, Object> result) {
        return (Map<String, Object>) result.get("postCheck");
    }

    /** e2 反向，得分 = 1 + 5 - 原分。effort 三份分别是 (5+5)/2、(4+4)/2、(3+1)/2 = 5、4、2。 */
    private static final List<Map<String, Object>> THREE = List.of(answers(5, 1, 4), answers(4, 2, 2), answers(3, 5, 3));

    @Test
    void reverseItemsAndDistributionMatchHandCalculation() {
        Map<String, Object> result = analyze("intact", THREE);

        assertThat(result).containsEntry("id", "scale:t-usage").containsEntry("status", "intact").containsEntry("n", 3);
        // 均值 11/3 = 3.67；离差平方和 1.7778 + 0.1111 + 2.7778 = 4.6667，sd = sqrt(4.6667/2) = 1.53。
        assertThat(score(result, "effort"))
                .containsEntry("id", "scale:t-usage:effort")
                .containsEntry("n", 3)
                .containsEntry("mean", 3.67)
                .containsEntry("sd", 1.53)
                .containsEntry("rangeMin", 1.0)
                .containsEntry("rangeMax", 5.0)
                .containsEntry("midpoint", 3.0);
        // 4、2、3：均值 3，sd = sqrt(2/2) = 1。
        assertThat(score(result, "focus")).containsEntry("n", 3).containsEntry("mean", 3.0).containsEntry("sd", 1.0);
    }

    @Test
    void postCheckUsesReversedScores() {
        Map<String, Object> check = postCheck(analyze("intact", THREE));

        assertThat(check).containsEntry("completeResponses", 3);
        // e1 = 5,4,3，方差 1；e2 反向后 = 5,4,1，方差 4.3333；总分 10,8,4，方差 9.3333。
        // α = 2/(2-1) × (1 - 5.3333/9.3333) = 0.857，保留两位 0.86。
        assertThat(check.get("alphaByDimension")).isEqualTo(Map.of("effort", 0.86));
    }

    @Test
    void intactScaleCitesLiteratureReliability() {
        Map<String, Object> result = analyze("intact", THREE);

        assertThat(score(result, "effort")).containsEntry("literatureAlpha", 0.81);
        assertThat(score(result, "focus")).containsEntry("literatureAlpha", null);
        assertThat(postCheck(result)).containsEntry("comparableToLiterature", true);
    }

    @Test
    void degradedScaleDoesNotCiteLiterature() {
        Map<String, Object> result = analyze("degraded", THREE);

        assertThat(result).containsEntry("status", "degraded").containsEntry("issues", List.of("有题目被修改"));
        assertThat(score(result, "effort")).containsEntry("literatureAlpha", null).containsEntry("mean", 3.67);
        assertThat(postCheck(result)).containsEntry("comparableToLiterature", false);
    }

    @Test
    void stringNumberAndObjectAnswersAreRecognized() {
        // e1 = 4，e2 = 2 反向后 4，均值 4；只有一份，没有 sd。
        Map<String, Object> result = analyze("intact", List.of(answers("4", 2, Map.of("value", "4"))));

        assertThat(score(result, "effort")).containsEntry("n", 1).containsEntry("mean", 4.0).containsEntry("sd", null);
        assertThat(score(result, "focus")).containsEntry("n", 1).containsEntry("mean", 4.0);
    }

    @Test
    void wholeNumberDoublesAndNumericObjectsAreRecognized() {
        Map<String, Object> result = analyze("intact", List.of(answers(4.0, Map.of("value", 2), "4.0")));

        assertThat(score(result, "effort")).containsEntry("n", 1).containsEntry("mean", 4.0);
        assertThat(score(result, "focus")).containsEntry("n", 1).containsEntry("mean", 4.0);
    }

    @Test
    void responsesWithoutThisScaleAreNotCounted() {
        Map<String, Object> onlyFocus = new LinkedHashMap<>();
        onlyFocus.put("专注", 2);
        Map<String, Object> noScale = new LinkedHashMap<>();
        noScale.put("年级", "大三");
        noScale.put("别的量表", 5);

        // 第一份完整，第二份只答了 focus，第三份没有这份量表的作答。
        Map<String, Object> result = analyze("intact", List.of(answers(5, 1, 4), onlyFocus, noScale));

        assertThat(result).containsEntry("n", 2);
        // effort 要求全答，只有第一份出分。
        assertThat(score(result, "effort")).containsEntry("n", 1).containsEntry("mean", 5.0);
        // focus：4、2，均值 3，sd = sqrt(2/1) = 1.41。
        assertThat(score(result, "focus")).containsEntry("n", 2).containsEntry("mean", 3.0).containsEntry("sd", 1.41);
        assertThat(postCheck(result)).containsEntry("completeResponses", 1);
    }

    @Test
    void nonNumericAnswerCountsAsUnanswered() {
        Map<String, Object> result = analyze("intact", List.of(answers(5, 1, "没想好")));

        assertThat(result).containsEntry("n", 1);
        assertThat(score(result, "focus")).containsEntry("n", 0).containsEntry("mean", null).containsEntry("sd", null);
    }

    @Test
    void noResponsesGiveEmptyResult() {
        Map<String, Object> result = analyze("intact", List.of());

        assertThat(result).containsEntry("n", 0).containsEntry("scores", List.of());
        assertThat(postCheck(result)).containsEntry("completeResponses", 0);
    }

    /**
     * 选项值被改过的量表会降级但仍然可以发布，答卷里就会出现量表没有的值。
     * 按 toScaleAnswers 的注释，取不到的值按没有作答处理，不能让整个分析失败。
     */
    @Test
    void answerOutsideTheScaleCountsAsUnanswered() {
        Map<String, Object> result = analyze("degraded", List.of(answers(5, 1, "9")));

        assertThat(result).containsEntry("n", 1);
        assertThat(score(result, "effort")).containsEntry("n", 1).containsEntry("mean", 5.0);
        assertThat(score(result, "focus")).containsEntry("n", 0);
    }
}
