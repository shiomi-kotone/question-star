package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.stats.ResponseOverview.Row;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResponseOverviewTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 16, 20, 0);
    private static final LocalDateTime LONG_AGO = NOW.minusHours(2);

    /**
     * 提交 2（用时 3000、1000）、可疑 1（2000）、拒绝知情同意 1、流失 2（2 小时没动的进行中、没有结束页的放弃）、
     * 填写中 1、无效 1、撤回 1。开始 = 2 + 1 + 1 + 2 + 1 = 7，完成 3，3 / 7 = 42.857% → 42.9%；
     * 用时中位数取完成的三份 1000、2000、3000 → 2000，无效答卷的用时 9000 不算。
     */
    @Test
    void countsFollowTheStreamRules() {
        ResponseOverview overview = ResponseOverview.of(List.of(
                new Row("submitted", "end_ok", LONG_AGO, 3000L),
                new Row("submitted", "end_ok", LONG_AGO, 1000L),
                new Row("flagged", "end_ok", LONG_AGO, 2000L),
                new Row("abandoned", "end_no", LONG_AGO, null),
                new Row("in_progress", null, LONG_AGO, null),
                new Row("abandoned", null, LONG_AGO, null),
                new Row("in_progress", null, NOW.minusMinutes(5), null),
                new Row("invalid", "end_ok", LONG_AGO, 9000L),
                new Row("withdrawn", "end_ok", LONG_AGO, 4000L)), NOW);

        assertThat(overview.started()).isEqualTo(7);
        assertThat(overview.submitted()).isEqualTo(2);
        assertThat(overview.flagged()).isEqualTo(1);
        assertThat(overview.declined()).isEqualTo(1);
        assertThat(overview.dropped()).isEqualTo(2);
        assertThat(overview.active()).isEqualTo(1);
        assertThat(overview.invalid()).isEqualTo(1);
        assertThat(overview.withdrawn()).isEqualTo(1);
        assertThat(overview.completionRate()).isEqualTo(42.9);
        assertThat(overview.medianDurationMs()).isEqualTo(2000);
        assertThat(overview.activeWindowMinutes()).isEqualTo(30);
    }

    @Test
    void medianOfEvenCountIsTheMiddleAverage() {
        List<Row> rows = List.of(1000L, 4000L, 2000L, 3000L).stream().map(ms -> new Row("submitted", "end_ok", LONG_AGO, ms)).toList();
        assertThat(ResponseOverview.of(rows, NOW).medianDurationMs()).isEqualTo(2500);
    }

    @Test
    void emptySurveyHasNoRateOrMedian() {
        ResponseOverview overview = ResponseOverview.of(List.of(), NOW);

        assertThat(overview.started()).isZero();
        assertThat(overview.completionRate()).isNull();
        assertThat(overview.medianDurationMs()).isNull();
    }

    /** 只有无效答卷时没有人“开始”，完成率为空，不是 0%。 */
    @Test
    void onlyInvalidResponsesHaveNoRate() {
        ResponseOverview overview = ResponseOverview.of(List.of(new Row("invalid", "end_ok", LONG_AGO, 1000L)), NOW);

        assertThat(overview.started()).isZero();
        assertThat(overview.invalid()).isEqualTo(1);
        assertThat(overview.completionRate()).isNull();
    }
}
