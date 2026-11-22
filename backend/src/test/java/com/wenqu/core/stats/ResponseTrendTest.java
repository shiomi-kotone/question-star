package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.stats.ResponseTrend.Day;
import com.wenqu.core.stats.ResponseTrend.Response;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** ANA-01 回收趋势。每天的数字都是对着输入手数的。 */
class ResponseTrendTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);

    private static LocalDateTime at(int day, int hour, int minute) {
        return LocalDateTime.of(2026, 11, day, hour, minute);
    }

    @Test
    void fillsGapsWithZeroUpToToday() {
        List<Response> responses = List.of(
                new Response(at(13, 10, 0), at(13, 10, 20), "submitted"),
                new Response(at(13, 11, 0), null, "in_progress"),
                new Response(at(15, 9, 0), at(15, 9, 30), "flagged"));
        assertThat(ResponseTrend.daily(responses, TODAY, 30)).containsExactly(
                new Day(LocalDate.of(2026, 11, 13), 2, 1),
                new Day(LocalDate.of(2026, 11, 14), 0, 0),
                new Day(LocalDate.of(2026, 11, 15), 1, 1),
                new Day(LocalDate.of(2026, 11, 16), 0, 0),
                new Day(LocalDate.of(2026, 11, 17), 0, 0));
    }

    @Test
    void startAndSubmitAcrossMidnightCountOnTheirOwnDays() {
        // 23:50 开始、次日 00:10 提交：开始算 16 日，完成算 17 日。日期取数据库存的本地时间，不换算时区。
        List<Response> responses = List.of(new Response(at(16, 23, 50), at(17, 0, 10), "submitted"));
        assertThat(ResponseTrend.daily(responses, TODAY, 30)).containsExactly(
                new Day(LocalDate.of(2026, 11, 16), 1, 0),
                new Day(LocalDate.of(2026, 11, 17), 0, 1));
    }

    @Test
    void onlySubmittedAndFlaggedCountAsCompletedAndInvalidIsNotStarted() {
        List<Response> responses = List.of(
                new Response(at(17, 8, 0), at(17, 8, 5), "invalid"),
                new Response(at(17, 8, 0), at(17, 8, 5), "withdrawn"),
                new Response(at(17, 8, 0), null, "abandoned"),
                new Response(at(17, 9, 0), at(17, 9, 5), "submitted"));
        assertThat(ResponseTrend.daily(responses, TODAY, 30)).containsExactly(new Day(TODAY, 2, 1));
    }

    @Test
    void keepsOnlyTheLastDaysWhenTheRangeIsLonger() {
        List<Response> responses = List.of(
                new Response(at(1, 8, 0), at(1, 8, 5), "submitted"),
                new Response(at(16, 8, 0), at(16, 8, 5), "submitted"));
        assertThat(ResponseTrend.daily(responses, TODAY, 3)).containsExactly(
                new Day(LocalDate.of(2026, 11, 15), 0, 0),
                new Day(LocalDate.of(2026, 11, 16), 1, 1),
                new Day(LocalDate.of(2026, 11, 17), 0, 0));
    }

    @Test
    void noResponsesGiveAnEmptySeries() {
        assertThat(ResponseTrend.daily(List.of(), TODAY, 30)).isEmpty();
        assertThat(ResponseTrend.daily(List.of(new Response(at(17, 8, 0), null, "invalid")), TODAY, 30)).isEmpty();
    }

    @Test
    void responsesAfterTodayExtendTheRange() {
        // 数据库日期和答卷时间不一致时（例如手动改过时间），范围延到最后一份答卷，不丢数据。
        List<Response> responses = List.of(new Response(LocalDateTime.of(2026, 11, 18, 1, 0), null, "in_progress"));
        assertThat(ResponseTrend.daily(responses, TODAY, 30)).containsExactly(new Day(LocalDate.of(2026, 11, 18), 1, 0));
    }

    @Test
    void daysAreClamped() {
        List<Response> responses = List.of(new Response(at(10, 8, 0), null, "in_progress"));
        assertThat(ResponseTrend.daily(responses, TODAY, 0)).containsExactly(new Day(TODAY, 0, 0));
    }
}
