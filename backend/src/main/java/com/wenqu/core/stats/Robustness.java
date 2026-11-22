package com.wenqu.core.stats;

import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 结论体检（ANA-19）：换几种条件把统计层重算一遍，看每个结果稳不稳。只有确定的规则，不调用模型。
 *
 * <pre>
 * 基线      传入的全部答卷（调用方保证是当前版本、套用筛选后的有效答卷，含可疑答卷）
 * 条件      exclude_flagged 排除可疑答卷；exclude_speeding 只排除答题过快（SEC-03）；
 *           channel:&lt;值&gt; 每个渠道单独一组，只比较 n ≥ 10 的渠道，够格的少于 2 个时不出渠道条件
 * 数值结果  d = (m条件 - m基线) / sd基线：|d| &lt; 0.2 stable，&lt; 0.5 shifted，否则 changed
 * 选项结果  最大 |Δ比例| ≥ 10 个百分点 changed；≥ 5 时首选项变了 changed，没变 shifted；&lt; 5 stable。
 *           首选项变化要有 5 个百分点的比例变化撑着，否则几个选项人数接近时一人之差就会换首选
 * 交叉表    看显著性和“主要差异格”（基线调整残差绝对值最大的格）的方向：
 *           stable / weakened 不再显著 / reversed 方向反了 / emerged 新出现显著
 * 组间比较  看显著性和基线对比（均值最高的组减最低的组，ANA-06）的方向，判定和交叉表相同；
 *           基线或条件下有组少于 10 份（lowN）或无法检验，判为 insufficient
 * 相关      每一对单独判（ANA-13），看 Holm 校正后是否显著和 r 的符号：基线显著时，变号 reversed，不再显著 weakened，
 *           仍显著但 r（两位小数）变化 ≥ 0.1 shifted，否则 stable；基线不显著时，条件下显著 emerged，否则 stable。
 *           任一边少于 10 份（没有 p）或算不出 r，判为 insufficient。包含关系的对不是结论，不体检
 * 样本      数值、选项条件 n &lt; 10，交叉表 n &lt; 20 或期望频数过低，判为 insufficient
 * 背景题    带 background 标签的题（年级、专业这类）描述样本由谁组成。它们的分布换条件后变了，
 *           说明样本构成不同，不是结论变了，所以单独放进 composition，不计入 summary，也不进解读摘要。
 *           背景题没有“首选项”这种结论，选项只看比例变化（≥ 10 个百分点 changed，≥ 5 shifted），
 *           否则几个年级人数并列就会被判成变化较大。背景题参与的交叉表（比如 年级 × 依赖度）仍是结论
 * </pre>
 *
 * 均值和标准差用统计层显示的值（两位小数）计算 d，研究者照着页面上的数字能复算出来。
 */
public final class Robustness {

    public static final int MIN_GROUP = 10;
    public static final int MIN_CROSSTAB = 20;
    static final double SMALL_EFFECT = 0.2;
    static final double MEDIUM_EFFECT = 0.5;
    static final double SHIFT_POINTS = 5;
    static final double CHANGE_POINTS = 10;
    static final BigDecimal SHIFT_R = new BigDecimal("0.1");
    static final double ALPHA = 0.05;

    public static final String STABLE = "stable";
    public static final String SHIFTED = "shifted";
    public static final String CHANGED = "changed";
    public static final String WEAKENED = "weakened";
    public static final String REVERSED = "reversed";
    public static final String EMERGED = "emerged";
    public static final String INSUFFICIENT = "insufficient";
    public static final String NOT_APPLICABLE = "not_applicable";

    /** 背景题的标签，和 attention-check 一样写在题目的 tags 里。 */
    public static final String BACKGROUND_TAG = "background";

    private static final String EXCLUDE_FLAGGED = "exclude_flagged";
    private static final String EXCLUDE_SPEEDING = "exclude_speeding";

    /**
     * 一份答卷：统计用的“变量名 → 值”，是否可疑，是否答题过快（SEC-03），渠道（没有渠道信息时为 null）。
     */
    public record Answer(Map<String, Object> values, boolean flagged, boolean speeding, String channel) {
    }

