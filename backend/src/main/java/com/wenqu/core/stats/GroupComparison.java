package com.wenqu.core.stats;

import com.wenqu.core.stats.SurveyStatistics.Category;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import org.apache.commons.math3.distribution.FDistribution;
import org.apache.commons.math3.distribution.TDistribution;

/**
 * 组间比较（ANA-06、ANA-08）：按一个分类变量分组，比较一个数值结果的各组均值。只有确定的计算，不调用模型。
 *
 * <pre>
 * 参与检验  有分组、有结果的答卷；一组至少 2 份才能算标准差，不足的组列出但不参与检验
 * 两组      Welch t 检验（不假设方差相等），效应量 Cohen's d（合并标准差）
 * 三组以上  Welch 方差分析，效应量 η²；两两比较用 Welch t 检验，p 值做 Holm 校正。
 *           有组的标准差为 0 时 Welch 方差分析的权重无穷大，改用经典单因素方差分析，并写明原因
 * 对比      均值最高的组减均值最低的组（difference ≥ 0），带 Welch 法的 95% 置信区间；
 *           t 按这个方向计算，所以 t ≥ 0。结论体检用这对组的方向判断结论是否反转
 * 小样本    有组 2 ≤ n &lt; 10 时 lowN 为 true（和结论体检的 MIN_GROUP 一致）
 * </pre>
 *
 * 检验用原始数值计算；均值、标准差、区间、差值保留两位小数，统计量三位，自由度两位，p 值不取整。
 */
public final class GroupComparison {

    /** 一组至少要有 2 份答卷才能算标准差。 */
    public static final int MIN_TESTED = 2;
    /** 少于这个数的组提示结果可能不稳定。 */
    public static final int SMALL_GROUP = Robustness.MIN_GROUP;
    static final double ALPHA = 0.05;
    private static final double CONFIDENCE = 0.95;

    public static final String WELCH_T = "welch_t";
    public static final String WELCH_ANOVA = "welch_anova";
    public static final String ANOVA = "anova";

    /**
     * 一次比较的定义：分组变量、数值结果，和从一份答卷（“变量名 → 值”）里取出它们的方法。
     *
     * @param categories 分组变量的取值，按显示顺序；为空时用答卷里出现过的值，按字典序
     * @param groupOf 取不到分组时返回 null
     * @param outcomeOf 取不到数值时返回 null
     */
    public record Spec(String groupCode, String groupLabel, String outcome, String outcomeLabel, boolean randomized, List<Category> categories,
            Function<Map<String, Object>, String> groupOf, Function<Map<String, Object>, Double> outcomeOf) {

        public String id() {
            return id(groupCode, outcome);
        }

        public static String id(String groupCode, String outcome) {
            return "compare:" + groupCode + ":" + outcome;
        }
    }

    /** 两组的 Welch t 检验。difference = mean(b) − mean(a)，t 同号。se 为 0 时 t、df、p 为 NaN。 */
    record Welch(double difference, double t, double df, double p, double ciLow, double ciHigh) {
    }

    record FTest(double f, double df1, double df2, double p) {
    }

    private GroupComparison() {
    }

    public static Map<String, Object> run(Spec spec, List<Map<String, Object>> responses) {
        Map<String, List<Double>> values = new LinkedHashMap<>();
        List<Category> categories = new ArrayList<>(spec.categories());
        boolean open = categories.isEmpty();
        categories.forEach(category -> values.put(category.value(), new ArrayList<>()));
        TreeSet<String> observed = new TreeSet<>();
        int used = 0;
        for (Map<String, Object> response : responses) {
            String group = spec.groupOf().apply(response);
            Double value = spec.outcomeOf().apply(response);
            if (group == null || value == null || !Double.isFinite(value) || (!open && !values.containsKey(group))) {
                continue;
            }
            if (open) {
                observed.add(group);
                values.computeIfAbsent(group, key -> new ArrayList<>());
            }
            values.get(group).add(value);
            used++;
        }
        if (open) {
            observed.forEach(value -> categories.add(new Category(value, value)));
        }

        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("id", spec.id());
        tree.put("type", "compare");
        tree.put("groupCode", spec.groupCode());
        tree.put("groupLabel", spec.groupLabel());
        tree.put("outcome", spec.outcome());
        tree.put("outcomeLabel", spec.outcomeLabel());
        tree.put("randomized", spec.randomized());
        tree.put("total", responses.size());
        List<String> notes = new ArrayList<>();
        if (responses.size() > used) {
            notes.add((responses.size() - used) + " 份答卷没有分组或没有回答这一项，不参与比较。");
        }
        compare(categories, values, tree, notes);
        tree.put("notes", notes);
        return tree;
    }

