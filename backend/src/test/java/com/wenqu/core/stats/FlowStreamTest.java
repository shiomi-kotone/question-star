package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.compiler.SurveyCompiler;
import com.wenqu.core.stats.FlowStream.ItemStat;
import com.wenqu.core.stats.FlowStream.NodeStat;
import com.wenqu.core.stats.FlowStream.Response;
import com.wenqu.core.stats.FlowStream.Totals;
import com.wenqu.core.stats.FlowStream.Transition;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * 水流图汇总（ANA-18、ANA-11）。八份答卷的去向按问卷结构逐份手工推出来，写在 ANSWERS 的注释里，
 * 期望值都是数这些注释得到的，不来自被测代码。
 */
class FlowStreamTest {

    /**
     * bc：知情同意，不同意跳到 end_no。b1：q1 选 b 跳到 b3 的 q4，q2 填 more 时才显示 b2。b3：q4、q5。
     * 正常流程 bc → b1 → b2 → b3 → end_ok。
     */
    private static final String SURVEY = """
            {
              "protocolVersion": "1.0",
              "meta": {"title": "水流测试"},
              "settings": {},
              "blocks": [
                {"id": "bc", "title": "知情同意", "items": [
                  {"id": "c1", "code": "同意", "type": "consent", "title": "你是否同意参与本研究？", "required": true,
                   "jumps": [{"when": "{同意} = false", "to": {"kind": "ending", "id": "end_no"}}]}
                ]},
                {"id": "b1", "title": "第一页", "items": [
                  {"id": "q1", "code": "q1", "type": "single_choice", "title": "一二三四五六",
                   "props": {"choices": [{"value": "a", "label": "a"}, {"value": "b", "label": "b"}]},
                   "jumps": [{"when": "{q1} = \\"b\\"", "to": {"kind": "item", "id": "q4"}}]},
                  {"id": "q2", "code": "q2", "type": "short_text", "title": "一二三四五六"}
                ]},
                {"id": "b2", "title": "第二页", "visibleIf": "{q2} = \\"more\\"", "items": [
                  {"id": "q3", "code": "q3", "type": "short_text", "title": "一二三四五六"}
                ]},
                {"id": "b3", "title": "第三页", "items": [
                  {"id": "q4", "code": "q4", "type": "short_text", "title": "一二三四五六"},
                  {"id": "q5", "code": "q5", "type": "short_text", "title": "一二三四五六"}
                ]}
              ],
              "flow": [
                {"type": "block", "block": "bc"},
                {"type": "block", "block": "b1"},
                {"type": "block", "block": "b2"},
                {"type": "block", "block": "b3"},
                {"type": "end", "ending": "end_ok"}
              ],
              "endings": [{"id": "end_ok", "title": "结束"}, {"id": "end_no", "title": "未同意"}]
            }""";

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 16, 12, 0);
    private static final Clock CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    private static final LocalDateTime LONG_AGO = NOW.minusHours(2);

    private static Map<String, Object> compiled;
    private static SurveyDefinition definition;

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void compile() {
        definition = SurveyReader.read((Map<String, Object>) JsonMapper.builder().build().readValue(SURVEY, Map.class));
        SurveyCompiler.Result result = new SurveyCompiler().compile(definition, CompileOptions.defaults());
        assertThat(result.compiled()).as("%s", result.report().diagnostics()).isNotNull();
        compiled = result.compiled();
    }

    private static Response response(String state, Map<String, Object> answers, String ending, LocalDateTime updatedAt) {
        return new Response(state, answers, Map.of(), Map.of(), ending, updatedAt);
    }

    private static final List<Response> ANSWERS = List.of(
            // R1 完成：bc → b1 → b2（显示）→ b3 → end_ok，看到 c1 q1 q2 q3 q4 q5。
            response("submitted", Map.of("同意", true, "q1", "a", "q2", "more", "q3", "x", "q4", "x", "q5", "y"), "end_ok", LONG_AGO),
            // R2 完成：bc → b1 =跳=> b3 → end_ok，看到 c1 q1 q4 q5。
            response("submitted", Map.of("同意", true, "q1", "b", "q4", "x", "q5", "y"), "end_ok", LONG_AGO),
            // R3 完成但存的结束页不对（mismatch）：bc → b1 → b2（跳过）→ b3 → end_ok，看到 c1 q1 q2 q4 q5。
            response("flagged", Map.of("同意", true, "q1", "a", "q2", "less", "q4", "x", "q5", "y"), "end_no", LONG_AGO),
            // R4 拒绝：bc =跳=> end_no，看到 c1。
            response("abandoned", Map.of(), "end_no", LONG_AGO),
            // R5 流失在中间题：答了 q1，停在 q2（b1）。bc → b1，看到 c1 q1 q2。
            response("in_progress", Map.of("同意", true, "q1", "a"), null, LONG_AGO),
            // R6 一题未答：停在 c1（bc）。只有 bc，看到 c1。
            response("abandoned", Map.of(), null, null),
            // R7 答完未提交：最后答的 q5 之后没有可见题，归到 b3。bc → b1 =跳=> b3，看到 c1 q1 q4 q5。
            response("in_progress", Map.of("同意", true, "q1", "b", "q4", "x", "q5", "y"), null, LONG_AGO),
            // R8 填写中（10 分钟前还在保存）：停在 q1（b1）。bc → b1，看到 c1 q1。
            response("in_progress", Map.of("同意", true), null, NOW.minusMinutes(10)),
            // R9 无效答卷：忽略。
            response("invalid", Map.of("同意", true), "end_ok", LONG_AGO));

    private static FlowStream.Result analyze(List<Response> responses) {
        return new FlowStream(CLOCK).analyze(compiled, definition, responses);
    }

    @Test
    void totalsClassifyEveryResponse() {
        // 完成 R1 R2 R3，拒绝 R4，流失 R5 R6 R7，填写中 R8，共 8 份；R3 的结束页对不上。
        assertThat(analyze(ANSWERS).totals()).isEqualTo(new Totals(8, 3, 1, 0, 3, 1, 1));
    }

    @Test
    void nodesCountPassingEnteringSkippingAndLeaving() {
        Map<String, NodeStat> nodes = analyze(ANSWERS).nodes();

        // NodeStat(kind, passed, entered, skipped, arrived, left, active)
        assertThat(nodes.get("block:bc")).isEqualTo(new NodeStat("block", 8, 8, 0, 0, 1, 0));
        assertThat(nodes.get("block:b1")).isEqualTo(new NodeStat("block", 6, 6, 0, 0, 1, 1));
        assertThat(nodes.get("block:b2")).isEqualTo(new NodeStat("block", 2, 1, 1, 0, 0, 0));
        assertThat(nodes.get("block:b3")).isEqualTo(new NodeStat("block", 4, 4, 0, 0, 1, 0));
        assertThat(nodes.get("ending:end_ok")).isEqualTo(new NodeStat("end", 3, 0, 0, 3, 0, 0));
        assertThat(nodes.get("ending:end_no")).isEqualTo(new NodeStat("end", 1, 0, 0, 1, 0, 0));
        assertThat(nodes).doesNotContainKeys("item:q1", "item:c1");
    }

    @Test
    void itemsCountWhoSawThemAndWhoStoppedThere() {
        FlowStream.Result result = analyze(ANSWERS);

        assertThat(result.items()).containsExactly(
                Map.entry("c1", new ItemStat("bc", 8, 1)),
                Map.entry("q1", new ItemStat("b1", 6, 0)),
                Map.entry("q2", new ItemStat("b1", 3, 1)),
                Map.entry("q3", new ItemStat("b2", 1, 0)),
                Map.entry("q4", new ItemStat("b3", 4, 0)),
                Map.entry("q5", new ItemStat("b3", 4, 0)));
        assertThat(result.blockExits()).containsExactly(
                Map.entry("bc", 0), Map.entry("b1", 0), Map.entry("b2", 0), Map.entry("b3", 1));
    }

    @Test
    void transitionsSeparateFlowFromJumps() {
        assertThat(analyze(ANSWERS).transitions()).containsExactlyInAnyOrder(
                new Transition("block:bc", "block:b1", "flow", 6),
                new Transition("block:b1", "block:b2", "flow", 2),
                new Transition("block:b2", "block:b3", "flow", 2),
                new Transition("block:b1", "block:b3", "jump", 2),
                new Transition("block:b3", "ending:end_ok", "flow", 3),
                new Transition("block:bc", "ending:end_no", "jump", 1));
    }

    @Test
    void declinedThatDoesNotReplayOnlyCountsTheEntryBlock() {
        // 存的结束页是 end_ok，但“不同意”重放会到 end_no，对不上。
        FlowStream.Result result = analyze(List.of(response("abandoned", Map.of(), "end_ok", LONG_AGO)));

        assertThat(result.totals()).isEqualTo(new Totals(1, 0, 1, 0, 0, 0, 0));
        assertThat(result.nodes().get("block:bc")).isEqualTo(new NodeStat("block", 1, 1, 0, 0, 0, 0));
        assertThat(result.nodes().get("ending:end_no").passed()).isZero();
        assertThat(result.items().get("c1").shown()).isZero();
        assertThat(result.transitions()).isEmpty();
    }

    @Test
    void activeWindowIsThirtyMinutes() {
        FlowStream.Result result = analyze(List.of(
                response("in_progress", Map.of(), null, NOW.minusMinutes(29)),
                response("in_progress", Map.of(), null, NOW.minusMinutes(31))));

        assertThat(result.totals()).isEqualTo(new Totals(2, 0, 0, 0, 1, 1, 0));
        assertThat(result.activeWindowMinutes()).isEqualTo(30);
    }

    @Test
    void emptyInputGivesZeros() {
        FlowStream.Result result = analyze(List.of());

        assertThat(result.totals()).isEqualTo(new Totals(0, 0, 0, 0, 0, 0, 0));
        assertThat(result.nodes().get("block:b1").passed()).isZero();
        assertThat(result.transitions()).isEmpty();
    }
    /**
     * 随机分组走到时才分配（LOG-15）：答完第一页、还没分配的人停在随机分组前，算“答完这一页没提交”，
     * 不能按第一组算进甲组的题组。已经分配到乙组的人照常算进乙组。
     */
    @Test
    @SuppressWarnings("unchecked")
    void unassignedRespondentWaitsBeforeTheRandomizer() {
        SurveyDefinition survey = SurveyReader.read((Map<String, Object>) JsonMapper.builder().build().readValue("""
                {"protocolVersion": "1.0", "meta": {"title": "分组水流"}, "settings": {},
                 "blocks": [
                   {"id": "b1", "title": "第一页", "items": [{"id": "q1", "code": "q1", "type": "short_text", "title": "一二三四五六"}]},
                   {"id": "ba", "title": "甲", "items": [{"id": "qa", "code": "qa", "type": "short_text", "title": "一二三四五六"}]},
                   {"id": "bb", "title": "乙", "items": [{"id": "qb", "code": "qb", "type": "short_text", "title": "一二三四五六"}]}],
                 "flow": [{"type": "block", "block": "b1"},
                   {"type": "randomizer", "id": "r", "mode": "assign", "arms": [
                     {"value": "A", "label": "甲", "flow": [{"type": "block", "block": "ba"}]},
                     {"value": "B", "label": "乙", "flow": [{"type": "block", "block": "bb"}]}]},
                   {"type": "end", "ending": "end_ok"}],
                 "endings": [{"id": "end_ok", "title": "结束"}]}""", Map.class));
        Map<String, Object> grouped = new SurveyCompiler().compile(survey, CompileOptions.defaults()).compiled();
        List<Response> responses = List.of(
                new Response("in_progress", Map.of("q1", "x"), Map.of(), Map.of(), null, LONG_AGO),
                new Response("in_progress", Map.of("q1", "x"), Map.of(), Map.of("r", "B"), null, LONG_AGO));

        FlowStream.Result result = new FlowStream(CLOCK).analyze(grouped, survey, responses);

        assertThat(result.blockExits()).containsEntry("b1", 1);
        assertThat(result.nodes().get("block:ba").passed()).isZero();
        assertThat(result.nodes().get("block:bb").passed()).isEqualTo(1);
        assertThat(result.items().get("qb").left()).isEqualTo(1);
    }
}
