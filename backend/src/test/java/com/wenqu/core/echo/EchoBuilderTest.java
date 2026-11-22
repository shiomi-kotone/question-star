package com.wenqu.core.echo;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.echo.EchoBuilder.Echo;
import com.wenqu.core.echo.EchoBuilder.EchoItem;
import com.wenqu.core.echo.EchoBuilder.EchoOption;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 回声（FIL-16）：门槛、小格子遮盖、二次遮盖、多选的分母、“你的选择”。期望值按手算写出。 */
class EchoBuilderTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static SurveyDefinition survey(String echo) {
        String source = """
                {
                  "protocolVersion": "1.0",
                  "meta": {"title": "回声测试", "kind": "survey"},
                  "settings": {%s},
                  "blocks": [{"id": "b1", "title": "第一页", "items": [
                    {"id": "i1", "code": "满意", "type": "single_choice", "title": "你对这门课满意吗？", "props": {"choices": [
                      {"value": "3", "label": "满意"}, {"value": "2", "label": "一般"}, {"value": "1", "label": "不满意"}]}},
                    {"id": "i2", "code": "用途", "type": "multiple_choice", "title": "你用 AI 做什么？", "props": {"choices": [
                      {"value": "a", "label": "查资料"}, {"value": "b", "label": "写作业"}, {"value": "c", "label": "编程"}]}},
                    {"id": "i3", "code": "认同", "type": "likert", "title": "AI 让学习更轻松", "props": {"levels": 5, "minLabel": "不同意", "maxLabel": "同意"}},
                    {"id": "i4", "code": "注意", "type": "single_choice", "title": "这题请选第二项", "tags": ["attention-check"], "props": {"choices": [
                      {"value": "x", "label": "第一项"}, {"value": "y", "label": "第二项"}]}},
                    {"id": "i5", "code": "文字", "type": "short_text", "title": "还有什么想说"}
                  ]}],
                  "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_ok"}],
                  "endings": [{"id": "end_ok", "title": "结束"}]
                }""".formatted(echo);
        @SuppressWarnings("unchecked")
        Map<String, Object> tree = JSON.readValue(source, Map.class);
        return SurveyReader.read(tree);
    }

    private static final String ECHO = "\"echo\": {\"enabled\": true, \"minResponses\": 10, \"items\": [\"满意\", \"用途\", \"认同\", \"注意\", \"文字\"]}";

    /**
     * 12 份答卷：满意选 3 的 6 人、选 2 的 5 人、选 1 的 1 人；用途 a 9 人、b 7 人、c 2 人，1 人没答；认同选 4 和 5 的各 6 人。
     */
    private static List<Map<String, Object>> responses() {
        List<Map<String, Object>> list = new ArrayList<>();
        String[] satisfaction = {"3", "3", "3", "3", "3", "3", "2", "2", "2", "2", "2", "1"};
        List<List<String>> uses = List.of(List.of("a", "b"), List.of("a", "b"), List.of("a", "b"), List.of("a", "b"), List.of("a", "b"), List.of("a", "b"),
                List.of("a", "b"), List.of("a", "c"), List.of("a", "c"), List.of(), List.of(), List.of());
        for (int i = 0; i < 12; i++) {
            Map<String, Object> answers = new HashMap<>();
            answers.put("满意", satisfaction[i]);
            if (i < 9) {
                answers.put("用途", uses.get(i));
            } else if (i == 9) {
                answers.put("用途", List.of());
            }
            answers.put("认同", i % 2 == 0 ? 4 : 5);
            answers.put("注意", "y");
            answers.put("文字", "第 " + i + " 份");
            list.add(answers);
        }
        // 第 11、12 份的用途没有答（第 10 份是空列表，同样算没答）。上面 uses 只给前 9 份赋值。
        return list;
    }

    private static EchoItem item(Echo echo, String code) {
        return echo.items().stream().filter(entry -> entry.code().equals(code)).findFirst().orElseThrow();
    }

    @Test
    void waitsUntilTheThresholdIsReached() {
        Echo echo = EchoBuilder.build(survey(ECHO), responses().subList(0, 9), Map.of());
        assertThat(echo.status()).isEqualTo("waiting");
        assertThat(echo.n()).isEqualTo(9);
        assertThat(echo.threshold()).isEqualTo(10);
        assertThat(echo.items()).isEmpty();
        // 门槛最低 10 份，设得更低也按 10 份算
        Echo low = EchoBuilder.build(survey(ECHO.replace("\"minResponses\": 10", "\"minResponses\": 3")), responses().subList(0, 9), Map.of());
        assertThat(low.threshold()).isEqualTo(10);
        assertThat(EchoBuilder.build(survey(""), responses(), Map.of())).isNull();
        assertThat(EchoBuilder.build(survey(ECHO.replace("\"enabled\": true", "\"enabled\": false")), responses(), Map.of())).isNull();
    }

    @Test
    void onlyChoiceAndScaleItemsAreShownAndAttentionChecksNever() {
        Echo echo = EchoBuilder.build(survey(ECHO), responses(), Map.of());
        assertThat(echo.status()).isEqualTo("ready");
        assertThat(echo.n()).isEqualTo(12);
        assertThat(echo.items()).extracting(EchoItem::code).containsExactly("满意", "用途", "认同");
    }

    @Test
    void aSingleSmallCellTriggersSecondarySuppression() {
        Echo echo = EchoBuilder.build(survey(ECHO), responses(), Map.of("满意", "1"));
        EchoItem satisfaction = item(echo, "满意");
        assertThat(satisfaction.answered()).isEqualTo(12);
        // “不满意”只有 1 人，要遮；只遮它的话 12 - 6 - 5 = 1 能算出来，所以再遮人数最少的“一般”（5 人）
        assertThat(satisfaction.options()).extracting(EchoOption::label, EchoOption::count, EchoOption::percent, EchoOption::suppressed).containsExactly(
                org.assertj.core.groups.Tuple.tuple("满意", 6, 50, false),
                org.assertj.core.groups.Tuple.tuple("一般", null, null, true),
                org.assertj.core.groups.Tuple.tuple("不满意", null, null, true));
        // 这位填写者自己选了“不满意”，标出来，但人数照样不显示
        assertThat(satisfaction.options()).extracting(EchoOption::mine).containsExactly(false, false, true);
        assertThat(echo.notes()).containsExactly(EchoBuilder.NOTE_SUPPRESSED);
    }

    @Test
    void multipleChoiceUsesRespondentsAsTheDenominatorWithoutSecondarySuppression() {
        Echo echo = EchoBuilder.build(survey(ECHO), responses(), Map.of("用途", List.of("a", "c")));
        EchoItem uses = item(echo, "用途");
        assertThat(uses.multiple()).isTrue();
        // 9 人作答（空列表算没答）：a 9/9 = 100%，b 7/9 = 77.8% → 78%，c 2 人遮住；多选各项不相加，不用二次遮盖
        assertThat(uses.answered()).isEqualTo(9);
        assertThat(uses.options()).extracting(EchoOption::count).containsExactly(9, 7, null);
        assertThat(uses.options()).extracting(EchoOption::percent).containsExactly(100, 78, null);
        assertThat(uses.options()).extracting(EchoOption::mine).containsExactly(true, false, true);
    }

    @Test
    void scalesShowZerosAndEndLabels() {
        Echo echo = EchoBuilder.build(survey(ECHO), responses(), Map.of("认同", 5));
        EchoItem agreement = item(echo, "认同");
        // 没人选的格子显示 0，不算小格子
        assertThat(agreement.options()).extracting(EchoOption::label).containsExactly("1 · 不同意", "2", "3", "4", "5 · 同意");
        assertThat(agreement.options()).extracting(EchoOption::count).containsExactly(0, 0, 0, 6, 6);
        assertThat(agreement.options()).extracting(EchoOption::percent).containsExactly(0, 0, 0, 50, 50);
        assertThat(agreement.options()).extracting(EchoOption::mine).containsExactly(false, false, false, false, true);
    }
}
