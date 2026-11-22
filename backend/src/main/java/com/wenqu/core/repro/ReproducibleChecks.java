package com.wenqu.core.repro;

import com.wenqu.core.stats.Correlation;
import com.wenqu.core.stats.GroupComparison;
import com.wenqu.core.stats.SurveyStatistics;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * 可复现包（RPT-10）的数据和核对清单。
 *
 * <p>把分析页用到的每个统计，拆成“每份答卷用了什么值”和“服务端算出了什么”两部分：前者写进 analysis_columns.csv，
 * 后者写进 analysis.json，包里的 reproduce.py 只用 Python 标准库，从前者把后者重新算一遍并逐项比对。
 *
 * <pre>
 * 列名前缀  num:题  数值（李克特、数字题原值；带分值的选项取分值），分题统计的均值和标准差用它
 *           cat:题  类别（选项值，是否题为 true/false），分题计数和交叉表用它；多选写成 JSON 数组
 *           grp:变量 组间比较的分组；var:变量 组间比较的结果和相关分析的变量（量表分、计算变量由服务端按问卷定义算出）
 * 核对种类  numeric 均值和标准差；options、multi 计数；nps 净推荐值；crosstab 卡方；compare 组间检验；correlation 相关和 Holm
 * </pre>
 *
 * 服务端写进 analysis.json 的期望值就是页面上显示的结果，和页面同一次计算，所以脚本对得上就说明页面上的数字可以复现。
 */
public final class ReproducibleChecks {

    public static final String FORMAT = "wenqu.analysis";
    public static final int FORMAT_VERSION = 1;

    private ReproducibleChecks() {
    }

    public record CompareInput(GroupComparison.Spec spec, Map<String, Object> result) {}

    public record CorrelationInput(Correlation.Spec spec, Map<String, Object> result) {}

    /**
     * rows 是分析用的答卷（变量名 → 值，含计算变量和隐藏字段），ids 是对应的答卷编号；
     * summaries、crosstabs 是 SurveyStatistics 对同一批答卷的结果。
     */
    public record Inputs(SurveyDefinition survey, List<Long> ids, List<Map<String, Object>> rows, List<Map<String, Object>> summaries,
                         List<Map<String, Object>> crosstabs, List<CompareInput> comparisons, CorrelationInput correlation) {}

    /** columns 第一列是 response_id；cells 每行和 columns 对齐，空串表示这份答卷没有这个值。 */
    public record Table(List<String> columns, List<List<String>> cells) {}

    public record Built(Table table, List<Map<String, Object>> checks) {}

    public static Built build(Inputs inputs) {
        Columns columns = new Columns(inputs.rows().size());
        List<Map<String, Object>> checks = new ArrayList<>();
        Map<String, Item> items = new LinkedHashMap<>();
        inputs.survey().blocks().forEach(block -> block.items().forEach(item -> items.put(item.code(), item)));

        for (Map<String, Object> summary : inputs.summaries()) {
            Item item = items.get(String.valueOf(summary.get("code")));
            if (item == null) {
                continue;
            }
            if (summary.get("rows") instanceof List<?> rows) {
                for (Object element : rows) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> row = (Map<String, Object>) element;
                    String rowValue = String.valueOf(row.get("value"));
                    Function<Map<String, Object>, Object> cell = response -> response.get(item.code()) instanceof Map<?, ?> map ? map.get(rowValue) : null;
                    String suffix = item.code() + "." + rowValue;
                    summaryChecks(checks, columns, inputs.rows(), row, suffix, cell,
                            value -> SurveyStatistics.scoreOf(item, value), false);
                }
                continue;
            }
            boolean multi = "multiple_choice".equals(item.type());
            summaryChecks(checks, columns, inputs.rows(), summary, item.code(), response -> response.get(item.code()),
                    value -> SurveyStatistics.numberOf(item, value), multi);
        }

