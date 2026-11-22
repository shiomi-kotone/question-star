package com.wenqu.core.stats;

import com.wenqu.core.expr.Expr;
import com.wenqu.core.expr.ExprParser;
import com.wenqu.core.expr.ExprSyntaxException;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.scale.ScaleScorer;
import com.wenqu.core.stats.ComparisonVariables.Variable;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.apache.commons.math3.distribution.TDistribution;

/**
 * 相关分析（ANA-13）：几个数值结果两两之间的相关系数。
 *
 * <pre>
 * 方法     自动：选中的变量里有等级题（李克特、星级、NPS、带分值的选择题、矩阵行）就用斯皮尔曼，都是连续数值才用皮尔逊
 * 缺失     成对删除：每一对只用两者都有值的答卷，各对的 n 可以不同
 * 检验     t = r·√((n−2)/(1−r²))，自由度 n−2，双侧；斯皮尔曼用同一近似
 * 区间     皮尔逊给 95% 置信区间（Fisher z，n ≥ 4）；斯皮尔曼不给
 * 多重比较 各对的 p 值做 Holm 校正，和组间比较（GroupComparison）同一个算法
 * 强度     |r| &lt; .1 几乎无关，&lt; .3 弱，&lt; .5 中等，其余强（Cohen 1988 的常用分界）
 * </pre>
 *
 * <p>保护规则：同时作答少于 3 份不算；少于 10 份只给 r 不给 p；一方所有人答得一样时算不出相关。
 * <b>包含关系</b>：量表分和它自己的题、计算变量和它引用的题或变量、两个共用题目的量表分，相关必然偏高，
 * 不能当作“两者有关”的证据，这样的对标出来，不进入 Holm 校正。
 */
public final class Correlation {

    public static final int MAX_VARIABLES = 12;
    public static final int MIN_FOR_P = 10;
    private static final int MIN_FOR_R = 3;
    private static final double Z_95 = 1.959963984540054;
    private static final Set<String> CONTINUOUS_TYPES = Set.of("number");
    private static final String SCALE_PREFIX = "scale:";

    private Correlation() {
    }

    public static final class InvalidRequest extends RuntimeException {
        public InvalidRequest(String message) {
            super(message);
        }
    }

    /**
     * 选好的变量和方法，不依赖答卷。结论体检（ANA-19）在每种条件下用同一个 Spec 重算，方法不会因为样本变了而改变。
     * id 是 correlation:变量1,变量2,…；每一对的编号见 {@link #pairId}。
     */
    public record Spec(String id, List<Variable> variables, List<Function<Map<String, Object>, Double>> readers, boolean spearman,
                       Map<String, Set<String>> sources) {

        public String method() {
            return spearman ? "spearman" : "pearson";
        }
    }

    /** 一对变量的编号，解读证据和结论体检都用它。 */
    public static String pairId(String a, String b) {
        return "correlation:" + a + "~" + b;
    }

    /** method 为 auto、pearson 或 spearman。 */
    public static Map<String, Object> run(SurveyDefinition survey, List<ScaleDefinition> scales, List<String> codes, String method,
                                          List<Map<String, Object>> rows) {
        return run(prepare(survey, scales, codes, method), rows);
    }

    /** 检查变量并定下方法。变量不合法时抛 {@link InvalidRequest}。 */
    public static Spec prepare(SurveyDefinition survey, List<ScaleDefinition> scales, List<String> codes, String method) {
        List<Variable> available = ComparisonVariables.outcomes(survey, scales);
        List<Variable> chosen = new ArrayList<>();
        for (String code : new java.util.LinkedHashSet<>(codes)) {
            chosen.add(available.stream().filter(variable -> variable.code().equals(code)).findFirst()
                    .orElseThrow(() -> new InvalidRequest("“" + code + "”不是数值结果，不能做相关分析")));
        }
        if (chosen.size() < 2) {
            throw new InvalidRequest("至少选两个变量");
        }
        if (chosen.size() > MAX_VARIABLES) {
            throw new InvalidRequest("一次最多 " + MAX_VARIABLES + " 个变量");
        }
        boolean spearman = switch (method == null ? "auto" : method) {
            case "pearson" -> false;
            case "spearman" -> true;
            case "auto" -> chosen.stream().anyMatch(variable -> ordinal(survey, variable));
            default -> throw new InvalidRequest("方法只能是 auto、pearson 或 spearman");
        };
        List<Function<Map<String, Object>, Double>> readers = chosen.stream().map(variable -> ComparisonVariables.outcomeReader(survey, scales, variable)).toList();
        String id = "correlation:" + String.join(",", chosen.stream().map(Variable::code).toList());
        return new Spec(id, List.copyOf(chosen), readers, spearman, sources(survey, scales, chosen));
    }

