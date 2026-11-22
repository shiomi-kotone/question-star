package com.wenqu.core.scale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wenqu.core.scale.ScaleScorer.ScoreResult;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ScaleScorerTest {

    private final ScaleScorer scorer = new ScaleScorer();

    private static ScoreResult find(List<ScoreResult> results, String id) {
        return results.stream().filter(result -> result.id().equals(id)).findFirst().orElseThrow();
    }

    private static Map<String, Integer> sus(int odd, int even) {
        Map<String, Integer> answers = new HashMap<>();
        for (int i = 1; i <= 10; i++) {
            answers.put("q" + i, i % 2 == 1 ? odd : even);
        }
        return answers;
    }

    @Test
    void susFormulaMatchesPublishedRange() throws IOException {
        ScaleDefinition scale = ScaleFixtures.resource("sus-formula.json");
        assertThat(find(scorer.score(scale, sus(3, 3)), "total").value()).isEqualTo(50.0);
        assertThat(find(scorer.score(scale, sus(5, 1)), "total").value()).isEqualTo(100.0);
        assertThat(find(scorer.score(scale, sus(1, 5)), "total").value()).isEqualTo(0.0);
        assertThat(find(scorer.score(scale, sus(4, 2)), "total").value()).isEqualTo(75.0);
    }

    @Test
    void requireAllGivesNoScoreWhenAnItemIsMissing() throws IOException {
        Map<String, Integer> answers = sus(3, 3);
        answers.remove("q7");
        ScoreResult result = find(scorer.score(ScaleFixtures.resource("sus-formula.json"), answers), "total");
        assertThat(result.status()).isEqualTo("insufficient");
        assertThat(result.value()).isNull();
        assertThat(result.answered()).isEqualTo(9);
    }

    @Test
    void reverseItemsAreFlippedBeforeAveraging() throws IOException {
        ScoreResult effort = find(scorer.score(ScaleFixtures.demo(), Map.of("e1", 5, "e2", 4, "e3", 2)), "effort");
        assertThat(effort.value()).isEqualTo(4.33);
        assertThat(effort.rangeMin()).isEqualTo(1.0);
        assertThat(effort.rangeMax()).isEqualTo(5.0);
        assertThat(effort.midpoint()).isEqualTo(3.0);
        assertThat(effort.relativeToMidpoint()).isEqualTo("above");
    }

    @Test
    void minAnsweredAllowsPartialDimensions() throws IOException {
        ScaleDefinition demo = ScaleFixtures.demo();
        assertThat(find(scorer.score(demo, Map.of("e1", 5, "e2", 4)), "effort").value()).isEqualTo(4.5);
        assertThat(find(scorer.score(demo, Map.of("e1", 5)), "effort").status()).isEqualTo("insufficient");
    }

    @Test
    void recodedOptionsUseScoreInsteadOfValue() throws IOException {
        ScaleDefinition scale = ScaleFixtures.resource("recode-formula.json");
        assertThat(find(scorer.score(scale, Map.of("a", 1, "b", 3, "c", 5)), "mean_score").value()).isEqualTo(50.0);
    }

    @Test
    void sumWithMissingItemIsProrated() throws IOException {
        ScaleDefinition scale = ScaleFixtures.resource("recode-formula.json");
        assertThat(find(scorer.score(scale, Map.of("a", 1, "b", 2)), "sum_score").value()).isEqualTo(262.5);
    }

    @Test
    void noNormMeansNoPercentile() throws IOException {
        ScoreResult result = find(scorer.score(ScaleFixtures.demo(), Map.of("e1", 3, "e2", 3, "e3", 3)), "effort");
        assertThat(result.percentile()).isNull();
        assertThat(result.zScore()).isNull();
        assertThat(result.relativeToMidpoint()).isEqualTo("equal");
    }

    @Test
    void normalNormGivesZScoreAndPercentile() throws IOException {
        ScaleDefinition scale = ScaleFixtures.resource("recode-formula.json");
        ScoreResult result = find(scorer.score(scale, Map.of("a", 2, "b", 3, "c", 3)), "normal_score");
        assertThat(result.value()).isEqualTo(58.33);
        assertThat(result.zScore()).isEqualTo(0.83);
        assertThat(result.percentile()).isEqualTo(79.8);
    }

    @Test
    void tableNormInterpolatesBetweenPoints() throws IOException {
        ScaleDefinition scale = ScaleFixtures.resource("recode-formula.json");
        ScoreResult result = find(scorer.score(scale, Map.of("a", 2, "b", 2, "c", 2)), "table_score");
        assertThat(result.value()).isEqualTo(75.0);
        assertThat(result.percentile()).isEqualTo(70.0);
    }

    @Test
    void unknownOptionValueIsRejected() throws IOException {
        ScaleDefinition demo = ScaleFixtures.demo();
        assertThatThrownBy(() -> scorer.score(demo, Map.of("e1", 9)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("e1");
    }
}