        for (Map<String, Object> table : inputs.crosstabs()) {
            String row = String.valueOf(table.get("rowCode"));
            String column = String.valueOf(table.get("columnCode"));
            columns.categories("cat:" + row, inputs.rows(), response -> response.get(row));
            columns.categories("cat:" + column, inputs.rows(), response -> response.get(column));
            Map<String, Object> check = check(table.get("id"), "crosstab");
            check.put("row", "cat:" + row);
            check.put("column", "cat:" + column);
            check.put("rowValues", values(table.get("rows")));
            check.put("columnValues", values(table.get("columns")));
            Map<String, Object> expected = new LinkedHashMap<>();
            expected.put("n", table.get("n"));
            expected.put("chiSquare", table.get("chiSquare"));
            expected.put("df", table.get("df"));
            expected.put("pValue", table.get("pValue"));
            check.put("expected", expected);
            checks.add(check);
        }

        for (CompareInput input : inputs.comparisons()) {
            GroupComparison.Spec spec = input.spec();
            String group = "grp:" + spec.groupCode();
            String outcome = "var:" + spec.outcome();
            columns.put(group, inputs.rows(), spec.groupOf()::apply);
            columns.numbers(outcome, inputs.rows(), response -> Optional.ofNullable(spec.outcomeOf().apply(response)));
            Map<String, Object> result = input.result();
            Map<String, Object> check = check(result.get("id"), "compare");
            check.put("group", group);
            check.put("outcome", outcome);
            List<Map<String, Object>> groups = new ArrayList<>();
            for (Object element : (List<?>) result.get("groups")) {
                Map<?, ?> entry = (Map<?, ?>) element;
                Map<String, Object> expectedGroup = new LinkedHashMap<>();
                expectedGroup.put("value", entry.get("value"));
                expectedGroup.put("n", entry.get("n"));
                expectedGroup.put("mean", entry.get("mean"));
                groups.add(expectedGroup);
            }
            Map<String, Object> expected = new LinkedHashMap<>();
            expected.put("groups", groups);
            expected.put("method", result.get("method"));
            expected.put("statistic", result.get("statistic"));
            expected.put("df", result.get("df"));
            expected.put("df1", result.get("df1"));
            expected.put("df2", result.get("df2"));
            expected.put("pValue", result.get("pValue"));
            check.put("expected", expected);
            checks.add(check);
        }

