package com.wenqu.core.stats;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 回收概览（MGT-09）。答卷去向按 {@link ResponseOutcome} 分类，和水流图同一套规则：
 * started = submitted + flagged + declined + screened + dropped + active，无效和撤回不算开始，单独列出。
 * 水流图按一个发布版本统计，概览按问卷的全部版本统计，只有一个版本时两边的数字相同。
 *
 * @param completionRate 完成率（完成 / 开始）的百分数，保留一位小数；还没有人开始时为 null
 * @param medianDurationMs 已完成答卷用时的中位数；没有用时数据时为 null
 */
public record ResponseOverview(
        long started,
        long submitted,
        long flagged,
        long declined,
        long screened,
        long dropped,
        long active,
        long invalid,
        long withdrawn,
        Double completionRate,
        Long medianDurationMs,
        int activeWindowMinutes) {

    /** 一份非测试答卷里概览需要的字段。 */
    public record Row(String state, String ending, LocalDateTime updatedAt, Long durationMs, boolean screened) {
        public Row(String state, String ending, LocalDateTime updatedAt, Long durationMs) {
            this(state, ending, updatedAt, durationMs, false);
        }
    }

    /** @param now 数据库的当前时间，和 updated_at 用同一个时钟 */
    public static ResponseOverview of(List<Row> rows, LocalDateTime now) {
        long submitted = 0;
        long flagged = 0;
        long declined = 0;
        long screened = 0;
        long dropped = 0;
        long active = 0;
        long invalid = 0;
        long withdrawn = 0;
        List<Long> durations = new ArrayList<>();
        for (Row row : rows) {
            ResponseOutcome outcome = ResponseOutcome.classify(row.state(), row.ending(), row.updatedAt(), now, row.screened());
            if (outcome == null) {
                if ("invalid".equals(row.state())) {
                    invalid++;
                } else if ("withdrawn".equals(row.state())) {
                    withdrawn++;
                }
                continue;
            }
            switch (outcome) {
                case COMPLETED -> {
                    if ("flagged".equals(row.state())) {
                        flagged++;
                    } else {
                        submitted++;
                    }
                    if (row.durationMs() != null) {
                        durations.add(row.durationMs());
                    }
                }
                case DECLINED -> declined++;
                case SCREENED -> screened++;
                case DROPPED -> dropped++;
                case ACTIVE -> active++;
            }
        }
        long started = submitted + flagged + declined + screened + dropped + active;
        return new ResponseOverview(started, submitted, flagged, declined, screened, dropped, active, invalid, withdrawn,
                started == 0 ? null : percent(submitted + flagged, started), median(durations), ResponseOutcome.ACTIVE_WINDOW_MINUTES);
    }

    private static double percent(long part, long whole) {
        return BigDecimal.valueOf(part * 100.0 / whole).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static Long median(List<Long> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<Long> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return sorted.get(middle);
        }
        return Math.round((sorted.get(middle - 1) + sorted.get(middle)) / 2.0);
    }
}
