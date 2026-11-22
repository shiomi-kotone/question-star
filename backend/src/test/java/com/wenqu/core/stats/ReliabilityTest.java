package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/** 期望值由一个不依赖项目代码的 Python 脚本独立算出。 */
class ReliabilityTest {

    private static final double[][] DATA = {
        {4, 5, 4},
        {3, 4, 3},
        {5, 5, 5},
        {2, 3, 2},
        {4, 4, 3},
        {1, 2, 2},
    };

    @Test
    void cronbachAlphaMatchesIndependentCalculation() {
        assertThat(Reliability.cronbachAlpha(DATA)).isCloseTo(0.9661016949152543, within(1e-12));
    }

    @Test
    void correctedItemTotalMatchesIndependentCalculation() {
        assertThat(Reliability.correctedItemTotal(DATA, 0)).isCloseTo(0.9533497467587487, within(1e-12));
        assertThat(Reliability.correctedItemTotal(DATA, 1)).isCloseTo(0.9497111242436803, within(1e-12));
        assertThat(Reliability.correctedItemTotal(DATA, 2)).isCloseTo(0.9184854353654605, within(1e-12));
    }

    @Test
    void alphaIfDeletedMatchesIndependentCalculation() {
        assertThat(Reliability.alphaIfDeleted(DATA, 0)).isCloseTo(0.9487179487179487, within(1e-12));
        assertThat(Reliability.alphaIfDeleted(DATA, 1)).isCloseTo(0.9400000000000002, within(1e-12));
        assertThat(Reliability.alphaIfDeleted(DATA, 2)).isCloseTo(0.9607843137254901, within(1e-12));
    }

    @Test
    void constantAnswersCannotProduceAlpha() {
        double[][] constant = {{3, 3}, {3, 3}, {3, 3}};
        assertThat(Reliability.cronbachAlpha(constant)).isNaN();
    }
}
