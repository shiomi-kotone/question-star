package com.wenqu.core.scale;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.scale.ScalePostCheck.Finding;
import com.wenqu.core.scale.ScalePostCheck.Report;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ScalePostCheckTest {

    private final ScalePostCheck check = new ScalePostCheck();

    private static int clamp(double value) {
        return (int) Math.max(1, Math.min(5, Math.round(value)));
    }

    /** 两个相互独立的因子生成答卷，reverseE3 决定第三题是否真的反向作答。 */
    private static List<Map<String, Integer>> simulate(boolean e3IsReallyReversed, boolean f1FollowsEffort) {
        Random random = new Random(20261109L);
        List<Map<String, Integer>> responses = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            double effort = random.nextGaussian();
            double focus = random.nextGaussian();
            Map<String, Integer> answer = new HashMap<>();
            answer.put("e1", clamp(3 + effort + 0.4 * random.nextGaussian()));
            answer.put("e2", clamp(3 + effort + 0.4 * random.nextGaussian()));
            answer.put("e3", clamp(3 + (e3IsReallyReversed ? -effort : effort) + 0.4 * random.nextGaussian()));
            answer.put("f1", clamp(3 + (f1FollowsEffort ? effort : focus) + 0.4 * random.nextGaussian()));
            answer.put("f2", clamp(3 + focus + 0.4 * random.nextGaussian()));
            answer.put("f3", clamp(3 - focus + 0.4 * random.nextGaussian()));
            responses.add(answer);
        }
        return responses;
    }

    private static List<Finding> findings(Report report, String code) {
        return report.findings().stream().filter(finding -> finding.code().equals(code)).toList();
    }

    @Test
    void healthyDataRaisesNoWarnings() throws IOException {
        Report report = check.run(ScaleFixtures.demo(), simulate(true, false));
        assertThat(report.completeResponses()).isEqualTo(120);
        assertThat(report.findings()).isEmpty();
        assertThat(report.alphaByDimension().get("effort")).isGreaterThan(0.8);
    }

    @Test
    void wrongReverseFlagIsDetected() throws IOException {
        Report report = check.run(ScaleFixtures.demo(), simulate(false, false));
        assertThat(findings(report, "DIRECTION_SUSPECT")).extracting(Finding::item).containsExactly("e3");
    }

    @Test
    void itemFromAnotherDimensionIsDetected() throws IOException {
        Report report = check.run(ScaleFixtures.demo(), simulate(true, true));
        assertThat(findings(report, "DIMENSION_SUSPECT")).extracting(Finding::item).contains("f1");
    }

    @Test
    void smallSampleIsDisclosed() throws IOException {
        Report report = check.run(ScaleFixtures.demo(), simulate(true, false).subList(0, 10));
        assertThat(findings(report, "SMALL_SAMPLE")).hasSize(1);
    }

    @Test
    void incompleteResponsesAreExcluded() throws IOException {
        List<Map<String, Integer>> responses = new ArrayList<>(simulate(true, false));
        Map<String, Integer> partial = new HashMap<>(responses.get(0));
        partial.remove("f3");
        responses.set(0, partial);
        assertThat(check.run(ScaleFixtures.demo(), responses).completeResponses()).isEqualTo(119);
    }
}