    public static Map<String, Object> run(Spec spec, List<Map<String, Object>> rows) {
        List<Variable> chosen = spec.variables();
        boolean spearman = spec.spearman();
        List<Double[]> values = new ArrayList<>();
        List<Map<String, Object>> variables = new ArrayList<>();
        for (int index = 0; index < chosen.size(); index++) {
            Variable variable = chosen.get(index);
            Function<Map<String, Object>, Double> reader = spec.readers().get(index);
            Double[] column = new Double[rows.size()];
            int present = 0;
            for (int i = 0; i < rows.size(); i++) {
                column[i] = reader.apply(rows.get(i));
                if (column[i] != null) {
                    present++;
                }
            }
            values.add(column);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("code", variable.code());
            entry.put("label", variable.label());
            entry.put("kind", variable.kind());
            entry.put("n", present);
            variables.add(entry);
        }

        Map<String, Set<String>> sources = spec.sources();
        List<Map<String, Object>> pairs = new ArrayList<>();
        List<Integer> tested = new ArrayList<>();
        List<Double> pValues = new ArrayList<>();
        for (int a = 0; a < chosen.size(); a++) {
            for (int b = a + 1; b < chosen.size(); b++) {
                Map<String, Object> pair = pair(chosen.get(a), chosen.get(b), values.get(a), values.get(b), spearman, sources);
                if (pair.get("p") instanceof Double p && pair.get("partWhole") == null) {
                    tested.add(pairs.size());
                    pValues.add(p);
                }
                pairs.add(pair);
            }
        }
        double[] adjusted = GroupComparison.holm(pValues.stream().mapToDouble(Double::doubleValue).toArray());
        for (int i = 0; i < tested.size(); i++) {
            pairs.get(tested.get(i)).put("pAdjusted", round(adjusted[i], 4));
        }

        List<String> notes = new ArrayList<>();
        notes.add(spearman ? "用斯皮尔曼等级相关：选中的变量里有等级题，比较的是排序是否一致。" : "用皮尔逊相关：选中的都是连续数值，比较的是线性关系。");
        notes.add("相关不等于因果；只说明两者是否一起变化。");
        if (pairs.stream().anyMatch(pair -> pair.get("partWhole") != null)) {
            notes.add("标了“包含关系”的两项由同一批题算出，相关必然偏高，没有放进显著性检验。");
        }
        if (tested.size() > 1) {
            notes.add("同时检验了 " + tested.size() + " 对，p 值做了 Holm 校正，以校正后的为准。");
        }

        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("id", spec.id());
        tree.put("method", spearman ? "spearman" : "pearson");
        tree.put("n", rows.size());
        tree.put("variables", variables);
        tree.put("pairs", pairs);
        tree.put("notes", notes);
        return tree;
    }

    private static Map<String, Object> pair(Variable left, Variable right, Double[] x, Double[] y, boolean spearman, Map<String, Set<String>> sources) {
        List<double[]> complete = new ArrayList<>();
        for (int i = 0; i < x.length; i++) {
            if (x[i] != null && y[i] != null) {
                complete.add(new double[] {x[i], y[i]});
            }
        }
        int n = complete.size();
        Map<String, Object> pair = new LinkedHashMap<>();
        pair.put("id", pairId(left.code(), right.code()));
        pair.put("a", left.code());
        pair.put("b", right.code());
        pair.put("n", n);
        String partWhole = partWhole(left, right, sources);
        pair.put("partWhole", partWhole);
        if (n < MIN_FOR_R) {
            pair.put("r", null);
            pair.put("note", "同时作答的不到 " + MIN_FOR_R + " 份，算不出相关");
            return pair;
        }
        double[] a = complete.stream().mapToDouble(entry -> entry[0]).toArray();
        double[] b = complete.stream().mapToDouble(entry -> entry[1]).toArray();
        if (constant(a) || constant(b)) {
            pair.put("r", null);
            pair.put("note", "有一项所有人回答都一样，算不出相关");
            return pair;
        }
        double r = pearson(spearman ? ranks(a) : a, spearman ? ranks(b) : b);
        pair.put("r", round(r, 3));
        pair.put("strength", strength(r));
        if (n < MIN_FOR_P) {
            pair.put("p", null);
            pair.put("note", "同时作答的不到 " + MIN_FOR_P + " 份，只看方向，不报 p 值");
            return pair;
        }
        pair.put("p", round(pValue(r, n), 4));
        if (!spearman && n >= 4 && Math.abs(r) < 1) {
            double z = 0.5 * Math.log((1 + r) / (1 - r));
            double se = 1 / Math.sqrt(n - 3);
            pair.put("ciLow", round(Math.tanh(z - Z_95 * se), 3));
            pair.put("ciHigh", round(Math.tanh(z + Z_95 * se), 3));
        }
        return pair;
    }

