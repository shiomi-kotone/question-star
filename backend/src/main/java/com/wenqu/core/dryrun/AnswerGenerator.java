package com.wenqu.core.dryrun;

import com.wenqu.core.expr.Evaluator;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 发布前空跑（CHK-18）给一道题生成一个模拟答案。答案要能通过服务端的题型校验（QuestionTypes.checkAnswer），
 * 跨题校验和显示逻辑由 DryRunner 用真实的解释器和校验器把关。
 *
 * <p>答案是均匀随机的，不代表真实分布；文字答案写明是模拟数据，手机号和邮箱用不存在的号码和 example.com。
 */
final class AnswerGenerator {

    /** 没有设置范围时数字题和日期题用的默认范围。 */
    static final double DEFAULT_NUMBER_SPAN = 100;
    static final LocalDate DEFAULT_FIRST_DAY = LocalDate.of(2000, 1, 1);
    static final LocalDate DEFAULT_LAST_DAY = LocalDate.of(2030, 12, 31);
    private static final String TEXT = "模拟回答";

    private final Random random;

    AnswerGenerator(Random random) {
        this.random = random;
    }

    /**
     * @param choiceConditions 编译产物里这道题的选项显示条件（选项值 → 表达式），没有时为空
     * @param scope 解释器当前的变量值，用来判断哪些选项可见
     * @param fixedLevel 连选同一项的模拟作答者固定选的位置（0～1 之间的比例），null 表示正常作答
     */
    Object answer(Item item, Map<String, Object> choiceConditions, Map<String, Object> scope, Double fixedLevel, int serial) {
        Map<String, Object> props = item.props();
        return switch (item.type()) {
            case "single_choice", "dropdown" -> single(visibleChoices(props, choiceConditions, scope));
            case "multiple_choice" -> multiple(visibleChoices(props, choiceConditions, scope), props);
            case "yes_no", "consent" -> random.nextBoolean();
            case "short_text", "multi_line_text" -> text(props, serial);
            case "number" -> number(props);
            case "date" -> date(props);
            case "likert" -> level(1, size(props, "levels", 5), fixedLevel);
            case "rating" -> level(1, size(props, "max", 5), fixedLevel);
            case "nps" -> level(0, 11, fixedLevel);
            case "matrix_single" -> matrix(props, fixedLevel);
            case "slider" -> slider(props, fixedLevel);
            case "matrix_multiple" -> matrixMultiple(props);
            case "multi_blank" -> blanks(props, serial);
            case "ranking" -> ranking(props);
            case "ai.interview" -> interview(serial);
            default -> null;
        };
    }

    /** 注意力题的正确答案或一个错误答案；没有错误选项时只能答对。 */
    Object attention(Item item, boolean correct) {
        String expected = String.valueOf(item.props().get("expected"));
        if (correct) {
            return expected;
        }
        List<String> wrong = new ArrayList<>();
        options(item.props(), "choices").forEach(choice -> {
            String value = String.valueOf(choice.get("value"));
            if (!value.equals(expected)) {
                wrong.add(value);
            }
        });
        return wrong.isEmpty() ? expected : wrong.get(random.nextInt(wrong.size()));
    }

    private List<Map<String, Object>> visibleChoices(Map<String, Object> props, Map<String, Object> conditions, Map<String, Object> scope) {
        List<Map<String, Object>> visible = new ArrayList<>();
        for (Map<String, Object> choice : options(props, "choices")) {
            Object condition = conditions.get(String.valueOf(choice.get("value")));
            if (condition == null || Evaluator.isTrue(Evaluator.evaluate(condition, scope))) {
                visible.add(choice);
            }
        }
        return visible;
    }

    private Object single(List<Map<String, Object>> choices) {
        if (choices.isEmpty()) {
            return null;
        }
        return choiceAnswer(choices.get(random.nextInt(choices.size())));
    }

    /** 选“其他”这类带填写框的选项时答案是 {value, text}。 */
    private static Object choiceAnswer(Map<String, Object> choice) {
        String value = String.valueOf(choice.get("value"));
        if (!Boolean.TRUE.equals(choice.get("allowText"))) {
            return value;
        }
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("value", value);
        answer.put("text", TEXT);
        return answer;
    }