    private record Sample(Category category, double[] values, double mean, double variance) {
        int n() {
            return values.length;
        }
    }

    private static void compare(List<Category> categories, Map<String, List<Double>> values, Map<String, Object> tree, List<String> notes) {
        List<Map<String, Object>> groups = new ArrayList<>();
        List<Sample> tested = new ArrayList<>();
        List<String> empty = new ArrayList<>();
        List<String> single = new ArrayList<>();
        List<String> small = new ArrayList<>();
        for (Category category : categories) {
            double[] data = values.get(category.value()).stream().mapToDouble(Double::doubleValue).toArray();
            groups.add(describe(category, data));
            if (data.length == 0) {
                empty.add(category.label());
            } else if (data.length < MIN_TESTED) {
                single.add(category.label());
            } else {
                tested.add(new Sample(category, data, mean(data), variance(data)));
                if (data.length < SMALL_GROUP) {
                    small.add(category.label());
                }
            }
        }
        tree.put("n", tested.stream().mapToInt(Sample::n).sum());
        tree.put("groups", groups);
        if (!empty.isEmpty()) {
            notes.add(quoted(empty) + "组没有答卷。");
        }
        if (!single.isEmpty()) {
            notes.add(quoted(single) + "组只有 1 份答卷，不参与检验。");
        }
        if (!small.isEmpty()) {
            notes.add(quoted(small) + "组少于 " + SMALL_GROUP + " 份，结果可能随新答卷明显变化。");
        }
        tree.put("method", null);
        tree.put("statistic", null);
        tree.put("df", null);
        tree.put("df1", null);
        tree.put("df2", null);
        tree.put("pValue", null);
        tree.put("significant", false);
        tree.put("effect", null);
        tree.put("contrast", null);
        tree.put("posthoc", List.of());
        tree.put("lowN", !small.isEmpty());
        if (tested.size() < 2) {
            notes.add("参与检验的组不足两个（每组至少需要 " + MIN_TESTED + " 份答卷），无法检验。");
            return;
        }
        if (tested.stream().allMatch(sample -> sample.variance() == 0)) {
            notes.add("每组内的回答都完全相同（标准差为 0），无法检验。");
            return;
        }
        Sample low = tested.stream().min(Comparator.comparingDouble(Sample::mean)).orElseThrow();
        Sample high = tested.stream().filter(sample -> sample != low).max(Comparator.comparingDouble(Sample::mean)).orElseThrow();
        Welch contrast = welch(low.values(), high.values());
        tree.put("contrast", contrast(low, high, contrast));
        if (tested.size() == 2) {
            tree.put("method", WELCH_T);
            tree.put("statistic", round(contrast.t(), 3));
            tree.put("df", round(contrast.df(), 2));
            tree.put("pValue", contrast.p());
            tree.put("significant", contrast.p() < ALPHA);
            Double d = cohensD(low.values(), high.values());
            tree.put("effect", d == null ? null : effect("d", d, round(d, 2), 0.2, 0.5, 0.8));
            return;
        }
        List<double[]> samples = tested.stream().map(Sample::values).toList();
        boolean zeroVariance = tested.stream().anyMatch(sample -> sample.variance() == 0);
        FTest test = zeroVariance ? classicAnova(samples) : welchAnova(samples);
        if (zeroVariance) {
            notes.add("有组的回答完全相同（标准差为 0），Welch 方差分析无法计算，改用假设各组方差相等的单因素方差分析。");
        }
        tree.put("method", zeroVariance ? ANOVA : WELCH_ANOVA);
        tree.put("statistic", round(test.f(), 3));
        tree.put("df1", round(test.df1(), 2));
        tree.put("df2", round(test.df2(), 2));
        tree.put("pValue", test.p());
        tree.put("significant", test.p() < ALPHA);
        Double eta = etaSquared(samples);
        tree.put("effect", eta == null ? null : effect("eta_squared", eta, round(eta, 3), 0.01, 0.06, 0.14));
        tree.put("posthoc", posthoc(tested));
    }