    public record Pair(String row, String column) {
    }

    private record Scenario(String id, String label, List<Answer> answers, int excluded, String note) {
        boolean applicable() {
            return note == null;
        }
    }

    /** 一种条件下重算出的全部结果，按结果编号索引。 */
    private record Run(Scenario scenario, Map<String, Map<String, Object>> results) {
    }

    private record Work(List<Pair> crosstabs, List<GroupComparison.Spec> comparisons, List<Correlation.Spec> correlations) {
    }

    private final SurveyStatistics statistics;

    public Robustness(SurveyStatistics statistics) {
        this.statistics = statistics;
    }

    /**
     * @param channelName 渠道维度的名字，比如“投放链接”或隐藏字段名；null 表示不分渠道
     */
    public Map<String, Object> check(SurveyDefinition survey, List<Answer> answers, List<Pair> crosstabs, String channelName) {
        return check(survey, answers, crosstabs, List.of(), channelName);
    }

    /**
     * @param comparisons 组间比较（ANA-06），和交叉表一样逐个体检
     */
    public Map<String, Object> check(SurveyDefinition survey, List<Answer> answers, List<Pair> crosstabs, List<GroupComparison.Spec> comparisons,
            String channelName) {
        return check(survey, answers, crosstabs, comparisons, List.of(), channelName);
    }

    /**
     * @param correlations 相关分析（ANA-13），每一对单独成为一项结果
     */
    public Map<String, Object> check(SurveyDefinition survey, List<Answer> answers, List<Pair> crosstabs, List<GroupComparison.Spec> comparisons,
            List<Correlation.Spec> correlations, String channelName) {
        Work work = new Work(crosstabs, comparisons, correlations);
        List<String> notes = new ArrayList<>();
        List<Scenario> scenarios = new ArrayList<>();
        scenarios.add(exclusion(EXCLUDE_FLAGGED, "排除可疑答卷", answers, answers.stream().filter(answer -> !answer.flagged()).toList()));
        scenarios.add(exclusion(EXCLUDE_SPEEDING, "排除答题过快", answers, answers.stream().filter(answer -> !answer.speeding()).toList()));
        if (channelName != null) {
            scenarios.addAll(channels(channelName, answers, notes));
        }

        Run baseline = run(survey, null, answers, work);
        List<Run> runs = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            runs.add(scenario.applicable() ? run(survey, scenario, scenario.answers(), work) : new Run(scenario, Map.of()));
        }

