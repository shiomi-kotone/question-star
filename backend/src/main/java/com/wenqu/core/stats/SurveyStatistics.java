package com.wenqu.core.stats;

import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import org.apache.commons.math3.stat.descriptive.DescriptiveStatistics;
import org.apache.commons.math3.stat.inference.ChiSquareTest;

/**
 * 统计层（ANA-02、ANA-04、ANA-07）：确定的计算，每个结果都有稳定编号，解读层引用这些编号。
 * responses 的每一项是一份答卷的“变量名 → 答案”，包含题目答案、计算变量和隐藏字段。
 * <p>对应功能：ANA-10 NPS 分析。
 */
public final class SurveyStatistics {

    private static final double LOW_EXPECTED = 5;
    private static final double LOW_EXPECTED_SHARE = 0.2;
    private static final double ALPHA = 0.05;

    /** 分类变量的一个取值和显示文字。 */
    public record Category(String value, String label) {
    }

    private final QuestionTypes types;

    public SurveyStatistics(QuestionTypes types) {
        this.types = types;
    }

    public List<Map<String, Object>> summarize(SurveyDefinition survey, List<Map<String, Object>> responses) {
        List<Map<String, Object>> results = new ArrayList<>();
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                Optional<QuestionType> type = types.find(item.type());
                if (type.isPresent() && type.get().answerable() && item.code() != null) {
                    results.add(summarizeItem(item, responses));
                }
            }
        }
        return results;
    }

    private static Map<String, Object> summarizeItem(Item item, List<Map<String, Object>> responses) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", "summary:" + item.code());
        result.put("itemId", item.id());
        result.put("code", item.code());
        result.put("type", item.type());
        result.put("title", item.title());
        result.put("total", responses.size());
        List<Object> answers = new ArrayList<>();
        for (Map<String, Object> response : responses) {
            Object answer = response.get(item.code());
            if (answer != null) {
                answers.add(answer);
            }
        }
        result.put("answered", answers.size());
        result.put("skipped", responses.size() - answers.size());
        switch (item.type()) {
            case "matrix_single" -> result.put("rows", matrixRows(item, answers));
            case "matrix_multiple" -> result.put("rows", matrixMultipleRows(item, answers));
            case "multi_blank" -> result.put("blanks", blanks(item, answers));
            case "ranking" -> result.put("ranking", ranking(item, answers));
            case "multiple_choice" -> result.put("options", multipleOptions(item, answers));
            case "short_text", "multi_line_text", "date", "ai.interview" -> {
            }
            default -> singleResult(item, answers, result);
        }
        return result;
    }

    private static void singleResult(Item item, List<Object> answers, Map<String, Object> result) {
        List<Category> categories = categories(item);
        if (!categories.isEmpty()) {
            result.put("options", counts(categories, answers.stream().map(SurveyStatistics::label).toList()));
        }
        List<Double> numbers = new ArrayList<>();
        for (Object answer : answers) {
            numberOf(item, answer).ifPresent(numbers::add);
        }
        if (!numbers.isEmpty()) {
            result.put("numeric", numeric(numbers));
        }
        if ("nps".equals(item.type()) && !numbers.isEmpty()) {
            result.put("nps", nps(numbers));
        }
    }

    /** 带分值的选项按分值统计均值，李克特、星级、NPS 和数字题直接取数值。 */
    public static Optional<Double> numberOf(Item item, Object answer) {
        Object value = unwrap(answer);
        if (value instanceof Number number) {
            return Optional.of(number.doubleValue());
        }
        if (item.props().get("choices") instanceof List<?> choices) {
            for (Object element : choices) {
                if (element instanceof Map<?, ?> choice && String.valueOf(value).equals(String.valueOf(choice.get("value"))) && choice.get("score") instanceof Number score) {
                    return Optional.of(score.doubleValue());
                }
            }
        }
        return Optional.empty();
    }

    private static Map<String, Object> numeric(List<Double> numbers) {
        DescriptiveStatistics stats = new DescriptiveStatistics();
        numbers.forEach(stats::addValue);
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("n", numbers.size());
        tree.put("mean", round(stats.getMean(), 2));
        tree.put("sd", numbers.size() > 1 ? round(stats.getStandardDeviation(), 2) : null);
        tree.put("median", round(stats.getPercentile(50), 2));
        tree.put("min", round(stats.getMin(), 2));
        tree.put("max", round(stats.getMax(), 2));
        return tree;
    }

    /** NPS = 推荐者（9、10）占比 - 贬损者（0～6）占比，范围是 -100 到 100。 */
    private static Map<String, Object> nps(List<Double> numbers) {
        long promoters = numbers.stream().filter(value -> value >= 9).count();
        long detractors = numbers.stream().filter(value -> value <= 6).count();
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("promoters", promoters);
        tree.put("passives", numbers.size() - promoters - detractors);
        tree.put("detractors", detractors);
        tree.put("score", round((promoters - detractors) * 100.0 / numbers.size(), 1));
        return tree;
    }

    private static List<Map<String, Object>> multipleOptions(Item item, List<Object> answers) {
        List<Map<String, Object>> options = new ArrayList<>();
        for (Category category : categories(item)) {
            long count = answers.stream().filter(answer -> selected(answer, category.value())).count();
            options.add(option(category, count, answers.size()));
        }
        return options;
    }

    private static boolean selected(Object answer, String value) {
        if (!(answer instanceof Collection<?> list)) {
            return false;
        }
        return list.stream().anyMatch(element -> value.equals(String.valueOf(unwrap(element))));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> matrixRows(Item item, List<Object> answers) {
        List<Category> columns = options(item.props().get("columns"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Category row : options(item.props().get("rows"))) {
            List<Object> cells = new ArrayList<>();
            for (Object answer : answers) {
                if (answer instanceof Map<?, ?> map && map.get(row.value()) != null) {
                    cells.add(((Map<String, Object>) map).get(row.value()));
                }
            }
            Map<String, Object> tree = new LinkedHashMap<>();
            tree.put("id", "summary:" + item.code() + "." + row.value());
            tree.put("value", row.value());
            tree.put("label", row.label());
            tree.put("answered", cells.size());
            tree.put("options", counts(columns, cells.stream().map(SurveyStatistics::label).toList()));
            List<Double> numbers = new ArrayList<>();
            for (Object cell : cells) {
                scoreOf(item, cell).ifPresent(numbers::add);
            }
            if (!numbers.isEmpty()) {
                tree.put("numeric", numeric(numbers));
            }
            rows.add(tree);
        }
        return rows;
    }

    /** QT-15 矩阵多选：每一行各列被选的次数，占比的分母是这一行答了的份数（一份可以选多列，占比之和可能超过 100%）。 */
    private static List<Map<String, Object>> matrixMultipleRows(Item item, List<Object> answers) {
        List<Category> columns = options(item.props().get("columns"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Category row : options(item.props().get("rows"))) {
            List<Object> picks = new ArrayList<>();
            for (Object answer : answers) {
                if (answer instanceof Map<?, ?> map && map.get(row.value()) instanceof Collection<?> list && !list.isEmpty()) {
                    picks.add(list);
                }
            }
            List<Map<String, Object>> counts = new ArrayList<>();
            for (Category column : columns) {
                long count = picks.stream().filter(pick -> selected(pick, column.value())).count();
                counts.add(option(column, count, picks.size()));
            }
            Map<String, Object> tree = new LinkedHashMap<>();
            tree.put("id", "summary:" + item.code() + "." + row.value());
            tree.put("value", row.value());
            tree.put("label", row.label());
            tree.put("answered", picks.size());
            tree.put("options", counts);
            rows.add(tree);
        }
        return rows;
    }

    /** QT-16 多项填空：每一空填了的份数，内容到答卷页看。 */
    private static List<Map<String, Object>> blanks(Item item, List<Object> answers) {
        List<Map<String, Object>> blanks = new ArrayList<>();
        for (Category blank : options(item.props().get("rows"))) {
            long filled = answers.stream()
                    .filter(answer -> answer instanceof Map<?, ?> map && map.get(blank.value()) instanceof String text && !text.isBlank()).count();
            Map<String, Object> tree = new LinkedHashMap<>();
            tree.put("value", blank.value());
            tree.put("label", blank.label());
            tree.put("filled", filled);
            blanks.add(tree);
        }
        return blanks;
    }

    /**
     * QT-18 排序：每个选项的平均名次（只算排了它的答卷，越小越靠前）、排第 1 的份数和各名次的份数。
     * 按平均名次从前到后，没人排的放最后。
     */
    private static List<Map<String, Object>> ranking(Item item, List<Object> answers) {
        List<Category> choices = options(item.props().get("choices"));
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Category choice : choices) {
            long[] positions = new long[choices.size()];
            long ranked = 0;
            double sum = 0;
            for (Object answer : answers) {
                if (!(answer instanceof List<?> list)) {
                    continue;
                }
                int index = -1;
                for (int i = 0; i < list.size(); i++) {
                    if (choice.value().equals(String.valueOf(list.get(i)))) {
                        index = i;
                        break;
                    }
                }
                if (index >= 0 && index < positions.length) {
                    positions[index]++;
                    ranked++;
                    sum += index + 1;
                }
            }
            Map<String, Object> tree = new LinkedHashMap<>();
            tree.put("value", choice.value());
            tree.put("label", choice.label());
            tree.put("ranked", ranked);
            tree.put("meanRank", ranked == 0 ? null : round(sum / ranked, 2));
            tree.put("first", positions.length == 0 ? 0 : positions[0]);
            tree.put("firstPercent", answers.isEmpty() || positions.length == 0 ? null : round(positions[0] * 100.0 / answers.size(), 1));
            List<Long> counts = new ArrayList<>();
            for (long count : positions) {
                counts.add(count);
            }
            tree.put("positions", counts);
            entries.add(tree);
        }
        entries.sort(java.util.Comparator.comparing((Map<String, Object> entry) -> entry.get("meanRank") == null ? Double.MAX_VALUE : (Double) entry.get("meanRank")));
        return entries;
    }

    public static Optional<Double> scoreOf(Item item, Object cell) {
        if (item.props().get("columns") instanceof List<?> columns) {
            for (Object element : columns) {
                if (element instanceof Map<?, ?> column && String.valueOf(cell).equals(String.valueOf(column.get("value"))) && column.get("score") instanceof Number score) {
                    return Optional.of(score.doubleValue());
                }
            }
        }
        return Optional.empty();
    }

    private static List<Map<String, Object>> counts(List<Category> categories, List<String> values) {
        List<Map<String, Object>> options = new ArrayList<>();
        for (Category category : categories) {
            long count = values.stream().filter(category.value()::equals).count();
            options.add(option(category, count, values.size()));
        }
        return options;
    }

    private static Map<String, Object> option(Category category, long count, int base) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("value", category.value());
        tree.put("label", category.label());
        tree.put("count", count);
        tree.put("percent", base == 0 ? null : round(count * 100.0 / base, 1));
        return tree;
    }

    /** 交叉分析和卡方检验。行变量和列变量必须是单值的分类题，只统计两题都回答了的答卷。 */
    public Map<String, Object> crosstab(SurveyDefinition survey, String rowCode, String columnCode, List<Map<String, Object>> responses) {
        List<Category> rows = categoriesFor(survey, rowCode, responses);
        List<Category> columns = categoriesFor(survey, columnCode, responses);
        long[][] counts = new long[rows.size()][columns.size()];
        long n = 0;
        for (Map<String, Object> response : responses) {
            int row = indexOf(rows, response.get(rowCode));
            int column = indexOf(columns, response.get(columnCode));
            if (row >= 0 && column >= 0) {
                counts[row][column]++;
                n++;
            }
        }
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("id", "crosstab:" + rowCode + ":" + columnCode);
        tree.put("type", "crosstab");
        tree.put("rowCode", rowCode);
        tree.put("columnCode", columnCode);
        tree.put("n", n);
        tree.put("rows", labels(rows));
        tree.put("columns", labels(columns));
        tree.put("cells", cells(rows, columns, counts));
        chiSquare(counts, tree);
        return tree;
    }

    private static List<Map<String, Object>> labels(List<Category> categories) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Category category : categories) {
            Map<String, Object> tree = new LinkedHashMap<>();
            tree.put("value", category.value());
            tree.put("label", category.label());
            list.add(tree);
        }
        return list;
    }

    private static List<Map<String, Object>> cells(List<Category> rows, List<Category> columns, long[][] counts) {
        long[] columnTotals = new long[columns.size()];
        long total = 0;
        for (long[] line : counts) {
            for (int c = 0; c < line.length; c++) {
                columnTotals[c] += line[c];
                total += line[c];
            }
        }
        List<Map<String, Object>> cells = new ArrayList<>();
        for (int r = 0; r < rows.size(); r++) {
            long rowTotal = 0;
            for (long count : counts[r]) {
                rowTotal += count;
            }
            for (int c = 0; c < columns.size(); c++) {
                Map<String, Object> cell = new LinkedHashMap<>();
                cell.put("row", rows.get(r).value());
                cell.put("column", columns.get(c).value());
                cell.put("count", counts[r][c]);
                cell.put("rowPercent", rowTotal == 0 ? null : round(counts[r][c] * 100.0 / rowTotal, 1));
                cell.put("adjustedResidual", adjustedResidual(counts[r][c], rowTotal, columnTotals[c], total));
                cells.add(cell);
            }
        }
        return cells;
    }

    /**
     * 调整后标准化残差（ANA-19 用来找“主要差异格”）：r = (O - E) / sqrt(E (1 - 行合计/N) (1 - 列合计/N))，
     * 绝对值大于 1.96 大致表示这一格偏离独立假设。全零的行列、或者只有一行一列有数据时没有意义，返回 null。
     */
    private static Double adjustedResidual(long observed, long rowTotal, long columnTotal, long total) {
        if (total == 0) {
            return null;
        }
        double expected = (double) rowTotal * columnTotal / total;
        double variance = expected * (1 - (double) rowTotal / total) * (1 - (double) columnTotal / total);
        if (expected == 0 || variance <= 0) {
            return null;
        }
        return round((observed - expected) / Math.sqrt(variance), 2);
    }

    /** 全零的行和列不参与检验。期望频数小于 5 的格子超过 20% 时带 lowExpected 标记。 */
    private static void chiSquare(long[][] counts, Map<String, Object> tree) {
        long[][] table = withoutEmptyLines(counts);
        if (table.length < 2 || table[0].length < 2) {
            tree.put("chiSquare", null);
            tree.put("df", null);
            tree.put("pValue", null);
            tree.put("significant", false);
            tree.put("lowExpected", false);
            tree.put("cramersV", null);
            return;
        }
        ChiSquareTest test = new ChiSquareTest();
        double statistic = test.chiSquare(table);
        double p = test.chiSquareTest(table);
        tree.put("chiSquare", round(statistic, 2));
        tree.put("df", (table.length - 1) * (table[0].length - 1));
        tree.put("pValue", p);
        tree.put("significant", p < ALPHA);
        tree.put("lowExpected", lowExpected(table));
        tree.put("cramersV", round(cramersV(table, statistic), 3));
    }

    /** Cramér's V = sqrt(x² / (N (min(行数, 列数) - 1)))，0 到 1，表示关联的强弱，和样本量无关。 */
    private static double cramersV(long[][] table, double statistic) {
        long total = 0;
        for (long[] row : table) {
            for (long count : row) {
                total += count;
            }
        }
        return Math.sqrt(statistic / (total * (Math.min(table.length, table[0].length) - 1)));
    }

    private static long[][] withoutEmptyLines(long[][] counts) {
        int columns = counts.length == 0 ? 0 : counts[0].length;
        List<Integer> keptColumns = new ArrayList<>();
        for (int c = 0; c < columns; c++) {
            long total = 0;
            for (long[] row : counts) {
                total += row[c];
            }
            if (total > 0) {
                keptColumns.add(c);
            }
        }
        List<long[]> rows = new ArrayList<>();
        for (long[] row : counts) {
            long[] kept = new long[keptColumns.size()];
            long total = 0;
            for (int i = 0; i < kept.length; i++) {
                kept[i] = row[keptColumns.get(i)];
                total += kept[i];
            }
            if (total > 0) {
                rows.add(kept);
            }
        }
        return rows.toArray(new long[0][]);
    }

    private static boolean lowExpected(long[][] table) {
        long[] rowTotals = new long[table.length];
        long[] columnTotals = new long[table[0].length];
        long total = 0;
        for (int r = 0; r < table.length; r++) {
            for (int c = 0; c < table[r].length; c++) {
                rowTotals[r] += table[r][c];
                columnTotals[c] += table[r][c];
                total += table[r][c];
            }
        }
        int low = 0;
        for (long rowTotal : rowTotals) {
            for (long columnTotal : columnTotals) {
                if ((double) rowTotal * columnTotal / total < LOW_EXPECTED) {
                    low++;
                }
            }
        }
        return (double) low / (rowTotals.length * columnTotals.length) > LOW_EXPECTED_SHARE;
    }

    private static int indexOf(List<Category> categories, Object answer) {
        if (answer == null) {
            return -1;
        }
        String value = label(answer);
        for (int i = 0; i < categories.size(); i++) {
            if (categories.get(i).value().equals(value)) {
                return i;
            }
        }
        return -1;
    }

    private static List<Category> categoriesFor(SurveyDefinition survey, String code, List<Map<String, Object>> responses) {
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if (code.equals(item.code())) {
                    return categories(item);
                }
            }
        }
        List<Category> arms = ComparisonVariables.randomGroups(survey).get(code);
        if (arms != null) {
            return arms;
        }
        TreeSet<String> values = new TreeSet<>();
        for (Map<String, Object> response : responses) {
            if (response.get(code) != null) {
                values.add(label(response.get(code)));
            }
        }
        return values.stream().map(value -> new Category(value, value)).toList();
    }

    public static List<Category> categories(Item item) {
        return switch (item.type()) {
            case "single_choice", "dropdown", "multiple_choice" -> options(item.props().get("choices"));
            case "yes_no" -> List.of(new Category("true", text(item, "yesLabel", "是")), new Category("false", text(item, "noLabel", "否")));
            case "consent" -> List.of(new Category("true", text(item, "agreeLabel", "同意")), new Category("false", text(item, "declineLabel", "不同意")));
            case "likert" -> range(1, size(item, "levels", 5));
            case "rating" -> range(1, size(item, "max", 5));
            case "nps" -> range(0, 10);
            default -> List.of();
        };
    }

    private static String text(Item item, String key, String fallback) {
        return item.props().get(key) instanceof String value ? value : fallback;
    }

    private static int size(Item item, String key, int fallback) {
        return item.props().get(key) instanceof Number number ? number.intValue() : fallback;
    }

    private static List<Category> range(int low, int high) {
        List<Category> categories = new ArrayList<>();
        for (int i = low; i <= high; i++) {
            categories.add(new Category(String.valueOf(i), String.valueOf(i)));
        }
        return categories;
    }

    static List<Category> options(Object source) {
        List<Category> categories = new ArrayList<>();
        if (source instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof Map<?, ?> option) {
                    categories.add(new Category(String.valueOf(option.get("value")), String.valueOf(option.get("label"))));
                }
            }
        }
        return categories;
    }

    private static Object unwrap(Object answer) {
        return answer instanceof Map<?, ?> map && map.containsKey("value") ? map.get("value") : answer;
    }

    /** 分类用的字符串形式。4.0 和 4 是同一个分类。 */
    public static String label(Object answer) {
        Object value = unwrap(answer);
        if (value instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue())) {
            return Long.toString(number.longValue());
        }
        return String.valueOf(value);
    }

    private static double round(double value, int digits) {
        return BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP).doubleValue();
    }
}