    /**
     * 解读证据（AI-16）：每一对一条，编号 {@link #pairId}。包含关系的对和算不出 r 的对不给模型，免得被写成“两者有关”。
     * pValue 是 Holm 校正后的 p（页面上的“*”也看它），significant 按它是否小于 0.05；少于 10 份没有 pValue，significant 为 false，
     * 这样解读校验（AI-25）会拦住“显著”这类说法。
     */
    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> evidence(Map<String, Object> result) {
        Map<String, String> labels = new HashMap<>();
        for (Map<String, Object> variable : (List<Map<String, Object>>) result.get("variables")) {
            labels.put(String.valueOf(variable.get("code")), String.valueOf(variable.get("label")));
        }
        int tested = (int) ((List<Map<String, Object>>) result.get("pairs")).stream().filter(pair -> pair.get("pAdjusted") != null).count();
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Map<String, Object> pair : (List<Map<String, Object>>) result.get("pairs")) {
            if (pair.get("partWhole") != null || pair.get("r") == null) {
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", pair.get("id"));
            entry.put("type", "correlation");
            entry.put("method", result.get("method"));
            entry.put("a", pair.get("a"));
            entry.put("aLabel", labels.get(String.valueOf(pair.get("a"))));
            entry.put("b", pair.get("b"));
            entry.put("bLabel", labels.get(String.valueOf(pair.get("b"))));
            entry.put("n", pair.get("n"));
            entry.put("r", pair.get("r"));
            entry.put("strength", pair.get("strength"));
            Object adjusted = pair.get("pAdjusted");
            if (adjusted != null) {
                entry.put("pValue", adjusted);
                entry.put("pUnadjusted", pair.get("p"));
                entry.put("testedPairs", tested);
            }
            entry.put("significant", adjusted instanceof Number number && number.doubleValue() < 0.05);
            if (pair.get("ciLow") != null) {
                entry.put("ciLow", pair.get("ciLow"));
                entry.put("ciHigh", pair.get("ciHigh"));
            }
            if (pair.get("note") != null) {
                entry.put("note", pair.get("note"));
            }
            entries.add(entry);
        }
        return entries;
    }

    /** 两侧 p 值。|r| = 1 时 t 为无穷大，p 记为 0。 */
    static double pValue(double r, int n) {
        if (Math.abs(r) >= 1) {
            return 0;
        }
        double t = r * Math.sqrt((n - 2) / (1 - r * r));
        return 2 * (1 - new TDistribution(n - 2).cumulativeProbability(Math.abs(t)));
    }

    static double pearson(double[] x, double[] y) {
        double meanX = Arrays.stream(x).average().orElseThrow();
        double meanY = Arrays.stream(y).average().orElseThrow();
        double sxy = 0;
        double sxx = 0;
        double syy = 0;
        for (int i = 0; i < x.length; i++) {
            sxy += (x[i] - meanX) * (y[i] - meanY);
            sxx += (x[i] - meanX) * (x[i] - meanX);
            syy += (y[i] - meanY) * (y[i] - meanY);
        }
        return Math.max(-1, Math.min(1, sxy / Math.sqrt(sxx * syy)));
    }

    /** 平均秩：并列的值取它们所占名次的平均。 */
    static double[] ranks(double[] values) {
        Integer[] order = new Integer[values.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (i, j) -> Double.compare(values[i], values[j]));
        double[] ranks = new double[values.length];
        int i = 0;
        while (i < order.length) {
            int j = i;
            while (j + 1 < order.length && values[order[j + 1]] == values[order[i]]) {
                j++;
            }
            double rank = (i + j) / 2.0 + 1;
            for (int k = i; k <= j; k++) {
                ranks[order[k]] = rank;
            }
            i = j + 1;
        }
        return ranks;
    }

    static String strength(double r) {
        double size = Math.abs(r);
        return size < 0.1 ? "negligible" : size < 0.3 ? "weak" : size < 0.5 ? "moderate" : "strong";
    }

    private static boolean constant(double[] values) {
        return Arrays.stream(values).allMatch(value -> value == values[0]);
    }

