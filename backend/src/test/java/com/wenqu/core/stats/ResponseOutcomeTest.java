package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class ResponseOutcomeTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 16, 20, 0);

    private static ResponseOutcome classify(String state, String ending, LocalDateTime updatedAt) {
        return ResponseOutcome.classify(state, ending, updatedAt, NOW);
    }

    @Test
    void submittedAndFlaggedAreCompleted() {
        assertThat(classify("submitted", "end_ok", NOW.minusDays(3))).isEqualTo(ResponseOutcome.COMPLETED);
        assertThat(classify("flagged", "end_ok", null)).isEqualTo(ResponseOutcome.COMPLETED);
    }

    @Test
    void abandonedWithEndingDeclinedConsent() {
        assertThat(classify("abandoned", "end_no", NOW.minusDays(3))).isEqualTo(ResponseOutcome.DECLINED);
        assertThat(classify("abandoned", null, NOW)).isEqualTo(ResponseOutcome.DROPPED);
        assertThat(classify("abandoned", "", NOW)).isEqualTo(ResponseOutcome.DROPPED);
    }

    /** 窗口 30 分钟：29 分 59 秒前保存过算填写中，正好 30 分钟前或更早算流失，没有保存时间也算流失。 */
    @Test
    void inProgressIsActiveOnlyWithinTheWindow() {
        assertThat(classify("in_progress", null, NOW.minusMinutes(29).minusSeconds(59))).isEqualTo(ResponseOutcome.ACTIVE);
        assertThat(classify("in_progress", null, NOW.minusMinutes(30))).isEqualTo(ResponseOutcome.DROPPED);
        assertThat(classify("in_progress", null, NOW.minusHours(2))).isEqualTo(ResponseOutcome.DROPPED);
        assertThat(classify("in_progress", null, null)).isEqualTo(ResponseOutcome.DROPPED);
    }

    @Test
    void invalidAndWithdrawnDoNotTakePart() {
        assertThat(classify("invalid", "end_ok", NOW)).isNull();
        assertThat(classify("withdrawn", "end_ok", NOW)).isNull();
    }
}
