package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.runtime.SurveyWalker.Step;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 轨迹记录（ANA-18）：期望的轨迹按问卷结构手工写出。 */
class SurveyWalkerTraceTest {

    /** b1 的 q1 选 b 跳到 b3 的 q4，选 c 跳到 end_x；b2 只在 q1 = a 时显示；q5 只在 q4 = show 时显示。 */
    private static final String JUMPS = """
            {
              "protocolVersion": "1.0",
              "meta": {"title": "轨迹测试"},
              "settings": {},
              "blocks": [
                {"id": "b1", "title": "第一页", "items": [
                  {"id": "q1", "code": "q1", "type": "single_choice", "title": "一二三四五六",
                   "props": {"choices": [{"value": "a", "label": "a"}, {"value": "b", "label": "b"}, {"value": "c", "label": "c"}]},
                   "jumps": [{"when": "{q1} = \\"b\\"", "to": {"kind": "item", "id": "q4"}},
                             {"when": "{q1} = \\"c\\"", "to": {"kind": "ending", "id": "end_x"}}]},
                  {"id": "q2", "code": "q2", "type": "short_text", "title": "一二三四五六"}
                ]},
                {"id": "b2", "title": "第二页", "visibleIf": "{q1} = \\"a\\"", "items": [
                  {"id": "q3", "code": "q3", "type": "short_text", "title": "一二三四五六"}
                ]},
                {"id": "b3", "title": "第三页", "items": [
                  {"id": "q4", "code": "q4", "type": "short_text", "title": "一二三四五六"},
                  {"id": "q5", "code": "q5", "type": "short_text", "title": "一二三四五六", "visibleIf": "{q4} = \\"show\\""}
                ]}
              ],
              "flow": [
                {"type": "block", "block": "b1"},
                {"type": "block", "block": "b2"},
                {"type": "block", "block": "b3"},
                {"type": "end", "ending": "end_ok"}
              ],
              "endings": [{"id": "end_ok", "title": "结束"}, {"id": "end_x", "title": "提前结束"}]
            }""";

    private static final String RANDOM = """
            {
              "protocolVersion": "1.0",
              "meta": {"title": "随机轨迹"},
              "settings": {},
              "blocks": [
                {"id": "ba", "title": "甲", "items": [{"id": "qa", "code": "qa", "type": "short_text", "title": "一二三四五六"}]},
                {"id": "bb", "title": "乙", "items": [{"id": "qb", "code": "qb", "type": "short_text", "title": "一二三四五六"}]},
                {"id": "bx", "title": "X", "items": [{"id": "qx", "code": "qx", "type": "short_text", "title": "一二三四五六"}]},
                {"id": "by", "title": "Y", "items": [{"id": "qy", "code": "qy", "type": "short_text", "title": "一二三四五六"}]}
              ],
              "flow": [
                {"type": "randomizer", "id": "r1", "mode": "assign", "arms": [
                  {"value": "A", "label": "甲组", "flow": [{"type": "block", "block": "ba"}]},
                  {"value": "B", "label": "乙组", "flow": [{"type": "block", "block": "bb"}]}
                ]},
                {"type": "randomizer", "id": "r2", "mode": "shuffle", "arms": [
                  {"value": "X", "label": "X", "flow": [{"type": "block", "block": "bx"}]},
                  {"value": "Y", "label": "Y", "flow": [{"type": "block", "block": "by"}]}
                ]},
                {"type": "end", "ending": "end_ok"}
              ],
              "endings": [{"id": "end_ok", "title": "结束"}]
            }""";

    private static Step shown(String node) {
        return new Step(node, true, false);
    }

    private static Step hidden(String node) {
        return new Step(node, false, false);
    }

    private static Step jumped(String node) {
        return new Step(node, true, true);
    }

    @Test
    void recordsEveryNodeInVisitOrder() {
        SurveyWalker.Result result = SurveyFixtures.build(JUMPS).walk(Map.of("q1", "a", "q4", "show"));

        assertThat(result.trace()).containsExactly(
                shown("block:b1"), shown("item:q1"), shown("item:q2"),
                shown("block:b2"), shown("item:q3"),
                shown("block:b3"), shown("item:q4"), shown("item:q5"),
                shown("ending:end_ok"));
    }

    @Test
    void skippedBlockAndHiddenItemAreRecordedAsNotShown() {
        SurveyWalker.Result result = SurveyFixtures.build(JUMPS).walk(Map.of());

        assertThat(result.trace()).containsExactly(
                shown("block:b1"), shown("item:q1"), shown("item:q2"),
                hidden("block:b2"),
                shown("block:b3"), shown("item:q4"), hidden("item:q5"),
                shown("ending:end_ok"));
        assertThat(result.path()).containsExactly("b1", "b3");
    }

    @Test
    void jumpIntoAnotherBlockAddsThatBlockFirst() {
        SurveyWalker.Result result = SurveyFixtures.build(JUMPS).walk(Map.of("q1", "b"));

        assertThat(result.trace()).containsExactly(
                shown("block:b1"), shown("item:q1"),
                jumped("block:b3"), jumped("item:q4"), hidden("item:q5"),
                shown("ending:end_ok"));
        assertThat(result.path()).containsExactly("b1", "b3");
    }

    @Test
    void jumpToEndingIsMarked() {
        SurveyWalker.Result result = SurveyFixtures.build(JUMPS).walk(Map.of("q1", "c"));

        assertThat(result.trace()).containsExactly(shown("block:b1"), shown("item:q1"), jumped("ending:end_x"));
        assertThat(result.ending()).isEqualTo("end_x");
    }

    @Test
    void randomizersRecordTheArmsActuallyWalked() {
        SurveyFixtures.Built built = SurveyFixtures.build(RANDOM);
        SurveyWalker.Result result = SurveyWalker.walk(built.compiled(),
                new SurveyWalker.Input(Map.of(), Map.of(), Map.of("r1", "B", "r2", List.of("Y", "X"))));

        assertThat(result.trace()).containsExactly(
                shown("randomizer:r1"), shown("block:bb"), shown("item:qb"),
                shown("randomizer:r2"), shown("block:by"), shown("item:qy"), shown("armEnd:r2:Y"),
                shown("block:bx"), shown("item:qx"), shown("armEnd:r2:X"),
                shown("ending:end_ok"));
    }
}
