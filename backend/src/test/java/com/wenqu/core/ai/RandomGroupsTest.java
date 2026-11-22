package com.wenqu.core.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AI-22：题组位于哪个随机分组的哪一组，流程可以嵌套。 */
class RandomGroupsTest {

    private static Map<String, Object> block(String id) {
        return Map.of("type", "block", "block", id);
    }

    @Test
    void nestedRandomizersInsideBranchAreJoinedOuterToInner() {
        Map<String, Object> inner = Map.of("type", "randomizer", "id", "r_inner", "mode", "assign", "arms", List.of(
                Map.of("value", "x", "label", "图片版", "flow", List.of(block("b_x"))),
                Map.of("value", "y", "label", "", "flow", List.of(block("b_y")))));
        Map<String, Object> outer = Map.of("type", "randomizer", "id", "r_outer", "mode", "assign", "saveAs", "场景组", "arms", List.of(
                Map.of("value", "a", "label", "场景 A", "flow", List.of(block("b_a"), inner)),
                Map.of("value", "b", "label", "场景 B", "flow", List.of(block("b_b")))));
        Map<String, Object> definition = Map.of("flow", List.of(
                block("b_start"),
                Map.of("type", "branch", "id", "br", "when", "{甲} = 1", "then", List.of(outer), "else", List.of(block("b_else"))),
                Map.of("type", "end", "ending", "end_done")));

        assertThat(RandomGroups.byBlock(definition)).isEqualTo(Map.of(
                "b_a", "随机分组「场景组」的「场景 A」组",
                "b_b", "随机分组「场景组」的「场景 B」组",
                "b_x", "随机分组「场景组」的「场景 A」组，随机分组「r_inner」的「图片版」组",
                "b_y", "随机分组「场景组」的「场景 A」组，随机分组「r_inner」的「y」组"));
    }

    @Test
    void shuffleRandomizersAreNotGroups() {
        Map<String, Object> definition = Map.of("flow", List.of(
                Map.of("type", "randomizer", "id", "r", "mode", "shuffle", "arms", List.of(
                        Map.of("value", "1", "label", "一", "flow", List.of(block("b_1"))),
                        Map.of("value", "2", "label", "二", "flow", List.of(block("b_2")))))));

        assertThat(RandomGroups.byBlock(definition)).isEmpty();
    }

    @Test
    void missingFlowGivesNoGroups() {
        assertThat(RandomGroups.byBlock(Map.of())).isEmpty();
    }
}