        List<Map<String, Object>> findings = new ArrayList<>();
        List<Map<String, Object>> composition = new ArrayList<>();
        Map<String, Item> items = items(survey);
        for (Map<String, Object> result : statistics.summarize(survey, values(answers))) {
            Item item = items.get(String.valueOf(result.get("code")));
            if (item == null || "consent".equals(item.type()) || item.hasTag("attention-check")) {
                continue;
            }
            boolean background = item.hasTag(BACKGROUND_TAG);
            List<Map<String, Object>> target = background ? composition : findings;
            if (result.get("rows") instanceof List<?> rows) {
                for (Object element : rows) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> row = (Map<String, Object>) element;
                    addFinding(target, row, item.title() + " · " + row.get("label"), runs, background);
                }
            } else {
                addFinding(target, result, item.title(), runs, background);
            }
        }
        for (Pair pair : crosstabs) {
            String id = crosstabId(pair);
            findings.add(crosstabFinding(id, crosstabTitle(pair, items), baseline.results().get(id), runs));
        }
        for (GroupComparison.Spec spec : comparisons) {
            findings.add(compareFinding(spec.id(), spec.outcomeLabel() + "（按" + spec.groupLabel() + "比较）", baseline.results().get(spec.id()), runs));
        }
        for (Correlation.Spec spec : correlations) {
            findings.addAll(correlationFindings(spec, baseline.results().get(spec.id()), runs));
        }
        Comparator<Map<String, Object>> bySeverity = Comparator.comparingInt(finding -> rank(String.valueOf(finding.get("overall"))));
        findings.sort(bySeverity);
        composition.sort(bySeverity);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("baseline", Map.of("n", answers.size()));
        report.put("scenarios", scenarios.stream().map(Robustness::describe).toList());
        report.put("findings", findings);
        report.put("composition", composition);
        report.put("summary", summary(findings));
        report.put("notes", notes);
        return report;
    }

    /**
     * 给解读证据用的摘要：结果编号 → {overall, scenarios: [{label, verdict}]}。
     * 不适用的条件不列出，样本不足的照样列出，模型要知道哪些条件没法判断。
     * 只摘结论（findings），背景题的构成差异不算结论不稳定。
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Map<String, Object>> digest(Map<String, Object> report) {
        Map<String, String> labels = new HashMap<>();
        for (Map<String, Object> scenario : (List<Map<String, Object>>) report.get("scenarios")) {
            labels.put(String.valueOf(scenario.get("id")), String.valueOf(scenario.get("label")));
        }
        Map<String, Map<String, Object>> digest = new LinkedHashMap<>();
        for (Map<String, Object> finding : (List<Map<String, Object>>) report.get("findings")) {
            List<Map<String, Object>> scenarios = new ArrayList<>();
            for (Map<String, Object> result : (List<Map<String, Object>>) finding.get("results")) {
                if (!NOT_APPLICABLE.equals(result.get("verdict"))) {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("label", labels.get(String.valueOf(result.get("scenario"))));
                    entry.put("verdict", result.get("verdict"));
                    scenarios.add(entry);
                }
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("overall", finding.get("overall"));
            entry.put("scenarios", scenarios);
            digest.put(String.valueOf(finding.get("id")), entry);
        }
        return digest;
    }

    // ---------- 条件 ----------

    private static Scenario exclusion(String id, String label, List<Answer> all, List<Answer> kept) {
        int excluded = all.size() - kept.size();
        return new Scenario(id, label, kept, excluded, excluded == 0 ? "没有可排除的答卷" : null);
    }

    /** 每个 n ≥ 10 的渠道单独一组，按样本量从大到小排，同样多时按名称。 */
    private static List<Scenario> channels(String channelName, List<Answer> answers, List<String> notes) {
        Map<String, List<Answer>> groups = new HashMap<>();
        int unknown = 0;
        for (Answer answer : answers) {
            if (answer.channel() == null) {
                unknown++;
            } else {
                groups.computeIfAbsent(answer.channel(), key -> new ArrayList<>()).add(answer);
            }
        }
        List<String> names = new ArrayList<>(groups.keySet());
        names.sort(Comparator.<String>comparingInt(name -> -groups.get(name).size()).thenComparing(Comparator.naturalOrder()));
        List<String> qualified = names.stream().filter(name -> groups.get(name).size() >= MIN_GROUP).toList();
        if (qualified.size() < 2) {
            String reason = names.size() <= 1 ? "只有一个渠道" : "其他渠道样本不足 " + MIN_GROUP + " 份";
            notes.add("没有按" + channelName + "分组比较：" + reason + "。");
            return List.of();
        }
        List<String> small = names.stream().filter(name -> !qualified.contains(name)).toList();
        if (!small.isEmpty()) {
            notes.add(channelName + "“" + String.join("”“", small) + "”样本不足 " + MIN_GROUP + " 份，没有单独比较。");
        }
        if (unknown > 0) {
            notes.add(unknown + " 份答卷没有" + channelName + "信息，不参与分渠道比较。");
        }
        List<Scenario> scenarios = new ArrayList<>();
        for (String name : qualified) {
            List<Answer> group = groups.get(name);
            scenarios.add(new Scenario("channel:" + name, channelName + "：" + name, group, answers.size() - group.size(), null));
        }
        return scenarios;
    }

    private static Map<String, Object> describe(Scenario scenario) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("id", scenario.id());
        tree.put("label", scenario.label());
        tree.put("n", scenario.answers().size());
        tree.put("excluded", scenario.excluded());
        tree.put("status", scenario.applicable() ? "ok" : NOT_APPLICABLE);
        tree.put("note", scenario.note());
        return tree;
    }

    @SuppressWarnings("unchecked")
    private Run run(SurveyDefinition survey, Scenario scenario, List<Answer> answers, Work work) {
        List<Map<String, Object>> values = values(answers);
        Map<String, Map<String, Object>> results = new HashMap<>();
        for (Map<String, Object> result : statistics.summarize(survey, values)) {
            results.put(String.valueOf(result.get("id")), result);
            if (result.get("rows") instanceof List<?> rows) {
                for (Object row : rows) {
                    results.put(String.valueOf(((Map<String, Object>) row).get("id")), (Map<String, Object>) row);
                }
            }
        }
        for (Pair pair : work.crosstabs()) {
            results.put(crosstabId(pair), statistics.crosstab(survey, pair.row(), pair.column(), values));
        }
        for (GroupComparison.Spec spec : work.comparisons()) {
            results.put(spec.id(), GroupComparison.run(spec, values));
        }
        for (Correlation.Spec spec : work.correlations()) {
            results.put(spec.id(), Correlation.run(spec, values));
        }
        return new Run(scenario, results);
    }

    private static List<Map<String, Object>> values(List<Answer> answers) {
        return answers.stream().map(Answer::values).toList();
    }

    // ---------- 分题结果 ----------

    /** 有均值的按数值比较，否则有选项的按比例比较，都没有（文本、日期）就不体检。 */
    @SuppressWarnings("unchecked")
    private static void addFinding(List<Map<String, Object>> findings, Map<String, Object> base, String title, List<Run> runs, boolean background) {
        String id = String.valueOf(base.get("id"));
        if (base.get("numeric") instanceof Map<?, ?> numeric) {
            findings.add(numericFinding(id, title, (Map<String, Object>) numeric, runs));
        } else if (base.get("options") instanceof List<?> options && !options.isEmpty()) {
            findings.add(optionFinding(id, title, (List<Map<String, Object>>) options, number(base.get("answered")), runs, background));
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> numericFinding(String id, String title, Map<String, Object> base, List<Run> runs) {
        Double baseMean = decimal(base.get("mean"));
        Double baseSd = decimal(base.get("sd"));
        List<Map<String, Object>> results = new ArrayList<>();
        for (Run run : runs) {
            Map<String, Object> result = start(run);
            Map<String, Object> current = run.results().get(id);
            if (run.scenario().applicable()) {
                Map<String, Object> numeric = current != null && current.get("numeric") instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
                int n = numeric == null ? 0 : number(numeric.get("n"));
                Double mean = numeric == null ? null : decimal(numeric.get("mean"));
                Double d = mean == null || baseSd == null || baseSd == 0 ? null : (mean - baseMean) / baseSd;
                result.put("n", n);
                result.put("mean", mean);
                result.put("d", d == null ? null : round(d, 2));
                result.put("verdict", numericVerdict(n, baseMean, baseSd, mean));
            }
            results.add(result);
        }
        Map<String, Object> baseline = new LinkedHashMap<>();
        baseline.put("n", number(base.get("n")));
        baseline.put("mean", baseMean);
        baseline.put("sd", baseSd);
        return finding(id, "numeric", title, baseline, results);
    }

    static String numericVerdict(int n, Double baseMean, Double baseSd, Double mean) {
        if (n < MIN_GROUP || mean == null || baseMean == null) {
            return INSUFFICIENT;
        }
        if (baseSd == null || baseSd == 0) {
            return mean.equals(baseMean) ? STABLE : CHANGED;
        }
        double d = Math.abs(mean - baseMean) / baseSd;
        return d < SMALL_EFFECT ? STABLE : d < MEDIUM_EFFECT ? SHIFTED : CHANGED;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> optionFinding(String id, String title, List<Map<String, Object>> base, int baseN, List<Run> runs,
            boolean background) {
        List<Map<String, Object>> results = new ArrayList<>();
        Set<String> baseTop = top(base);
        for (Run run : runs) {
            Map<String, Object> result = start(run);
            Map<String, Object> current = run.results().get(id);
            if (run.scenario().applicable()) {
                List<Map<String, Object>> options = current != null && current.get("options") instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
                int n = current == null ? 0 : number(current.get("answered"));
                Set<String> top = top(options);
                String worst = null;
                double delta = 0;
                if (n > 0 && baseN > 0) {
                    for (int i = 0; i < base.size() && i < options.size(); i++) {
                        double change = number(options.get(i).get("count")) * 100.0 / n - number(base.get(i).get("count")) * 100.0 / baseN;
                        if (worst == null || Math.abs(change) > Math.abs(delta)) {
                            worst = String.valueOf(base.get(i).get("label"));
                            delta = change;
                        }
                    }
                }
                result.put("n", n);
                result.put("top", labels(options, top));
                result.put("option", worst);
                result.put("delta", worst == null ? null : round(delta, 1));
                result.put("verdict", background ? proportionVerdict(n, Math.abs(delta)) : optionVerdict(n, baseTop, top, Math.abs(delta)));
            }
            results.add(result);
        }
        Map<String, Object> baseline = new LinkedHashMap<>();
        baseline.put("n", baseN);
        baseline.put("top", labels(base, baseTop));
        List<Map<String, Object>> options = new ArrayList<>();
        for (Map<String, Object> option : base) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("value", option.get("value"));
            entry.put("label", option.get("label"));
            entry.put("percent", option.get("percent"));
            options.add(entry);
        }
        baseline.put("options", options);
        return finding(id, "options", title, baseline, results);
    }

    static String optionVerdict(int n, Set<String> baseTop, Set<String> top, double maxDelta) {
        if (n < MIN_GROUP) {
            return INSUFFICIENT;
        }
        if (maxDelta >= CHANGE_POINTS || (!baseTop.equals(top) && maxDelta >= SHIFT_POINTS)) {
            return CHANGED;
        }
        return maxDelta >= SHIFT_POINTS ? SHIFTED : STABLE;
    }

    /** 背景题只看比例变化，不看首选项：5～10 个百分点之间首选项变了也只算 shifted。 */
    static String proportionVerdict(int n, double maxDelta) {
        if (n < MIN_GROUP) {
            return INSUFFICIENT;
        }
        return maxDelta >= CHANGE_POINTS ? CHANGED : maxDelta >= SHIFT_POINTS ? SHIFTED : STABLE;
    }

    /** 计数最多的选项，并列时是一个集合。没有人选的时候是空集。 */
    private static Set<String> top(List<Map<String, Object>> options) {
        long max = 0;
        for (Map<String, Object> option : options) {
            max = Math.max(max, number(option.get("count")));
        }
        Set<String> top = new LinkedHashSet<>();
        for (Map<String, Object> option : options) {
            if (max > 0 && number(option.get("count")) == max) {
                top.add(String.valueOf(option.get("value")));
            }
        }
        return top;
    }

    private static List<Object> labels(List<Map<String, Object>> options, Set<String> values) {
        return options.stream().filter(option -> values.contains(String.valueOf(option.get("value")))).map(option -> option.get("label")).toList();
    }

    // ---------- 交叉表 ----------

    private static Map<String, Object> crosstabFinding(String id, String title, Map<String, Object> base, List<Run> runs) {
        Map<String, Object> cell = primaryCell(base);
        boolean baseUsable = usable(base) && cell != null;
        List<Map<String, Object>> results = new ArrayList<>();
        for (Run run : runs) {
            Map<String, Object> result = start(run);
            Map<String, Object> current = run.results().get(id);
            if (run.scenario().applicable()) {
                Double residual = cell == null ? null : residualAt(current, cell);
                result.put("n", number(current.get("n")));
                result.put("pValue", current.get("pValue"));
                result.put("significant", current.get("significant"));
                result.put("cramersV", current.get("cramersV"));
                result.put("residual", residual);
                result.put("lowExpected", current.get("lowExpected"));
                result.put("verdict", baseUsable && usable(current)
                        ? crosstabVerdict(Boolean.TRUE.equals(base.get("significant")), decimal(cell.get("adjustedResidual")),
                                Boolean.TRUE.equals(current.get("significant")), residual)
                        : INSUFFICIENT);
            }
            results.add(result);
        }
        Map<String, Object> baseline = new LinkedHashMap<>();
        baseline.put("n", number(base.get("n")));
        baseline.put("pValue", base.get("pValue"));
        baseline.put("significant", base.get("significant"));
        baseline.put("cramersV", base.get("cramersV"));
        baseline.put("lowExpected", base.get("lowExpected"));
        baseline.put("cell", cell == null ? null : describeCell(base, cell));
        return finding(id, "crosstab", title, baseline, results);
    }

    /** 能做检验、样本不少于 20、期望频数不过低。 */
    private static boolean usable(Map<String, Object> table) {
        return table.get("pValue") != null && number(table.get("n")) >= MIN_CROSSTAB && !Boolean.TRUE.equals(table.get("lowExpected"));
    }

    /**
     * 显著性变了或者主要差异格的方向变了才算不稳定。两边都不显著时方向翻转只是噪声，仍算 stable。
     */
    static String crosstabVerdict(boolean baseSignificant, Double baseResidual, boolean significant, Double residual) {
        boolean flipped = baseResidual != null && residual != null && Math.signum(baseResidual) * Math.signum(residual) < 0;
        if (baseSignificant) {
            if (flipped) {
                return REVERSED;
            }
            return significant ? STABLE : WEAKENED;
        }
        return significant ? EMERGED : STABLE;
    }

    /** 基线里调整残差绝对值最大的格，并列时取先出现的。 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> primaryCell(Map<String, Object> table) {
        Map<String, Object> best = null;
        double largest = -1;
        for (Map<String, Object> cell : (List<Map<String, Object>>) table.get("cells")) {
            Double residual = decimal(cell.get("adjustedResidual"));
            if (residual != null && Math.abs(residual) > largest) {
                largest = Math.abs(residual);
                best = cell;
            }
        }
        return best;
    }

    @SuppressWarnings("unchecked")
    private static Double residualAt(Map<String, Object> table, Map<String, Object> cell) {
        for (Map<String, Object> candidate : (List<Map<String, Object>>) table.get("cells")) {
            if (Objects.equals(candidate.get("row"), cell.get("row")) && Objects.equals(candidate.get("column"), cell.get("column"))) {
                return decimal(candidate.get("adjustedResidual"));
            }
        }
        return null;
    }

    private static Map<String, Object> describeCell(Map<String, Object> table, Map<String, Object> cell) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("row", cell.get("row"));
        tree.put("column", cell.get("column"));
        tree.put("rowLabel", headerLabel(table.get("rows"), cell.get("row")));
        tree.put("columnLabel", headerLabel(table.get("columns"), cell.get("column")));
        tree.put("count", cell.get("count"));
        tree.put("residual", cell.get("adjustedResidual"));
        return tree;
    }

    private static Object headerLabel(Object headers, Object value) {
        if (headers instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof Map<?, ?> header && Objects.equals(header.get("value"), value)) {
                    return header.get("label");
                }
            }
        }
        return value;
    }

    // ---------- 组间比较 ----------

    // ---------- 相关 ----------

    /** 基线里每个不是包含关系、算得出 r 的对，各成一项结果。 */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> correlationFindings(Correlation.Spec spec, Map<String, Object> base, List<Run> runs) {
        Map<String, String> labels = new HashMap<>();
        for (Map<String, Object> variable : (List<Map<String, Object>>) base.get("variables")) {
            labels.put(String.valueOf(variable.get("code")), String.valueOf(variable.get("label")));
        }
        String method = spec.spearman() ? "斯皮尔曼" : "皮尔逊";
        List<Map<String, Object>> findings = new ArrayList<>();
        for (Map<String, Object> basePair : (List<Map<String, Object>>) base.get("pairs")) {
            if (basePair.get("partWhole") != null || basePair.get("r") == null) {
                continue;
            }
            String id = String.valueOf(basePair.get("id"));
            List<Map<String, Object>> results = new ArrayList<>();
            for (Run run : runs) {
                Map<String, Object> result = start(run);
                if (run.scenario().applicable()) {
                    Map<String, Object> pair = correlationPair(run.results().get(spec.id()), id);
                    result.put("n", pair == null ? 0 : number(pair.get("n")));
                    result.put("r", pair == null ? null : pair.get("r"));
                    result.put("pAdjusted", pair == null ? null : pair.get("pAdjusted"));
                    result.put("significant", pair != null && significant(pair));
                    result.put("verdict", correlationVerdict(basePair, pair));
                }
                results.add(result);
            }
            Map<String, Object> baseline = new LinkedHashMap<>();
            baseline.put("n", number(basePair.get("n")));
            baseline.put("method", spec.method());
            baseline.put("r", basePair.get("r"));
            baseline.put("pAdjusted", basePair.get("pAdjusted"));
            baseline.put("significant", significant(basePair));
            String title = labels.get(String.valueOf(basePair.get("a"))) + " 与 " + labels.get(String.valueOf(basePair.get("b"))) + "（" + method + "相关）";
            findings.add(finding(id, "correlation", title, baseline, results));
        }
        return findings;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> correlationPair(Map<String, Object> result, String id) {
        if (result == null) {
            return null;
        }
        return ((List<Map<String, Object>>) result.get("pairs")).stream().filter(pair -> id.equals(pair.get("id"))).findFirst().orElse(null);
    }

    private static boolean significant(Map<String, Object> pair) {
        return pair.get("pAdjusted") instanceof Number p && p.doubleValue() < ALPHA;
    }

    /** r 用页面显示的两位小数比较，研究者照着页面上的数字能复算。 */
    static String correlationVerdict(Map<String, Object> base, Map<String, Object> current) {
        if (current == null || base.get("pAdjusted") == null || current.get("pAdjusted") == null
                || !(base.get("r") instanceof Number baseR) || !(current.get("r") instanceof Number r)) {
            return INSUFFICIENT;
        }
        BigDecimal before = BigDecimal.valueOf(baseR.doubleValue()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal after = BigDecimal.valueOf(r.doubleValue()).setScale(2, RoundingMode.HALF_UP);
        if (significant(base)) {
            if (before.signum() * after.signum() < 0) {
                return REVERSED;
            }
            if (!significant(current)) {
                return WEAKENED;
            }
            return after.subtract(before).abs().compareTo(SHIFT_R) >= 0 ? SHIFTED : STABLE;
        }
        return significant(current) ? EMERGED : STABLE;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> compareFinding(String id, String title, Map<String, Object> base, List<Run> runs) {
        Map<String, Object> contrast = (Map<String, Object>) base.get("contrast");
        Double baseDifference = contrast == null ? null : decimal(contrast.get("difference"));
        boolean baseUsable = usableComparison(base) && baseDifference != null;
        List<Map<String, Object>> results = new ArrayList<>();
        for (Run run : runs) {
            Map<String, Object> result = start(run);
            Map<String, Object> current = run.results().get(id);
            if (run.scenario().applicable()) {
                Double difference = contrast == null ? null : differenceAt(current, contrast);
                Map<String, Object> effect = (Map<String, Object>) current.get("effect");
                result.put("n", number(current.get("n")));
                result.put("pValue", current.get("pValue"));
                result.put("significant", current.get("significant"));
                result.put("difference", difference);
                result.put("effect", effect == null ? null : effect.get("value"));
                result.put("verdict", baseUsable && usableComparison(current) && difference != null
                        ? crosstabVerdict(Boolean.TRUE.equals(base.get("significant")), baseDifference, Boolean.TRUE.equals(current.get("significant")), difference)
                        : INSUFFICIENT);
            }
            results.add(result);
        }
        Map<String, Object> baseline = new LinkedHashMap<>();
        baseline.put("n", number(base.get("n")));
        baseline.put("pValue", base.get("pValue"));
        baseline.put("significant", base.get("significant"));
        baseline.put("method", base.get("method"));
        baseline.put("effect", base.get("effect"));
        baseline.put("contrast", contrast);
        return finding(id, "compare", title, baseline, results);
    }

    /** 能做检验，参与检验的每组都不少于 10 份。 */
    private static boolean usableComparison(Map<String, Object> result) {
        return result.get("pValue") != null && !Boolean.TRUE.equals(result.get("lowN"));
    }

    /** 基线对比的两组在这个条件下的均值差（to 减 from），用显示的两位小数均值；有一组没参与检验时为 null。 */
    @SuppressWarnings("unchecked")
    private static Double differenceAt(Map<String, Object> result, Map<String, Object> contrast) {
        Double from = null;
        Double to = null;
        for (Map<String, Object> group : (List<Map<String, Object>>) result.get("groups")) {
            if (!Boolean.TRUE.equals(group.get("tested"))) {
                continue;
            }
            if (Objects.equals(group.get("value"), contrast.get("from"))) {
                from = decimal(group.get("mean"));
            } else if (Objects.equals(group.get("value"), contrast.get("to"))) {
                to = decimal(group.get("mean"));
            }
        }
        return from == null || to == null ? null : round(to - from, 2);
    }

    private static String crosstabId(Pair pair) {
        return "crosstab:" + pair.row() + ":" + pair.column();
    }

    private static String crosstabTitle(Pair pair, Map<String, Item> items) {
        return titleOf(pair.row(), items) + " × " + titleOf(pair.column(), items);
    }

    private static String titleOf(String code, Map<String, Item> items) {
        Item item = items.get(code);
        return item == null || item.title() == null ? code : item.title();
    }

    // ---------- 合成 ----------

    private static Map<String, Object> start(Run run) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scenario", run.scenario().id());
        if (!run.scenario().applicable()) {
            result.put("n", run.scenario().answers().size());
            result.put("verdict", NOT_APPLICABLE);
        }
        return result;
    }

    private static Map<String, Object> finding(String id, String kind, String title, Map<String, Object> baseline, List<Map<String, Object>> results) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("id", id);
        tree.put("kind", kind);
        tree.put("title", title);
        tree.put("baseline", baseline);
        tree.put("results", results);
        tree.put("overall", overall(results.stream().map(result -> String.valueOf(result.get("verdict"))).toList()));
        return tree;
    }

    /** 取所有适用条件里最坏的判定；样本不足和不适用不参与，全都不参与时是 insufficient。 */
    static String overall(List<String> verdicts) {
        String worst = null;
        for (String verdict : verdicts) {
            if (severity(verdict) > 0 && (worst == null || severity(verdict) > severity(worst))) {
                worst = verdict;
            }
        }
        return worst == null ? INSUFFICIENT : worst;
    }

    /** 3 最坏，1 稳定，0 不参与。 */
    static int severity(String verdict) {
        return switch (verdict) {
            case REVERSED, CHANGED -> 3;
            case WEAKENED, EMERGED, SHIFTED -> 2;
            case STABLE -> 1;
            default -> 0;
        };
    }

    /** 排序：变化大的在前，然后是有变化的、样本不足的，稳定的最后。 */
    private static int rank(String overall) {
        return switch (severity(overall)) {
            case 3 -> 0;
            case 2 -> 1;
            case 1 -> 3;
            default -> 2;
        };
    }

    private static Map<String, Object> summary(List<Map<String, Object>> findings) {
        int stable = 0;
        int sensitive = 0;
        int insufficient = 0;
        for (Map<String, Object> finding : findings) {
            int severity = severity(String.valueOf(finding.get("overall")));
            if (severity == 1) {
                stable++;
            } else if (severity > 1) {
                sensitive++;
            } else {
                insufficient++;
            }
        }
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("total", findings.size());
        tree.put("stable", stable);
        tree.put("sensitive", sensitive);
        tree.put("insufficient", insufficient);
        return tree;
    }

    private static Map<String, Item> items(SurveyDefinition survey) {
        Map<String, Item> items = new HashMap<>();
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if (item.code() != null) {
                    items.put(item.code(), item);
                }
            }
        }
        return items;
    }

    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static Double decimal(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private static double round(double value, int digits) {
        return BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP).doubleValue();
    }
}
