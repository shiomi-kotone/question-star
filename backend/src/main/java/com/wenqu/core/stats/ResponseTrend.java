package com.wenqu.core.stats;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 回收趋势（ANA-01）：按天数开始和完成的答卷。
 *
 * <ul>
 *   <li>started 按开始时间所在的日期，completed 按提交时间所在的日期，只有 submitted、flagged 算完成（同 {@link ResponseOutcome}）。</li>
 *   <li>无效、撤回的答卷不算开始，和回收概览（MGT-09）的“开始”同一口径。</li>
 *   <li>时间是数据库里存的本地时间（数据库时区），直接取日期部分，不再换算时区。</li>
 *   <li>范围从第一份答卷那天开始，到 today 为止，最多 days 天；超过时只留最后 days 天。没有答卷的日子补 0。</li>
 * </ul>
 */
public final class ResponseTrend {

    public static final int MAX_DAYS = 366;

    /** 一份答卷：开始时间、提交时间（没有提交为 null）和状态。 */
    public record Response(LocalDateTime startedAt, LocalDateTime submittedAt, String state) {}

    public record Day(LocalDate date, int started, int completed) {}

    private ResponseTrend() {
    }

    /**
     * @param today 数据库的当前日期。答卷日期晚于它时（时钟不一致），范围延到最后一份答卷那天。
     * @param days 1 到 {@link #MAX_DAYS}，超出范围时截到边界
     */
    public static List<Day> daily(List<Response> responses, LocalDate today, int days) {
        int limit = Math.clamp(days, 1, MAX_DAYS);
        LocalDate first = null;
        LocalDate last = today;
        for (Response response : responses) {
            for (LocalDate date : dates(response)) {
                first = first == null || date.isBefore(first) ? date : first;
                last = date.isAfter(last) ? date : last;
            }
        }
        if (first == null) {
            return List.of();
        }
        LocalDate start = first.isBefore(last.minusDays(limit - 1L)) ? last.minusDays(limit - 1L) : first;
        int size = (int) (last.toEpochDay() - start.toEpochDay()) + 1;
        int[] started = new int[size];
        int[] completed = new int[size];
        for (Response response : responses) {
            if (isStarted(response) && response.startedAt() != null) {
                add(started, start, response.startedAt().toLocalDate());
            }
            if (isCompleted(response) && response.submittedAt() != null) {
                add(completed, start, response.submittedAt().toLocalDate());
            }
        }
        List<Day> result = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            result.add(new Day(start.plusDays(i), started[i], completed[i]));
        }
        return result;
    }

    private static List<LocalDate> dates(Response response) {
        List<LocalDate> dates = new ArrayList<>(2);
        if (isStarted(response) && response.startedAt() != null) {
            dates.add(response.startedAt().toLocalDate());
        }
        if (isCompleted(response) && response.submittedAt() != null) {
            dates.add(response.submittedAt().toLocalDate());
        }
        return dates;
    }

    private static boolean isStarted(Response response) {
        return isCompleted(response) || "abandoned".equals(response.state()) || "in_progress".equals(response.state());
    }

    private static boolean isCompleted(Response response) {
        return "submitted".equals(response.state()) || "flagged".equals(response.state());
    }

    private static void add(int[] counts, LocalDate start, LocalDate date) {
        long index = date.toEpochDay() - start.toEpochDay();
        if (index >= 0 && index < counts.length) {
            counts[(int) index]++;
        }
    }
}