    /** 选择数在最少和最多之间；互斥选项（如“都没有”）有一定机会单独被选。 */
    private Object multiple(List<Map<String, Object>> choices, Map<String, Object> props) {
        if (choices.isEmpty()) {
            return null;
        }
        List<Map<String, Object>> exclusive = choices.stream().filter(choice -> Boolean.TRUE.equals(choice.get("exclusive"))).toList();
        List<Map<String, Object>> normal = new ArrayList<>(choices.stream().filter(choice -> !Boolean.TRUE.equals(choice.get("exclusive"))).toList());
        int min = Math.max(1, size(props, "minSelected", 1));
        int max = Math.min(normal.size(), size(props, "maxSelected", normal.size()));
        boolean pickExclusive = !exclusive.isEmpty() && min <= 1 && (normal.isEmpty() || max < min || random.nextDouble() < 0.1);
        if (pickExclusive) {
            return List.of(choiceAnswer(exclusive.get(random.nextInt(exclusive.size()))));
        }
        if (normal.isEmpty() || max < min) {
            return null;
        }
        Collections.shuffle(normal, random);
        int count = min + random.nextInt(max - min + 1);
        List<Object> answer = new ArrayList<>();
        normal.subList(0, count).forEach(choice -> answer.add(choiceAnswer(choice)));
        return answer;
    }

    /** 文字满足格式和字数要求。手机号以 100 开头（不存在的号段），邮箱用 example.com（保留域名）。 */
    private static String text(Map<String, Object> props, int serial) {
        String format = String.valueOf(props.get("format"));
        String text = switch (format) {
            case "phone" -> "100" + String.format("%08d", serial % 100_000_000);
            case "email" -> "dryrun" + serial + "@example.com";
            case "number" -> String.valueOf(serial);
            default -> TEXT + serial;
        };
        Integer min = props.get("minLength") instanceof Number number ? number.intValue() : null;
        Integer max = props.get("maxLength") instanceof Number number ? number.intValue() : null;
        StringBuilder padded = new StringBuilder(text);
        while (min != null && padded.length() < min) {
            padded.append("。").append(TEXT);
        }
        String result = padded.toString();
        return max != null && result.length() > max ? result.substring(0, Math.max(min == null ? 0 : min, max)) : result;
    }

    private Object number(Map<String, Object> props) {
        Double min = props.get("min") instanceof Number number ? number.doubleValue() : null;
        Double max = props.get("max") instanceof Number number ? number.doubleValue() : null;
        double low = min != null ? min : max != null ? max - DEFAULT_NUMBER_SPAN : 0;
        double high = max != null ? max : low + DEFAULT_NUMBER_SPAN;
        int decimals = props.get("decimals") instanceof Number number ? Math.max(0, number.intValue()) : 0;
        double raw = low + random.nextDouble() * (high - low);
        // 取整后可能越界（比如 low 是 0.35、只允许整数），夹回范围内能表示的值。
        BigDecimal value = BigDecimal.valueOf(raw).setScale(decimals, RoundingMode.HALF_UP);
        BigDecimal floor = BigDecimal.valueOf(low).setScale(decimals, RoundingMode.CEILING);
        BigDecimal ceiling = BigDecimal.valueOf(high).setScale(decimals, RoundingMode.FLOOR);
        if (value.compareTo(floor) < 0) {
            value = floor;
        }
        if (value.compareTo(ceiling) > 0) {
            value = ceiling;
        }
        return decimals == 0 ? (Object) value.longValue() : (Object) value.doubleValue();
    }

    /** 日期按设置的范围，没有范围时用 2000～2030 年；时间取整分钟。 */
    private Object date(Map<String, Object> props) {
        String mode = String.valueOf(props.getOrDefault("mode", "date"));
        String min = props.get("min") instanceof String text ? text : null;
        String max = props.get("max") instanceof String text ? text : null;
        return switch (mode) {
            case "time" -> {
                int low = minutes(min, 0);
                int high = minutes(max, 24 * 60 - 1);
                int value = high < low ? low : low + random.nextInt(high - low + 1);
                yield String.format("%02d:%02d", value / 60, value % 60);
            }
            case "datetime" -> {
                LocalDate day = day(prefix(min), prefix(max));
                String text = day + "T" + String.format("%02d:%02d", random.nextInt(24), random.nextInt(60));
                // 只有日期部分不足以保证落在范围内，越界时用边界本身。
                if (min != null && text.compareTo(min) < 0) {
                    text = min.substring(0, Math.min(16, min.length()));
                }
                if (max != null && text.compareTo(max) > 0) {
                    text = max.substring(0, Math.min(16, max.length()));
                }
                yield text;
            }
            default -> day(min, max).toString();
        };
    }

    private LocalDate day(String min, String max) {
        LocalDate first = parse(min, DEFAULT_FIRST_DAY);
        LocalDate last = parse(max, DEFAULT_LAST_DAY);
        if (min == null && last.isBefore(first)) {
            first = last.minusYears(30);
        }
        if (max == null && last.isBefore(first)) {
            last = first.plusYears(30);
        }
        long span = ChronoUnit.DAYS.between(first, last);
        return span <= 0 ? first : first.plusDays((long) (random.nextDouble() * (span + 1)));
    }