    /** 等级题：李克特、星级、NPS、带分值的选择题和矩阵行。数字题、计算变量、量表分算连续数值。 */
    private static boolean ordinal(SurveyDefinition survey, Variable variable) {
        return switch (variable.kind()) {
            case ComparisonVariables.MATRIX_ROW -> true;
            case ComparisonVariables.ITEM -> item(survey, variable.code()).map(item -> !CONTINUOUS_TYPES.contains(item.type())).orElse(true);
            default -> false;
        };
    }

    // ---------- 包含关系 ----------

    /**
     * 每个变量由哪些题算出（题目编号集合）：题目是它自己；计算变量是表达式引用到的题（引用别的计算变量时展开）；
     * 量表分是参与计分的题；矩阵行是整道矩阵题。
     */
    private static Map<String, Set<String>> sources(SurveyDefinition survey, List<ScaleDefinition> scales, List<Variable> chosen) {
        Map<String, Set<String>> sources = new HashMap<>();
        for (Variable variable : chosen) {
            Set<String> items = new HashSet<>();
            switch (variable.kind()) {
                case ComparisonVariables.ITEM -> items.add(variable.code());
                case ComparisonVariables.MATRIX_ROW -> items.add(variable.code().substring(0, variable.code().indexOf('.')));
                case ComparisonVariables.VARIABLE -> expand(survey, variable.code(), items, new HashSet<>());
                case ComparisonVariables.SCALE -> scaleItems(survey, scales, variable.code(), items);
                default -> {
                }
            }
            sources.put(variable.code(), items);
        }
        return sources;
    }

    private static String partWhole(Variable left, Variable right, Map<String, Set<String>> sources) {
        Set<String> a = sources.getOrDefault(left.code(), Set.of());
        Set<String> b = sources.getOrDefault(right.code(), Set.of());
        Set<String> shared = new HashSet<>(a);
        shared.retainAll(b);
        if (shared.isEmpty()) {
            return null;
        }
        if (a.containsAll(b) || b.containsAll(a)) {
            Variable whole = a.size() >= b.size() ? left : right;
            Variable part = whole == left ? right : left;
            return "“" + part.label() + "”参与计算“" + whole.label() + "”";
        }
        return "两者共用 " + shared.size() + " 道题";
    }

    private static void expand(SurveyDefinition survey, String name, Set<String> items, Set<String> seen) {
        if (!seen.add(name)) {
            return;
        }
        survey.variables().stream().filter(variable -> variable.name().equals(name)).findFirst().ifPresent(variable -> {
            try {
                collect(ExprParser.parse(variable.expr()), survey, items, seen);
            } catch (ExprSyntaxException ignored) {
                // 表达式有错时编译器会报，这里当作没有来源。
            }
        });
    }

    private static void collect(Expr expression, SurveyDefinition survey, Set<String> items, Set<String> seen) {
        switch (expression) {
            case Expr.Var reference -> {
                boolean variable = survey.variables().stream().anyMatch(candidate -> candidate.name().equals(reference.name()));
                if (variable) {
                    expand(survey, reference.name(), items, seen);
                } else {
                    items.add(reference.name());
                }
            }
            case Expr.ListOf list -> list.items().forEach(item -> collect(item, survey, items, seen));
            case Expr.Op operation -> operation.args().forEach(argument -> collect(argument, survey, items, seen));
            case Expr.Lit literal -> {
            }
        }
    }

    private static void scaleItems(SurveyDefinition survey, List<ScaleDefinition> scales, String code, Set<String> items) {
        String[] parts = code.substring(SCALE_PREFIX.length()).split(":", 2);
        ScaleDefinition scale = scales.stream().filter(entry -> entry.id().equals(parts[0])).findFirst().orElse(null);
        if (scale == null) {
            return;
        }
        ScaleDefinition.Score score = scale.scoresOrEmpty().stream().filter(entry -> entry.id().equals(parts[1])).findFirst().orElse(null);
        if (score == null) {
            return;
        }
        Set<String> scaleItemIds = new HashSet<>();
        ScaleScorer.itemsOf(scale, score).forEach(item -> scaleItemIds.add(item.id()));
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if (item.code() != null && item.origin().isScale() && scale.id().equals(item.origin().scaleId()) && scaleItemIds.contains(item.origin().itemId())) {
                    items.add(item.code());
                }
            }
        }
    }

    private static java.util.Optional<Item> item(SurveyDefinition survey, String code) {
        return survey.blocks().stream().flatMap(block -> block.items().stream()).filter(item -> code.equals(item.code())).findFirst();
    }

    private static double round(double value, int digits) {
        return BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP).doubleValue();
    }
}