        CorrelationInput correlation = inputs.correlation();
        if (correlation != null) {
            Correlation.Spec spec = correlation.spec();
            List<String> variables = new ArrayList<>();
            for (int i = 0; i < spec.variables().size(); i++) {
                String name = "var:" + spec.variables().get(i).code();
                Function<Map<String, Object>, Double> reader = spec.readers().get(i);
                columns.numbers(name, inputs.rows(), response -> Optional.ofNullable(reader.apply(response)));
                variables.add(name);
            }
            Map<String, Object> check = check(correlation.result().get("id"), "correlation");
            check.put("variables", variables);
            check.put("method", spec.method());
            List<Map<String, Object>> pairs = new ArrayList<>();
            for (Object element : (List<?>) correlation.result().get("pairs")) {
                Map<?, ?> pair = (Map<?, ?>) element;
                Map<String, Object> expected = new LinkedHashMap<>();
                expected.put("a", "var:" + pair.get("a"));
                expected.put("b", "var:" + pair.get("b"));
                expected.put("n", pair.get("n"));
                expected.put("r", pair.get("r"));
                expected.put("p", pair.get("p"));
                expected.put("pAdjusted", pair.get("pAdjusted"));
                expected.put("tested", pair.get("pAdjusted") != null);
                pairs.add(expected);
            }
            check.put("expected", Map.of("pairs", pairs));
            checks.add(check);
        }
        return new Built(columns.table(inputs.ids()), checks);
    }

    /** 一个题（或矩阵的一行）的分题核对：有计数就核对计数，有均值就核对均值。 */
    @SuppressWarnings("unchecked")
    private static void summaryChecks(List<Map<String, Object>> checks, Columns columns, List<Map<String, Object>> rows, Map<String, Object> summary,
                                      String code, Function<Map<String, Object>, Object> answer, Function<Object, Optional<Double>> number, boolean multi) {
        String id = String.valueOf(summary.get("id"));
        if (summary.get("options") instanceof List<?> options && !options.isEmpty()) {
            String column = "cat:" + code;
            if (multi) {
                columns.put(column, rows, response -> answer.apply(response) instanceof Collection<?> list ? jsonArray(list) : null);
            } else {
                columns.categories(column, rows, answer);
            }
            Map<String, Object> check = check(id, multi ? "multi" : "options");
            check.put("column", column);
            Map<String, Object> counts = new LinkedHashMap<>();
            for (Object element : options) {
                Map<String, Object> option = (Map<String, Object>) element;
                counts.put(String.valueOf(option.get("value")), option.get("count"));
            }
            check.put("expected", Map.of("answered", summary.get("answered"), "counts", counts));
            checks.add(check);
        }
        if (summary.get("numeric") instanceof Map<?, ?> numeric) {
            String column = "num:" + code;
            columns.numbers(column, rows, response -> {
                Object value = answer.apply(response);
                return value == null ? Optional.empty() : number.apply(value);
            });
            Map<String, Object> check = check(id, "numeric");
            check.put("column", column);
            Map<String, Object> expected = new LinkedHashMap<>();
            expected.put("n", numeric.get("n"));
            expected.put("mean", numeric.get("mean"));
            expected.put("sd", numeric.get("sd"));
            check.put("expected", expected);
            checks.add(check);
            if (summary.get("nps") instanceof Map<?, ?> nps) {
                Map<String, Object> npsCheck = check(id + "#nps", "nps");
                npsCheck.put("column", column);
                npsCheck.put("expected", Map.of("score", nps.get("score")));
                checks.add(npsCheck);
            }
        }
    }

    private static Map<String, Object> check(Object id, String kind) {
        Map<String, Object> check = new LinkedHashMap<>();
        check.put("id", String.valueOf(id));
        check.put("kind", kind);
        return check;
    }

    private static List<String> values(Object categories) {
        List<String> values = new ArrayList<>();
        for (Object element : (List<?>) categories) {
            values.add(String.valueOf(((Map<?, ?>) element).get("value")));
        }
        return values;
    }

    private static String jsonArray(Collection<?> list) {
        StringBuilder out = new StringBuilder("[");
        for (Object element : list) {
            if (out.length() > 1) {
                out.append(',');
            }
            out.append('"').append(SurveyStatistics.label(element).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
        return out.append(']').toString();
    }

    /** 数字写成最短的十进制形式：4.0 写 4，3.50 写 3.5。 */
    static String number(double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    /** 按列收集每份答卷的值；同名的列只算一次（同一个变量在几个统计里出现时值相同）。 */
    private static final class Columns {

        private final int size;
        private final Map<String, String[]> columns = new LinkedHashMap<>();

        Columns(int size) {
            this.size = size;
        }

        void put(String name, List<Map<String, Object>> rows, Function<Map<String, Object>, String> value) {
            if (columns.containsKey(name)) {
                return;
            }
            String[] cells = new String[size];
            for (int i = 0; i < size; i++) {
                String text = value.apply(rows.get(i));
                cells[i] = text == null ? "" : text;
            }
            columns.put(name, cells);
        }

        void categories(String name, List<Map<String, Object>> rows, Function<Map<String, Object>, Object> answer) {
            put(name, rows, response -> {
                Object value = answer.apply(response);
                return value == null ? null : SurveyStatistics.label(value);
            });
        }

        void numbers(String name, List<Map<String, Object>> rows, Function<Map<String, Object>, Optional<Double>> reader) {
            put(name, rows, response -> reader.apply(response).filter(Double::isFinite).map(ReproducibleChecks::number).orElse(null));
        }

        Table table(List<Long> ids) {
            List<String> names = new ArrayList<>();
            names.add("response_id");
            names.addAll(columns.keySet());
            List<List<String>> cells = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                List<String> line = new ArrayList<>();
                line.add(String.valueOf(ids.get(i)));
                for (String[] column : columns.values()) {
                    line.add(column[i]);
                }
                cells.add(line);
            }
            return new Table(names, cells);
        }
    }

    /** RFC 4180：含逗号、引号、换行的格子加引号，引号写两遍。 */
    public static String csv(Table table) {
        StringBuilder out = new StringBuilder();
        appendLine(out, table.columns());
        for (List<String> line : table.cells()) {
            appendLine(out, line);
        }
        return out.toString();
    }

    private static void appendLine(StringBuilder out, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            String cell = cells.get(i);
            if (cell.contains(",") || cell.contains("\"") || cell.contains("\n") || cell.contains("\r")) {
                out.append('"').append(cell.replace("\"", "\"\"")).append('"');
            } else {
                out.append(cell);
            }
        }
        out.append("\r\n");
    }
}
