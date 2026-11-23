package com.wenqu.core.stats;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.math3.distribution.TDistribution;

/**
 * 前后测的配对比较（PKG-05）：同一批人两次测量的差值做配对 t 检验。
 *
 * <pre>
 * 差值     后测 − 前测，只用两次都有值的配对
 * 检验     t = 差值均值 ÷（差值标准差 ÷ √n），自由度 n − 1，双侧
 * 区间     差值均值的 95% 置信区间
 * 效应量   d_z = 差值均值 ÷ 差值标准差，|d_z| 0.2 小、0.5 中、0.8 大
 * 多个结果 Holm 校正（同相关分析），significant 看校正后的 p
 * 不能检验 配对少于 2 对；差值全都相同（标准差为 0）
 * </pre>
 * 前后差异不等于干预效果：没有对照组时，时间推移、练习效应、回归均值都可能带来变化，页面照实写明。
 */
public final class PairedComparison {

    public static final double ALPHA = 0.05;
    /** 少于这么多对时提醒结果不稳定，和组间比较的小组提醒同一个数。 */
    public static final int SMALL = GroupComparison.SMALL_GROUP;

    private PairedComparison() {
    }

    /** pairs 的每一项是 {前测, 后测}。 */
    public record Outcome(String id, String label, List<double[]> pairs) {}

    /** 每个结果一项，按输入顺序；pHolm 在能检验的结果之间校正。 */
    public static List<Map<String, Object>> run(List<Outcome> outcomes) {
        List<Map<String, Object>> results = new ArrayList<>();
        double[] p = new double[outcomes.size()];
        for (int i = 0; i < outcomes.size(); i++) {
            Map<String, Object> result = single(outcomes.get(i));
            results.add(result);
            p[i] = result.get("pValue") instanceof Double value ? value : Double.NaN;
        }
        double[] adjusted = GroupComparison.holm(p);
        for (int i = 0; i < results.size(); i++) {
            Map<String, Object> result = results.get(i);
            boolean tested = !Double.isNaN(adjusted[i]);
            result.put("pHolm", tested ? adjusted[i] : null);
            result.put("significant", tested && adjusted[i] < ALPHA);
        }
        return results;
    }

    static Map<String, Object> single(Outcome outcome) {
        int n = outcome.pairs().size();
        double[] pre = new double[n];
        double[] post = new double[n];
        double[] diff = new double[n];
        for (int i = 0; i < n; i++) {
            pre[i] = outcome.pairs().get(i)[0];
            post[i] = outcome.pairs().get(i)[1];
            diff[i] = post[i] - pre[i];
        }
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("id", outcome.id());
        tree.put("label", outcome.label());
        tree.put("n", n);
        tree.put("preMean", n == 0 ? null : round(GroupComparison.mean(pre), 2));
        tree.put("postMean", n == 0 ? null : round(GroupComparison.mean(post), 2));
        tree.put("difference", n == 0 ? null : round(GroupComparison.mean(diff), 2));
        List<String> notes = new ArrayList<>();
        tree.put("notes", notes);
        tree.put("sd", null);
        tree.put("ciLow", null);
        tree.put("ciHigh", null);
        tree.put("statistic", null);
        tree.put("df", null);
        tree.put("pValue", null);
        tree.put("effect", null);
        if (n < 2) {
            notes.add(n == 0 ? "没有两次都答了这一项的配对，无法比较。" : "只有 1 对两次都答了这一项，无法检验。");
            return tree;
        }
        double mean = GroupComparison.mean(diff);
        double sd = Math.sqrt(GroupComparison.variance(diff));
        tree.put("sd", round(sd, 2));
        tree.put("df", n - 1);
        if (sd == 0) {
            notes.add("每一对的差值都相同（标准差为 0），t 检验无法计算。");
            return tree;
        }
        double se = sd / Math.sqrt(n);
        double t = mean / se;
        TDistribution distribution = new TDistribution(null, n - 1);
        double p = 2 * (1 - distribution.cumulativeProbability(Math.abs(t)));
        double margin = distribution.inverseCumulativeProbability(1 - ALPHA / 2) * se;
        tree.put("ciLow", round(mean - margin, 2));
        tree.put("ciHigh", round(mean + margin, 2));
        tree.put("statistic", round(t, 3));
        tree.put("pValue", p);
        double dz = mean / sd;
        Map<String, Object> effect = new LinkedHashMap<>();
        effect.put("kind", "dz");
        effect.put("value", round(dz, 2));
        double size = Math.abs(dz);
        effect.put("magnitude", size < 0.2 ? "negligible" : size < 0.5 ? "small" : size < 0.8 ? "medium" : "large");
        tree.put("effect", effect);
        if (n < SMALL) {
            notes.add("只有 " + n + " 对，结果容易随个别人变化。");
        }
        return tree;
    }

    private static double round(double value, int digits) {
        return BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP).doubleValue();
    }
}
