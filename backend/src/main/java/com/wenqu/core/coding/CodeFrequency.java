package com.wenqu.core.coding;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 开放题编码的频数（RSP-07）：只数研究者复核过的回答，AI 的建议不算。
 *
 * <pre>
 * 频数   每个编码被归入的回答条数；一条回答可以归入多个编码，所以占比之和可能超过 100%
 * 占比   频数 ÷ 已复核的回答数，百分比保留一位小数；还没有复核过的回答时为 null
 * 未归类 复核过、但一个编码都没选的回答条数
 * 顺序   频数从高到低，相同时按编码表的顺序
 * </pre>
 */
public final class CodeFrequency {

    private CodeFrequency() {
    }

    /** 编码表里的一个编码。 */
    public record Code(long id, String label) {}

    public record Count(long codeId, String label, int count, Double percent) {}

    public record Result(int reviewed, List<Count> codes, int uncoded) {}

    /** reviewed 是每条已复核回答上研究者选的编码编号。 */
    public static Result of(List<Code> codebook, List<Set<Long>> reviewed) {
        List<Count> counts = new ArrayList<>();
        for (Code code : codebook) {
            int count = (int) reviewed.stream().filter(chosen -> chosen.contains(code.id())).count();
            counts.add(new Count(code.id(), code.label(), count, percent(count, reviewed.size())));
        }
        List<Count> sorted = new ArrayList<>(counts);
        sorted.sort(Comparator.comparingInt(Count::count).reversed());
        int uncoded = (int) reviewed.stream().filter(chosen -> chosen.stream().noneMatch(id -> codebook.stream().anyMatch(code -> code.id() == id))).count();
        return new Result(reviewed.size(), sorted, uncoded);
    }

    private static Double percent(int count, int total) {
        if (total == 0) {
            return null;
        }
        return BigDecimal.valueOf(count * 100.0 / total).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }
}
