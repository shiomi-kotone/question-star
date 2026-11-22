package com.wenqu.core.runtime;

import static com.wenqu.core.runtime.SurveyFixtures.block;
import static com.wenqu.core.runtime.SurveyFixtures.build;
import static com.wenqu.core.runtime.SurveyFixtures.flowBlock;
import static com.wenqu.core.runtime.SurveyFixtures.flowEnd;
import static com.wenqu.core.runtime.SurveyFixtures.item;
import static com.wenqu.core.runtime.SurveyFixtures.one;
import static com.wenqu.core.runtime.SurveyFixtures.seq;
import static com.wenqu.core.runtime.SurveyFixtures.survey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** LOG-15：随机节点来自真实编译产物，Random 用固定种子，结果可复现。 */
class RandomAssignerTest {

    private static final long SEED = 20261109L;
    private static final int DRAWS = 20_000;
    private static final RandomAssigner.Counts NO_ONE = (randomizer, arm) -> 0;

    /** weights 为 null 时不写权重。balance 为 null 时不写该字段，由读取器补默认值 even。 */
    private static Map<String, Object> compiled(String mode, String balance, List<String> arms, int[] weights) {
        List<String> blocks = new ArrayList<>();
        List<String> armJson = new ArrayList<>();
        for (int i = 0; i < arms.size(); i++) {
            String arm = arms.get(i);
            blocks.add(block("b" + arm, List.of(item("q" + arm, "number", true))));
            String weight = weights == null ? "" : ", \"weight\": " + weights[i];
            armJson.add("{\"value\": \"%s\", \"label\": \"%s组\"%s, \"flow\": %s}".formatted(arm, arm, weight, seq(flowBlock("b" + arm))));
        }
        String balanceField = balance == null ? "" : ", \"balance\": \"" + balance + "\"";
        String randomizer = "{\"type\": \"randomizer\", \"id\": \"r1\", \"mode\": \"%s\"%s, \"arms\": %s}".formatted(mode, balanceField, seq(armJson));
        return build(survey(seq(blocks), seq(randomizer, flowEnd()))).compiled();
    }

    private static Map<String, Object> assign(String balance, String... arms) {
        return compiled("assign", balance, List.of(arms), null);
    }

    private static RandomAssigner.Counts counts(Map<String, Long> filled) {
        return (randomizer, arm) -> filled.getOrDefault(arm, 0L);
    }

    private static Map<String, Integer> draw(Map<String, Object> compiled, RandomAssigner.Counts counts, int times) {
        RandomAssigner assigner = new RandomAssigner(new Random(SEED));
        Map<String, Integer> tally = new HashMap<>();
        for (int i = 0; i < times; i++) {
            tally.merge((String) assigner.assign(compiled, counts).get("r1"), 1, Integer::sum);
        }
        return tally;
    }

    private static double share(Map<String, Integer> tally, String arm, int total) {
        return tally.getOrDefault(arm, 0) / (double) total;
    }

    @Test
    void surveyWithoutRandomizerGetsEmptyAssignments() {
        Map<String, Object> compiled = build(one(item("q1", "number", true))).compiled();

        assertThat(new RandomAssigner(new Random(SEED)).assign(compiled, NO_ONE)).isEmpty();
    }

    @Test
    void balanceDefaultsToEvenWhenNotWritten() {
        Map<String, Integer> tally = draw(assign(null, "A", "B"), counts(Map.of("A", 1L)), 200);

        assertThat(tally).containsOnlyKeys("B");
    }

    @Test
    void evenAlwaysPicksTheLeastFilledArm() {
        Map<String, Integer> tally = draw(assign("even", "A", "B", "C"), counts(Map.of("A", 5L, "B", 2L, "C", 9L)), 500);

        assertThat(tally).containsOnlyKeys("B");
    }

    @Test
    void evenBreaksTiesRandomlyAmongTheLeastFilled() {
        Map<String, Integer> tally = draw(assign("even", "A", "B", "C"), counts(Map.of("A", 3L, "B", 3L, "C", 4L)), DRAWS);

        assertThat(tally).containsOnlyKeys("A", "B");
        assertThat(share(tally, "A", DRAWS)).isCloseTo(0.5, within(0.02));
    }

    @Test
    void evenWithAllArmsTiedIsUniform() {
        Map<String, Integer> tally = draw(assign("even", "A", "B", "C"), NO_ONE, DRAWS);

        for (String arm : List.of("A", "B", "C")) {
            assertThat(share(tally, arm, DRAWS)).isCloseTo(1.0 / 3, within(0.02));
        }
    }

    @Test
    void evenKeepsArmsWithinOneWhenCountsAreUpdated() {
        Map<String, Object> compiled = assign("even", "A", "B", "C");
        RandomAssigner assigner = new RandomAssigner(new Random(SEED));
        Map<String, Long> filled = new HashMap<>();
        for (int i = 0; i < 301; i++) {
            filled.merge((String) assigner.assign(compiled, counts(filled)).get("r1"), 1L, Long::sum);
            long max = filled.values().stream().mapToLong(Long::longValue).max().orElse(0);
            long min = filled.size() < 3 ? 0 : filled.values().stream().mapToLong(Long::longValue).min().orElse(0);
            assertThat(max - min).isLessThanOrEqualTo(1);
        }
    }