    private static Map<String, Object> describe(Category category, double[] data) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("value", category.value());
        group.put("label", category.label());
        group.put("n", data.length);
        group.put("mean", data.length == 0 ? null : round(mean(data), 2));
        boolean enough = data.length >= MIN_TESTED;
        double sd = enough ? Math.sqrt(variance(data)) : Double.NaN;
        group.put("sd", enough ? round(sd, 2) : null);
        if (enough) {
            double margin = critical(data.length - 1) * sd / Math.sqrt(data.length);
            group.put("ciLow", round(mean(data) - margin, 2));
            group.put("ciHigh", round(mean(data) + margin, 2));
        } else {
            group.put("ciLow", null);
            group.put("ciHigh", null);
        }
        group.put("tested", enough);
        return group;
    }

    private static Map<String, Object> contrast(Sample from, Sample to, Welch welch) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("from", from.category().value());
        tree.put("to", to.category().value());
        tree.put("fromLabel", from.category().label());
        tree.put("toLabel", to.category().label());
        tree.put("difference", round(welch.difference(), 2));
        tree.put("ciLow", Double.isNaN(welch.ciLow()) ? null : round(welch.ciLow(), 2));
        tree.put("ciHigh", Double.isNaN(welch.ciHigh()) ? null : round(welch.ciHigh(), 2));
        return tree;
    }

    private static Map<String, Object> effect(String kind, double raw, double value, double small, double medium, double large) {
        double size = Math.abs(raw);
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("kind", kind);
        tree.put("value", value);
        tree.put("magnitude", size < small ? "negligible" : size < medium ? "small" : size < large ? "medium" : "large");
        return tree;
    }

    /** 每两组一次 Welch t 检验，按分组变量的顺序，difference 是后一组减前一组。 */
    private static List<Map<String, Object>> posthoc(List<Sample> tested) {
        List<Map<String, Object>> pairs = new ArrayList<>();
        List<Welch> tests = new ArrayList<>();
        for (int i = 0; i < tested.size(); i++) {
            for (int j = i + 1; j < tested.size(); j++) {
                Sample from = tested.get(i);
                Sample to = tested.get(j);
                Welch welch = welch(from.values(), to.values());
                tests.add(welch);
                Map<String, Object> pair = new LinkedHashMap<>();
                pair.put("from", from.category().value());
                pair.put("to", to.category().value());
                pair.put("fromLabel", from.category().label());
                pair.put("toLabel", to.category().label());
                pair.put("difference", round(welch.difference(), 2));
                pair.put("t", Double.isNaN(welch.t()) ? null : round(welch.t(), 3));
                pair.put("df", Double.isNaN(welch.df()) ? null : round(welch.df(), 2));
                pairs.add(pair);
            }
        }
        double[] adjusted = holm(tests.stream().mapToDouble(Welch::p).toArray());
        for (int k = 0; k < pairs.size(); k++) {
            Double p = Double.isNaN(adjusted[k]) ? null : adjusted[k];
            pairs.get(k).put("pAdjusted", p);
            pairs.get(k).put("significant", p != null && p < ALPHA);
        }
        return pairs;
    }

    // ---------- 检验 ----------

    /** Welch t 检验和均值差的 95% 置信区间，自由度用 Welch–Satterthwaite 公式。 */
    static Welch welch(double[] a, double[] b) {
        double difference = mean(b) - mean(a);
        double va = variance(a) / a.length;
        double vb = variance(b) / b.length;
        double se = Math.sqrt(va + vb);
        if (se == 0) {
            return new Welch(difference, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN);
        }
        double df = (va + vb) * (va + vb) / (va * va / (a.length - 1) + vb * vb / (b.length - 1));
        double t = difference / se;
        TDistribution distribution = new TDistribution(null, df);
        double p = 2 * distribution.cumulativeProbability(-Math.abs(t));
        double margin = distribution.inverseCumulativeProbability(0.5 + CONFIDENCE / 2) * se;
        return new Welch(difference, t, df, Math.min(1, p), difference - margin, difference + margin);
    }

    /**
     * Welch 方差分析：w = n / s²，加权均值 m' = Σ w m / Σ w，
     * A = Σ w (m − m')² / (k − 1)，B = 1 + 2 (k − 2) / (k² − 1) · Σ (1 − w / Σw)² / (n − 1)，
     * F = A / B，df1 = k − 1，df2 = (k² − 1) / (3 Σ (1 − w / Σw)² / (n − 1))。各组方差都要大于 0。
     */
    static FTest welchAnova(List<double[]> groups) {
        int k = groups.size();
        double[] weights = new double[k];
        double[] means = new double[k];
        double total = 0;
        for (int i = 0; i < k; i++) {
            double[] group = groups.get(i);
            weights[i] = group.length / variance(group);
            means[i] = mean(group);
            total += weights[i];
        }
        double center = 0;
        for (int i = 0; i < k; i++) {
            center += weights[i] * means[i] / total;
        }
        double between = 0;
        double lambda = 0;
        for (int i = 0; i < k; i++) {
            between += weights[i] * (means[i] - center) * (means[i] - center);
            double share = 1 - weights[i] / total;
            lambda += share * share / (groups.get(i).length - 1);
        }
        double a = between / (k - 1);
        double b = 1 + 2.0 * (k - 2) / (k * k - 1) * lambda;
        double f = a / b;
        double df1 = k - 1;
        double df2 = (k * k - 1) / (3 * lambda);
        return new FTest(f, df1, df2, upperTail(f, df1, df2));
    }

    /** 经典单因素方差分析：F = (SSB / (k − 1)) / (SSW / (N − k))。 */
    static FTest classicAnova(List<double[]> groups) {
        int k = groups.size();
        int total = groups.stream().mapToInt(group -> group.length).sum();
        double grand = mean(groups.stream().flatMapToDouble(Arrays::stream).toArray());
        double between = 0;
        double within = 0;
        for (double[] group : groups) {
            double m = mean(group);
            between += group.length * (m - grand) * (m - grand);
            within += variance(group) * (group.length - 1);
        }
        double df1 = k - 1;
        double df2 = total - k;
        double f = (between / df1) / (within / df2);
        return new FTest(f, df1, df2, upperTail(f, df1, df2));
    }

    /** Cohen's d = (mean(b) − mean(a)) / 合并标准差；合并标准差为 0 时为 null。 */
    static Double cohensD(double[] a, double[] b) {
        double pooled = Math.sqrt(((a.length - 1) * variance(a) + (b.length - 1) * variance(b)) / (a.length + b.length - 2));
        return pooled == 0 ? null : (mean(b) - mean(a)) / pooled;
    }

    /** η² = 组间平方和 / 总平方和；总平方和为 0 时为 null。 */
    static Double etaSquared(List<double[]> groups) {
        double[] all = groups.stream().flatMapToDouble(Arrays::stream).toArray();
        double grand = mean(all);
        double totalSum = 0;
        for (double value : all) {
            totalSum += (value - grand) * (value - grand);
        }
        double between = 0;
        for (double[] group : groups) {
            double m = mean(group);
            between += group.length * (m - grand) * (m - grand);
        }
        return totalSum == 0 ? null : between / totalSum;
    }

    /**
     * Holm 校正：p 从小到大排第 i 位（从 1 起）乘 (m − i + 1)，再取累计最大值，不超过 1。
     * NaN（没法检验的一对）不参与，m 只数能检验的；结果按输入顺序返回，NaN 保持 NaN。
     */
    static double[] holm(double[] p) {
        double[] adjusted = new double[p.length];
        Arrays.fill(adjusted, Double.NaN);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < p.length; i++) {
            if (!Double.isNaN(p[i])) {
                order.add(i);
            }
        }
        order.sort(Comparator.comparingDouble(i -> p[i]));
        int m = order.size();
        double running = 0;
        for (int rank = 0; rank < m; rank++) {
            int index = order.get(rank);
            running = Math.max(running, Math.min(1, (m - rank) * p[index]));
            adjusted[index] = running;
        }
        return adjusted;
    }

    private static double upperTail(double f, double df1, double df2) {
        if (Double.isNaN(f)) {
            return Double.NaN;
        }
        if (Double.isInfinite(f)) {
            return 0;
        }
        return 1 - new FDistribution(null, df1, df2).cumulativeProbability(f);
    }

    private static double critical(int df) {
        return new TDistribution(null, df).inverseCumulativeProbability(0.5 + CONFIDENCE / 2);
    }

    static double mean(double[] values) {
        double sum = 0;
        for (double value : values) {
            sum += value;
        }
        return sum / values.length;
    }

    /** 样本方差（除以 n − 1）。 */
    static double variance(double[] values) {
        double m = mean(values);
        double sum = 0;
        for (double value : values) {
            sum += (value - m) * (value - m);
        }
        return sum / (values.length - 1);
    }

    private static String quoted(List<String> labels) {
        return "“" + String.join("”“", labels) + "”";
    }

    private static double round(double value, int digits) {
        return BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP).doubleValue();
    }
}
