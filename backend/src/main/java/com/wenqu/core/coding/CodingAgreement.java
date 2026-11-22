package com.wenqu.core.coding;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 开放题编码（RSP-07、AI-15）里 AI 建议和研究者编码的一致性。
 *
 * <p>只算两边都看过的回答：AI 给过建议、研究者也复核过。每个编码是一个是/否判断，2×2 表里
 * a 两边都选、b 只有 AI 选、c 只有研究者选、d 两边都没选，n = a + b + c + d：
 * <pre>
 * 观察一致率 po = (a + d) / n
 * 期望一致率 pe = ((a + b) / n)·((a + c) / n) + ((c + d) / n)·((b + d) / n)
 * Cohen's κ  = (po − pe) / (1 − pe)；pe = 1（两边对所有回答都一样）时 κ 没有定义，记为 null
 * </pre>
 * 合计把所有编码的 2×2 表加在一起再算一次。κ 衡量的是一致，不是对错：研究者整批采纳 AI 建议时 κ 自然很高，
 * 所以页面默认“先独立编码再看 AI 建议”。
 */
public final class CodingAgreement {

    private CodingAgreement() {
    }

    /** 一条回答上两边选的编码。 */
    public record Decision(Set<Long> ai, Set<Long> human) {}

    public record CodeAgreement(long codeId, int both, int aiOnly, int humanOnly, int neither, Double kappa) {}

    /** percent 是观察一致率（百分比，一位小数）；answers 是参与计算的回答数。 */
    public record Result(int answers, List<CodeAgreement> codes, Double kappa, Double percent) {}

    public static Result compute(List<Long> codebook, List<Decision> decisions) {
        List<CodeAgreement> codes = new ArrayList<>();
        int a = 0;
        int b = 0;
        int c = 0;
        int d = 0;
        for (long code : codebook) {
            int both = 0;
            int aiOnly = 0;
            int humanOnly = 0;
            int neither = 0;
            for (Decision decision : decisions) {
                boolean ai = decision.ai().contains(code);
                boolean human = decision.human().contains(code);
                if (ai && human) {
                    both++;
                } else if (ai) {
                    aiOnly++;
                } else if (human) {
                    humanOnly++;
                } else {
                    neither++;
                }
            }
            codes.add(new CodeAgreement(code, both, aiOnly, humanOnly, neither, kappa(both, aiOnly, humanOnly, neither)));
            a += both;
            b += aiOnly;
            c += humanOnly;
            d += neither;
        }
        int n = a + b + c + d;
        Double percent = n == 0 ? null : round((a + d) * 100.0 / n, 1);
        return new Result(decisions.size(), codes, kappa(a, b, c, d), percent);
    }

    static Double kappa(int a, int b, int c, int d) {
        int n = a + b + c + d;
        if (n == 0) {
            return null;
        }
        double po = (double) (a + d) / n;
        double pe = ((double) (a + b) / n) * ((double) (a + c) / n) + ((double) (c + d) / n) * ((double) (b + d) / n);
        if (pe >= 1) {
            return null;
        }
        return round((po - pe) / (1 - pe), 3);
    }

    private static double round(double value, int digits) {
        return BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP).doubleValue();
    }
}