    @Test
    void countsAreAskedWithTheRandomizerId() {
        Set<String> asked = new HashSet<>();
        new RandomAssigner(new Random(SEED)).assign(assign("even", "A", "B"), (randomizer, arm) -> {
            asked.add(randomizer + "/" + arm);
            return 0;
        });

        assertThat(asked).containsExactlyInAnyOrder("r1/A", "r1/B");
    }

    @Test
    void weightedProportionsApproachWeights() {
        // 权重 7:2:1。n=20000 时比例的标准差不超过 sqrt(0.7*0.3/20000)≈0.0032，容差取 0.015。
        Map<String, Object> compiled = compiled("assign", "weighted", List.of("A", "B", "C"), new int[] {7, 2, 1});
        Map<String, Integer> tally = draw(compiled, NO_ONE, DRAWS);

        assertThat(share(tally, "A", DRAWS)).isCloseTo(0.7, within(0.015));
        assertThat(share(tally, "B", DRAWS)).isCloseTo(0.2, within(0.015));
        assertThat(share(tally, "C", DRAWS)).isCloseTo(0.1, within(0.015));
    }

    @Test
    void weightedIgnoresExistingCounts() {
        Map<String, Object> compiled = compiled("assign", "weighted", List.of("A", "B"), new int[] {3, 1});
        Map<String, Integer> tally = draw(compiled, counts(Map.of("A", 1_000_000L)), DRAWS);

        assertThat(share(tally, "A", DRAWS)).isCloseTo(0.75, within(0.015));
    }

    @Test
    void zeroWeightArmIsNeverChosen() {
        Map<String, Object> compiled = compiled("assign", "weighted", List.of("A", "B"), new int[] {0, 1});

        assertThat(draw(compiled, NO_ONE, 2_000)).containsOnlyKeys("B");
    }

    @Test
    void randomIsUniformAndIgnoresExistingCounts() {
        Map<String, Integer> tally = draw(assign("random", "A", "B"), counts(Map.of("A", 1_000_000L)), DRAWS);

        assertThat(share(tally, "A", DRAWS)).isCloseTo(0.5, within(0.02));
        assertThat(share(tally, "B", DRAWS)).isCloseTo(0.5, within(0.02));
    }

    private static List<?> shuffled(Map<String, Object> compiled, long seed) {
        return (List<?>) new RandomAssigner(new Random(seed)).assign(compiled, NO_ONE).get("r1");
    }

    @Test
    void shuffleReturnsAPermutationOfAllArms() {
        Map<String, Object> compiled = compiled("shuffle", null, List.of("A", "B", "C", "D"), null);

        for (long seed = 0; seed < 50; seed++) {
            assertThat(shuffled(compiled, seed)).hasSize(4).doesNotHaveDuplicates()
                    .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.list(String.class))
                    .containsExactlyInAnyOrder("A", "B", "C", "D");
        }
    }

    @Test
    void differentSeedsGiveDifferentOrdersAndSameSeedRepeats() {
        Map<String, Object> compiled = compiled("shuffle", null, List.of("A", "B", "C", "D"), null);
        Set<List<?>> orders = new HashSet<>();
        for (long seed = 0; seed < 50; seed++) {
            orders.add(shuffled(compiled, seed));
        }

        assertThat(orders).hasSizeGreaterThan(1);
        assertThat(shuffled(compiled, 7)).isEqualTo(shuffled(compiled, 7));
    }
    // ---------- 走到时才分配 ----------

    @Test
    void sessionStartOnlyFixesShuffleOrders() {
        assertThat(new RandomAssigner(new Random(SEED)).assignShuffles(assign("even", "A", "B"))).isEmpty();
        Map<String, Object> shuffles = new RandomAssigner(new Random(SEED)).assignShuffles(compiled("shuffle", null, List.of("A", "B", "C"), null));
        assertThat(shuffles).containsOnlyKeys("r1");
        assertThat((List<?>) shuffles.get("r1")).hasSize(3);
    }

    @Test
    void assignOneFillsTheSmallestArmOfThatRandomizer() {
        RandomAssigner assigner = new RandomAssigner(new Random(SEED));
        Map<String, Object> compiled = assign("even", "A", "B", "C");
        assertThat(assigner.assignOne(compiled, "r1", counts(Map.of("A", 3L, "B", 1L, "C", 2L)))).isEqualTo("B");

        Map<String, Long> filled = new HashMap<>();
        for (int i = 0; i < 300; i++) {
            filled.merge(assigner.assignOne(compiled, "r1", counts(filled)), 1L, Long::sum);
        }
        assertThat(filled).containsEntry("A", 100L).containsEntry("B", 100L).containsEntry("C", 100L);
    }

    @Test
    void assignOneRejectsUnknownRandomizer() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new RandomAssigner(new Random(SEED)).assignOne(assign("even", "A", "B"), "r9", NO_ONE))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