    private static LocalDate parse(String text, LocalDate fallback) {
        try {
            return text == null ? fallback : LocalDate.parse(text);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static String prefix(String datetime) {
        return datetime == null || datetime.length() < 10 ? null : datetime.substring(0, 10);
    }

    private static int minutes(String time, int fallback) {
        if (time == null || time.length() < 5) {
            return fallback;
        }
        try {
            return Integer.parseInt(time.substring(0, 2)) * 60 + Integer.parseInt(time.substring(3, 5));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** count 个等级里选一个，固定位置的按比例取同一档。 */
    private int level(int low, int count, Double fixedLevel) {
        int index = fixedLevel == null ? random.nextInt(count) : Math.min(count - 1, (int) (fixedLevel * count));
        return low + index;
    }

    private Object matrix(Map<String, Object> props, Double fixedLevel) {
        List<Map<String, Object>> columns = options(props, "columns");
        if (columns.isEmpty()) {
            return null;
        }
        Map<String, Object> cells = new LinkedHashMap<>();
        for (Map<String, Object> row : options(props, "rows")) {
            int index = fixedLevel == null ? random.nextInt(columns.size()) : Math.min(columns.size() - 1, (int) (fixedLevel * columns.size()));
            cells.put(String.valueOf(row.get("value")), String.valueOf(columns.get(index).get("value")));
        }
        return cells.isEmpty() ? null : cells;
    }

    /** 滑块：按刻度取值；连选模拟者固定在同一个比例位置。 */
    private Object slider(Map<String, Object> props, Double fixedLevel) {
        double min = props.get("min") instanceof Number number ? number.doubleValue() : 0;
        double max = props.get("max") instanceof Number number ? number.doubleValue() : 100;
        double step = props.get("step") instanceof Number number && number.doubleValue() > 0 ? number.doubleValue() : 1;
        int steps = (int) Math.floor((max - min) / step + 1e-9);
        if (steps < 0) {
            return null;
        }
        int pick = fixedLevel == null ? random.nextInt(steps + 1) : (int) Math.round(fixedLevel * steps);
        double value = min + pick * step;
        return value == Math.rint(value) ? (Object) (long) value : (Object) value;
    }

    /** 矩阵多选：每行随机选 1 到全部列。 */
    private Object matrixMultiple(Map<String, Object> props) {
        List<Map<String, Object>> columns = options(props, "columns");
        if (columns.isEmpty()) {
            return null;
        }
        Map<String, Object> cells = new LinkedHashMap<>();
        for (Map<String, Object> row : options(props, "rows")) {
            List<String> picked = new ArrayList<>();
            for (Map<String, Object> column : columns) {
                if (random.nextDouble() < 0.4) {
                    picked.add(String.valueOf(column.get("value")));
                }
            }
            if (picked.isEmpty()) {
                picked.add(String.valueOf(columns.get(random.nextInt(columns.size())).get("value")));
            }
            cells.put(String.valueOf(row.get("value")), picked);
        }
        return cells.isEmpty() ? null : cells;
    }

    private static Object blanks(Map<String, Object> props, int serial) {
        Map<String, Object> cells = new LinkedHashMap<>();
        for (Map<String, Object> row : options(props, "rows")) {
            cells.put(String.valueOf(row.get("value")), TEXT + serial);
        }
        return cells.isEmpty() ? null : cells;
    }

    /** 排序：全部选项随机排一遍。 */
    private Object ranking(Map<String, Object> props) {
        List<String> values = new ArrayList<>();
        options(props, "choices").forEach(choice -> values.add(String.valueOf(choice.get("value"))));
        java.util.Collections.shuffle(values, random);
        return values.isEmpty() ? null : values;
    }

    /** 访谈题只写回答，不模拟追问：追问要调用模型，空跑不花钱也不依赖网络。 */
    private static Object interview(int serial) {
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("text", TEXT + serial);
        answer.put("turns", List.of());
        return answer;
    }

    private static int size(Map<String, Object> props, String key, int fallback) {
        return props.get(key) instanceof Number number ? number.intValue() : fallback;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> options(Map<String, Object> props, String key) {
        List<Map<String, Object>> options = new ArrayList<>();
        if (props.get(key) instanceof List<?> list) {
            list.forEach(element -> {
                if (element instanceof Map<?, ?> map) {
                    options.add((Map<String, Object>) map);
                }
            });
        }
        return options;
    }
}
