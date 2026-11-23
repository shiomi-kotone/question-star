package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 前后测配对比较（PKG-05）。期望值由 src/test/resources/stats/check_paired.py 独立算出。 */
class PairedComparisonTest {

    private static List<double[]> pairs(double[] pre, double[] post) {
        List<double[]> pairs = new ArrayList<>();
        for (int i = 0; i < pre.length; i++) {
            pairs.add(new double[] {pre[i], post[i]});
        }
        return pairs;
    }

    private static final PairedComparison.Outcome A = new PairedComparison.Outcome("a", "专注",
            pairs(new double[] {3, 2, 4, 1, 3}, new double[] {4, 4, 4, 4, 4}));
    private static final PairedComparison.Outcome C = new PairedComparison.Outcome("c", "压力",
            pairs(new double[] {5, 4, 3, 4, 5, 2}, new double[] {4, 4, 4, 4, 3, 3}));

    /** 差值 1、2、0、3、1：均值 1.4，标准差 √1.3 = 1.14，t = 2.746，df = 4，p = 0.0516，95% CI (−0.02, 2.82)，d_z = 1.23。 */
    @Test
    void pairedTTest() {
        Map<String, Object> result = PairedComparison.single(A);
        assertThat(result).containsEntry("n", 5).containsEntry("preMean", 2.6).containsEntry("postMean", 4.0).containsEntry("difference", 1.4)
                .containsEntry("sd", 1.14).containsEntry("statistic", 2.746).containsEntry("df", 4)
                .containsEntry("ciLow", -0.02).containsEntry("ciHigh", 2.82);
        assertThat((Double) result.get("pValue")).isCloseTo(0.051606, within(1e-5));
        assertThat(result.get("effect")).isEqualTo(Map.of("kind", "dz", "value", 1.23, "magnitude", "large"));
        // 5 对少于小样本的界限，提醒不稳定
        assertThat((List<String>) result.get("notes")).singleElement().asString().contains("只有 5 对");
    }

    /** 两个能检验的结果：p 0.0516 和 0.7412，Holm 后 0.1032 和 0.7412；差值全相同的一项不参与校正。 */
    @Test
    void holmAcrossOutcomesSkipsUntestable() {
        PairedComparison.Outcome constant = new PairedComparison.Outcome("b", "坚持", pairs(new double[] {2, 3, 4}, new double[] {3, 4, 5}));
        List<Map<String, Object>> results = PairedComparison.run(List.of(A, constant, C));
        assertThat((Double) results.get(0).get("pHolm")).isCloseTo(0.103212, within(1e-5));
        assertThat(results.get(0)).containsEntry("significant", false);
        assertThat(results.get(1)).containsEntry("pHolm", null).containsEntry("statistic", null).containsEntry("difference", 1.0).containsEntry("sd", 0.0);
        assertThat((List<String>) results.get(1).get("notes")).singleElement().asString().contains("标准差为 0");
        assertThat((Double) results.get(2).get("pHolm")).isCloseTo(0.741154, within(1e-5));
        assertThat(results.get(2)).containsEntry("difference", -0.17).containsEntry("statistic", -0.349);
        assertThat(((Map<?, ?>) results.get(2).get("effect")).get("magnitude")).isEqualTo("negligible");
    }

    @Test
    void tooFewPairs() {
        Map<String, Object> none = PairedComparison.single(new PairedComparison.Outcome("x", "x", List.of()));
        assertThat(none).containsEntry("n", 0).containsEntry("preMean", null).containsEntry("pValue", null);
        Map<String, Object> one = PairedComparison.single(new PairedComparison.Outcome("x", "x", pairs(new double[] {1}, new double[] {2})));
        assertThat((List<String>) one.get("notes")).singleElement().asString().contains("只有 1 对");
    }
}
