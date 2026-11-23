package com.wenqu.core.survey;

import com.wenqu.core.ai.InterviewAnswer;
import com.wenqu.core.expr.ExprRange;
import com.wenqu.core.expr.ExprType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** 内置题型注册表，对应功能清单 QT 模块的 P0 题型和 AI 访谈题。 */
public final class QuestionTypes {

    private static final Pattern DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern DATE_TIME = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2})?$");
    private static final Pattern TIME = Pattern.compile("^\\d{2}:\\d{2}(:\\d{2})?$");
    private static final Map<String, Pattern> TEXT_FORMATS = Map.of(
            "phone", Pattern.compile("^1\\d{10}$"),
            "email", Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"),
            "number", Pattern.compile("^-?\\d+(\\.\\d+)?$"));

    private final Map<String, QuestionType> types = new LinkedHashMap<>();

    private QuestionTypes() {
    }

    public static QuestionTypes builtIn() {
        QuestionTypes registry = new QuestionTypes();
        registry.register(new SingleChoice("single_choice"));
        registry.register(new SingleChoice("dropdown"));
        registry.register(new MultipleChoice());
        registry.register(new Toggle("yes_no"));
        registry.register(new Toggle("consent"));
        registry.register(new Text("short_text", false));
        registry.register(new Text("multi_line_text", true));
        registry.register(new NumberInput());
        registry.register(new DateInput());
        registry.register(new Scale("rating", "max", 5, 1));
        registry.register(new Scale("likert", "levels", 5, 1));
        registry.register(new Nps());
        registry.register(new MatrixSingle());
        registry.register(new Slider());
        registry.register(new MatrixMultiple());
        registry.register(new MultiBlank());
        registry.register(new Ranking());
        registry.register(new Note());
        registry.register(new Interview());
        return registry;
    }

    public void register(QuestionType type) {
        types.put(type.id(), type);
    }

    public Optional<QuestionType> find(String id) {
        return Optional.ofNullable(types.get(id));
    }

    private static List<Map<String, Object>> options(Map<String, Object> props, String key) {
        if (!(props.get(key) instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> option = (Map<String, Object>) map;
                result.add(option);
            }
        }
        return result;
    }

    private static Set<String> values(Map<String, Object> props, String key) {
        Set<String> values = new HashSet<>();
        options(props, key).forEach(option -> values.add(String.valueOf(option.get("value"))));
        return values;
    }

    private static void checkOptions(Map<String, Object> props, String key, String name, List<String> problems) {
        List<Map<String, Object>> options = options(props, key);
        if (options.isEmpty()) {
            problems.add(name + "不能为空");
            return;
        }
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> option : options) {
            String value = String.valueOf(option.get("value"));
            if (!seen.add(value)) {
                problems.add(name + "的值“" + value + "”重复了");
            }
        }
    }

    private static Map<String, Double> scoresOf(Map<String, Object> props, String key) {
        Map<String, Double> scores = new LinkedHashMap<>();
        for (Map<String, Object> option : options(props, key)) {
            if (!(option.get("score") instanceof Number score)) {
                return Map.of();
            }
            scores.put(String.valueOf(option.get("value")), score.doubleValue());
        }
        return scores;
    }

    /** 全部选项都带分值时，分值的范围。 */
    private static Optional<ExprRange.Interval> scoreRange(Map<String, Object> props, String key) {
        Map<String, Double> scores = scoresOf(props, key);
        if (scores.isEmpty()) {
            return Optional.empty();
        }
        double low = scores.values().stream().mapToDouble(Double::doubleValue).min().orElseThrow();
        double high = scores.values().stream().mapToDouble(Double::doubleValue).max().orElseThrow();
        return Optional.of(new ExprRange.Interval(low, high));
    }

    private static Integer integer(Map<String, Object> props, String key) {
        return props.get(key) instanceof Number number ? number.intValue() : null;
    }

    private static Double decimal(Map<String, Object> props, String key) {
        return props.get(key) instanceof Number number ? number.doubleValue() : null;
    }

    /** 选项答案可以是值本身，也可以是带补充文字的 {value, text}。 */
    private static Object optionValue(Object answer) {
        return answer instanceof Map<?, ?> map ? map.get("value") : answer;
    }

    private static String lengthProblem(String text, Map<String, Object> props) {
        Integer min = integer(props, "minLength");
        Integer max = integer(props, "maxLength");
        if (min != null && text.length() < min) {
            return "至少需要 " + min + " 个字";
        }
        return max != null && text.length() > max ? "最多只能写 " + max + " 个字" : null;
    }

    private record SingleChoice(String id) implements QuestionType {
        @Override
        public ExprType valueType(Map<String, Object> props) {
            return scoresOf(props, "choices").isEmpty() ? ExprType.STRING : ExprType.NUMBER;
        }

        @Override
        public Map<String, Double> scores(Map<String, Object> props) {
            return scoresOf(props, "choices");
        }

        @Override
        public Optional<ExprRange.Interval> valueRange(Map<String, Object> props) {
            return scoreRange(props, "choices");
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            List<String> problems = new ArrayList<>();
            checkOptions(props, "choices", "选项", problems);
            if (props.get("expected") != null && !values(props, "choices").contains(String.valueOf(props.get("expected")))) {
                problems.add("注意力题的正确答案不在选项里");
            }
            return problems;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.choiceSeconds(options(props, "choices").size());
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            Object value = optionValue(answer);
            return value instanceof String text && values(props, "choices").contains(text) ? null : "选择的选项不存在";
        }
    }

    private static final class MultipleChoice implements QuestionType {
        @Override
        public String id() {
            return "multiple_choice";
        }

        @Override
        public Shape shape() {
            return Shape.LIST;
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.listOf(ExprType.Kind.STRING);
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            List<String> problems = new ArrayList<>();
            checkOptions(props, "choices", "选项", problems);
            Integer min = integer(props, "minSelected");
            Integer max = integer(props, "maxSelected");
            if (min != null && max != null && min > max) {
                problems.add("最少选择数不能大于最多选择数");
            }
            if (max != null && max > options(props, "choices").size()) {
                problems.add("最多选择数超过了选项总数");
            }
            return problems;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.choiceSeconds(options(props, "choices").size());
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof List<?> selected)) {
                return "答案格式不正确";
            }
            Set<String> valid = values(props, "choices");
            Set<String> chosen = new HashSet<>();
            for (Object element : selected) {
                Object value = optionValue(element);
                if (!(value instanceof String text) || !valid.contains(text)) {
                    return "选择的选项不存在";
                }
                if (!chosen.add(text)) {
                    return "选项重复了";
                }
            }
            Integer min = integer(props, "minSelected");
            Integer max = integer(props, "maxSelected");
            if (min != null && chosen.size() < min) {
                return "至少选择 " + min + " 项";
            }
            if (max != null && chosen.size() > max) {
                return "最多选择 " + max + " 项";
            }
            boolean exclusive = options(props, "choices").stream()
                    .anyMatch(o -> Boolean.TRUE.equals(o.get("exclusive")) && chosen.contains(String.valueOf(o.get("value"))));
            return exclusive && chosen.size() > 1 ? "这个选项不能和其他选项同时选择" : null;
        }
    }

    private record Toggle(String id) implements QuestionType {
        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.BOOLEAN;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.choiceSeconds(2);
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            return answer instanceof Boolean ? null : "答案格式不正确";
        }
    }

    private record Text(String id, boolean multiline) implements QuestionType {
        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.STRING;
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            Integer min = integer(props, "minLength");
            Integer max = integer(props, "maxLength");
            if (min != null && max != null && min > max) {
                return List.of("最少字数不能大于最多字数");
            }
            Object format = props.get("format");
            if (format != null && !TEXT_FORMATS.containsKey(String.valueOf(format)) && !"id_card".equals(format)) {
                return List.of("不认识的文本格式：" + format);
            }
            return List.of();
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return multiline ? timing.longTextSeconds() : timing.shortTextSeconds();
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof String text)) {
                return "答案格式不正确";
            }
            Pattern format = TEXT_FORMATS.get(String.valueOf(props.get("format")));
            if (format != null && !format.matcher(text).matches()) {
                return "格式不正确";
            }
            return lengthProblem(text, props);
        }
    }

    private static final class NumberInput implements QuestionType {
        @Override
        public String id() {
            return "number";
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.NUMBER;
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            Double min = decimal(props, "min");
            Double max = decimal(props, "max");
            return min != null && max != null && min > max ? List.of("最小值不能大于最大值") : List.of();
        }

        /** 只有上下限都设了才有范围。 */
        @Override
        public Optional<ExprRange.Interval> valueRange(Map<String, Object> props) {
            Double min = decimal(props, "min");
            Double max = decimal(props, "max");
            return min != null && max != null && min <= max ? Optional.of(new ExprRange.Interval(min, max)) : Optional.empty();
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.otherSeconds();
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof Number number)) {
                return "请输入数字";
            }
            double value = number.doubleValue();
            Double min = decimal(props, "min");
            Double max = decimal(props, "max");
            if ((min != null && value < min) || (max != null && value > max)) {
                return "数值超出允许的范围";
            }
            Integer decimals = integer(props, "decimals");
            if (decimals != null) {
                double scaled = value * Math.pow(10, decimals);
                if (Math.abs(scaled - Math.rint(scaled)) > 1e-6) {
                    return "最多保留 " + decimals + " 位小数";
                }
            }
            return null;
        }
    }

    private static final class DateInput implements QuestionType {
        /** 正则只管形状，2026-02-30 这样不存在的日期要靠日历判断。 */
        private static boolean isRealDate(String text, String mode) {
            try {
                switch (mode) {
                    case "datetime" -> LocalDateTime.parse(text);
                    case "time" -> LocalTime.parse(text);
                    default -> LocalDate.parse(text);
                }
                return true;
            } catch (DateTimeParseException e) {
                return false;
            }
        }

        @Override
        public String id() {
            return "date";
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.STRING;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.otherSeconds();
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof String text)) {
                return "答案格式不正确";
            }
            String mode = String.valueOf(props.getOrDefault("mode", "date"));
            Pattern format = switch (mode) {
                case "datetime" -> DATE_TIME;
                case "time" -> TIME;
                default -> DATE;
            };
            if (!format.matcher(text).matches() || !isRealDate(text, mode)) {
                return "日期格式不正确";
            }
            Object min = props.get("min");
            Object max = props.get("max");
            if ((min instanceof String low && text.compareTo(low) < 0) || (max instanceof String high && text.compareTo(high) > 0)) {
                return "日期超出允许的范围";
            }
            return null;
        }
    }

    private record Scale(String id, String sizeKey, int defaultSize, int low) implements QuestionType {
        private int size(Map<String, Object> props) {
            Integer size = integer(props, sizeKey);
            return size == null ? defaultSize : size;
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.NUMBER;
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            int size = size(props);
            return size < 2 || size > 11 ? List.of("等级数应该在 2 到 11 之间") : List.of();
        }

        @Override
        public Optional<ExprRange.Interval> valueRange(Map<String, Object> props) {
            int size = size(props);
            return size < 1 ? Optional.empty() : Optional.of(new ExprRange.Interval(low, low + size - 1));
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.choiceSeconds(size(props));
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof Number number) || number.doubleValue() != Math.rint(number.doubleValue())) {
                return "答案格式不正确";
            }
            int value = number.intValue();
            return value < low || value >= low + size(props) ? "分值超出范围" : null;
        }
    }

    private static final class Nps implements QuestionType {
        @Override
        public String id() {
            return "nps";
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.NUMBER;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.choiceSeconds(11);
        }

        @Override
        public Optional<ExprRange.Interval> valueRange(Map<String, Object> props) {
            return Optional.of(new ExprRange.Interval(0, 10));
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            boolean valid = answer instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue())
                    && number.intValue() >= 0 && number.intValue() <= 10;
            return valid ? null : "分值应该在 0 到 10 之间";
        }
    }

    private static final class MatrixSingle implements QuestionType {
        @Override
        public String id() {
            return "matrix_single";
        }

        @Override
        public Shape shape() {
            return Shape.MAP;
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.MAP;
        }

        @Override
        public Map<String, ExprType> rows(Map<String, Object> props) {
            ExprType cell = scoresOf(props, "columns").isEmpty() ? ExprType.STRING : ExprType.NUMBER;
            Map<String, ExprType> rows = new LinkedHashMap<>();
            options(props, "rows").forEach(row -> rows.put(String.valueOf(row.get("value")), cell));
            return rows;
        }

        @Override
        public Map<String, Double> scores(Map<String, Object> props) {
            return scoresOf(props, "columns");
        }

        @Override
        public Optional<ExprRange.Interval> valueRange(Map<String, Object> props) {
            return scoreRange(props, "columns");
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            List<String> problems = new ArrayList<>();
            checkOptions(props, "rows", "矩阵的行", problems);
            checkOptions(props, "columns", "矩阵的列", problems);
            return problems;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return options(props, "rows").size() * timing.matrixRowSeconds();
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof Map<?, ?> cells)) {
                return "答案格式不正确";
            }
            Set<String> rows = values(props, "rows");
            Set<String> columns = values(props, "columns");
            for (Map.Entry<?, ?> cell : cells.entrySet()) {
                if (!rows.contains(String.valueOf(cell.getKey()))) {
                    return "矩阵的行不存在";
                }
                if (cell.getValue() != null && !columns.contains(String.valueOf(cell.getValue()))) {
                    return "选择的选项不存在";
                }
            }
            return null;
        }
    }

    /** QT-17 滑块：在 min～max 之间按 step 取一个数，缺省 0～100、步长 1。 */
    private static final class Slider implements QuestionType {
        @Override
        public String id() {
            return "slider";
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.NUMBER;
        }

        static double min(Map<String, Object> props) {
            Double value = decimal(props, "min");
            return value == null ? 0 : value;
        }

        static double max(Map<String, Object> props) {
            Double value = decimal(props, "max");
            return value == null ? 100 : value;
        }

        static double step(Map<String, Object> props) {
            Double value = decimal(props, "step");
            return value == null || value <= 0 ? 1 : value;
        }

        @Override
        public Optional<ExprRange.Interval> valueRange(Map<String, Object> props) {
            return min(props) < max(props) ? Optional.of(new ExprRange.Interval(min(props), max(props))) : Optional.empty();
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            List<String> problems = new ArrayList<>();
            if (min(props) >= max(props)) {
                problems.add("滑块的最小值要小于最大值");
            }
            Double step = decimal(props, "step");
            if (step != null && step <= 0) {
                problems.add("滑块的步长要大于 0");
            } else if (min(props) < max(props) && step(props) > max(props) - min(props)) {
                problems.add("滑块的步长不能超过取值范围");
            }
            return problems;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.choiceBaseSeconds() + 2;
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof Number number)) {
                return "请拖动滑块选择一个数";
            }
            double value = number.doubleValue();
            if (value < min(props) || value > max(props)) {
                return "数值超出滑块的范围";
            }
            double steps = (value - min(props)) / step(props);
            if (Math.abs(steps - Math.rint(steps)) > 1e-6) {
                return "数值不在滑块的刻度上";
            }
            return null;
        }
    }

    /** QT-15 矩阵多选：每一行可以选多列，答案是“行 → 选中的列”。 */
    private static final class MatrixMultiple implements QuestionType {
        @Override
        public String id() {
            return "matrix_multiple";
        }

        @Override
        public Shape shape() {
            return Shape.MAP;
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.MAP;
        }

        @Override
        public Map<String, ExprType> rows(Map<String, Object> props) {
            Map<String, ExprType> rows = new LinkedHashMap<>();
            options(props, "rows").forEach(row -> rows.put(String.valueOf(row.get("value")), ExprType.listOf(ExprType.Kind.STRING)));
            return rows;
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            List<String> problems = new ArrayList<>();
            checkOptions(props, "rows", "矩阵的行", problems);
            checkOptions(props, "columns", "矩阵的列", problems);
            return problems;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return options(props, "rows").size() * (timing.matrixRowSeconds() + 1);
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof Map<?, ?> cells)) {
                return "答案格式不正确";
            }
            Set<String> rows = values(props, "rows");
            Set<String> columns = values(props, "columns");
            for (Map.Entry<?, ?> cell : cells.entrySet()) {
                if (!rows.contains(String.valueOf(cell.getKey()))) {
                    return "矩阵的行不存在";
                }
                if (cell.getValue() == null) {
                    continue;
                }
                if (!(cell.getValue() instanceof List<?> picked)) {
                    return "答案格式不正确";
                }
                Set<String> seen = new HashSet<>();
                for (Object value : picked) {
                    if (!(value instanceof String text) || !columns.contains(text)) {
                        return "选择的选项不存在";
                    }
                    if (!seen.add(text)) {
                        return "选项重复了";
                    }
                }
            }
            return null;
        }
    }

    /** QT-16 多项填空：一题里有几个填空（props.rows），答案是“填空 → 文字”。 */
    private static final class MultiBlank implements QuestionType {
        @Override
        public String id() {
            return "multi_blank";
        }

        @Override
        public Shape shape() {
            return Shape.MAP;
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.MAP;
        }

        @Override
        public Map<String, ExprType> rows(Map<String, Object> props) {
            Map<String, ExprType> rows = new LinkedHashMap<>();
            options(props, "rows").forEach(row -> rows.put(String.valueOf(row.get("value")), ExprType.STRING));
            return rows;
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            List<String> problems = new ArrayList<>();
            checkOptions(props, "rows", "填空项", problems);
            return problems;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return options(props, "rows").size() * timing.otherSeconds();
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof Map<?, ?> cells)) {
                return "答案格式不正确";
            }
            Set<String> rows = values(props, "rows");
            for (Map.Entry<?, ?> cell : cells.entrySet()) {
                if (!rows.contains(String.valueOf(cell.getKey()))) {
                    return "填空项不存在";
                }
                if (cell.getValue() != null && !(cell.getValue() instanceof String)) {
                    return "填空的内容要是文字";
                }
                if (cell.getValue() instanceof String text && text.length() > 500) {
                    return "每个填空最多 500 字";
                }
            }
            return null;
        }
    }

    /**
     * QT-18 排序：把选项按偏好排出先后，答案是选项值的列表，第一个是第 1 名。
     * rankAll 为 true（缺省）时要排完全部选项；否则可以只排前几名，至少 minRanked 个。
     */
    private static final class Ranking implements QuestionType {
        @Override
        public String id() {
            return "ranking";
        }

        @Override
        public Shape shape() {
            return Shape.LIST;
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.listOf(ExprType.Kind.STRING);
        }

        static boolean rankAll(Map<String, Object> props) {
            return !Boolean.FALSE.equals(props.get("rankAll"));
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            List<String> problems = new ArrayList<>();
            checkOptions(props, "choices", "选项", problems);
            int count = options(props, "choices").size();
            if (count == 1) {
                problems.add("排序题至少要 2 个选项");
            }
            // 不要求排完时，“至少排几个”要是 1 到选项数之间的整数，否则填写者永远交不了（QT-18）。要求排完时不看它。
            Object min = props.get("minRanked");
            if (!rankAll(props) && min != null) {
                boolean integral = min instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue());
                if (!integral || ((Number) min).doubleValue() < 1) {
                    problems.add("“至少排几个”要是正整数");
                } else if (((Number) min).intValue() > count) {
                    problems.add("“至少排几个”是 " + ((Number) min).intValue() + "，但只有 " + count + " 个选项，填写者永远排不够");
                }
            }
            return problems;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.choiceSeconds(options(props, "choices").size()) * 2;
        }

        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            if (!(answer instanceof List<?> ranked)) {
                return "答案格式不正确";
            }
            Set<String> valid = values(props, "choices");
            Set<String> seen = new HashSet<>();
            for (Object value : ranked) {
                if (!(value instanceof String text) || !valid.contains(text)) {
                    return "排序里有不存在的选项";
                }
                if (!seen.add(text)) {
                    return "同一个选项排了两次";
                }
            }
            if (rankAll(props) && seen.size() != valid.size()) {
                return "请把全部 " + valid.size() + " 个选项排好顺序";
            }
            Integer min = rankAll(props) ? null : integer(props, "minRanked");
            if (min != null && seen.size() < min) {
                return "至少排出前 " + min + " 名";
            }
            return null;
        }
    }

    private static final class Note implements QuestionType {
        @Override
        public String id() {
            return "note";
        }

        @Override
        public boolean answerable() {
            return false;
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.ANY;
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return 0;
        }
    }

    private static final class Interview implements QuestionType {
        @Override
        public String id() {
            return "ai.interview";
        }

        @Override
        public ExprType valueType(Map<String, Object> props) {
            return ExprType.STRING;
        }

        @Override
        public List<String> checkProps(Map<String, Object> props) {
            return props.get("goal") instanceof String goal && !goal.isBlank() ? List.of() : List.of("AI 访谈题需要填写访谈目标");
        }

        @Override
        public double answerSeconds(Map<String, Object> props, TimingModel timing) {
            return timing.interviewSeconds();
        }

        /** 答案是 {text, turns} 或旧数据的纯字符串，规则见 InterviewAnswer（AI-11）。追问签名由填写端服务另外核对。 */
        @Override
        public String checkAnswer(Object answer, Map<String, Object> props) {
            return InterviewAnswer.check(answer, props);
        }

        @Override
        public boolean blankAnswer(Object answer) {
            return InterviewAnswer.blank(answer);
        }
    }
}
