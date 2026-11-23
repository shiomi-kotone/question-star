package com.wenqu.core.stats;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.math3.stat.inference.ChiSquareTest;

/**
 * 渠道分析（DST-16）：比较各个投放链接的回收情况。每个链接的数字用回收概览（{@link ResponseOverview}）的同一套规则，
 * 所以各链接加起来和概览对得上。
 *
 * <p>完成率差异用卡方检验：行是链接，列是“完成”和“没完成”。没完成 = 开始 − 完成 − 填写中 − 配额已满：
 * 还在填的人可能马上就交；被配额筛掉是样本构成的事，和渠道好不好无关，都不算进检验。只有一个链接有人开始、或者所有人都完成（或都没完成）时不检验。
 * 期望频数小于 5 的格子超过 20% 时标记 lowExpected，结论要谨慎。
 */
public final class ChannelComparison {

    static final double ALPHA = 0.05;

    private ChannelComparison() {}

    /** @param invited 名单人数，公开链接为 null；opened 名单里打开过链接的人数 */
    public record Input(long id, String name, boolean roster, Long invited, Long opened, List<ResponseOverview.Row> rows) {}

    /**
     * inTest：这个链接进了完成率的卡方检验（有人完成或离开）；testRate 是检验口径的完成率 = 完成 / (完成 + 没完成)，
     * 不算填写中和配额已满。说“最高、最低”要用这两个字段，否则会和检验用的不是同一批人。
     */
    public record Channel(long id, String name, boolean roster, Long invited, Long opened, ResponseOverview overview, Double responseRate,
                          boolean inTest, Double testRate) {}

    public record Test(double chiSquare, int df, double pValue, boolean significant, boolean lowExpected, double cramersV, long n) {}

    /** completion 为 null 时 skipped 说明原因。 */
    public record Result(List<Channel> channels, Test completion, String skipped) {}

    public static Result compare(List<Input> inputs, LocalDateTime now) {
        List<Channel> channels = new ArrayList<>();
        List<long[]> table = new ArrayList<>();
        for (Input input : inputs) {
            ResponseOverview overview = ResponseOverview.of(input.rows(), now);
            long completed = overview.submitted() + overview.flagged();
            // 名单链接的回复率：完成人数 / 名单人数。
            Double responseRate = input.invited() == null || input.invited() == 0 ? null : percent(completed, input.invited());
            long notCompleted = overview.started() - completed - overview.active() - overview.screened();
            boolean inTest = completed + notCompleted > 0;
            channels.add(new Channel(input.id(), input.name(), input.roster(), input.invited(), input.opened(), overview, responseRate,
                    inTest, inTest ? percent(completed, completed + notCompleted) : null));
            if (inTest) {
                table.add(new long[] {completed, notCompleted});
            }
        }
        if (table.size() < 2) {
            return new Result(channels, null, "至少两个链接有人填完或离开后才能比较完成率");
        }
        long completedTotal = table.stream().mapToLong(row -> row[0]).sum();
        long notCompletedTotal = table.stream().mapToLong(row -> row[1]).sum();
        if (completedTotal == 0 || notCompletedTotal == 0) {
            return new Result(channels, null, completedTotal == 0 ? "还没有人完成，不用比较" : "开始的人都完成了，各链接没有差别");
        }
        long[][] counts = table.toArray(long[][]::new);
        ChiSquareTest test = new ChiSquareTest();
        double statistic = test.chiSquare(counts);
        double p = test.chiSquareTest(counts);
        long n = completedTotal + notCompletedTotal;
        double cramersV = Math.sqrt(statistic / n);
        return new Result(channels, new Test(round(statistic, 2), counts.length - 1, p, p < ALPHA, lowExpected(counts, completedTotal, notCompletedTotal, n),
                round(cramersV, 3), n), null);
    }

    private static boolean lowExpected(long[][] counts, long completedTotal, long notCompletedTotal, long n) {
        int low = 0;
        for (long[] row : counts) {
            long rowTotal = row[0] + row[1];
            if ((double) rowTotal * completedTotal / n < 5) {
                low++;
            }
            if ((double) rowTotal * notCompletedTotal / n < 5) {
                low++;
            }
        }
        return low > 0.2 * counts.length * 2;
    }

    private static double percent(long part, long whole) {
        return round(part * 100.0 / whole, 1);
    }

    private static double round(double value, int digits) {
        return java.math.BigDecimal.valueOf(value).setScale(digits, java.math.RoundingMode.HALF_UP).doubleValue();
    }
}
