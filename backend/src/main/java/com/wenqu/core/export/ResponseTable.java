package com.wenqu.core.export;

import com.wenqu.core.ai.InterviewAnswer;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.scale.ScaleScorer;
import com.wenqu.core.scale.ScaleScorer.ScoreResult;
import com.wenqu.core.scale.ScaleUsageAnalyzer;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 导出用的答卷表（RPT-01）：一份答卷一行，列名用变量名，题干放在 {@link Column#title()}。
 *
 * <pre>
 * 固定列      答卷编号、状态、开始时间、提交时间、用时（秒）、投放链接
 * 隐藏字段    每个声明的隐藏字段一列
 * 计算变量    计算变量、流程里的赋值、随机分组的保存变量，各一列
 * 题目        每道可作答的题一列；多选用 ; 连接；矩阵每行一列“变量名.行值”；
 *             有“其他（请注明）”选项的题另加一列“变量名_其他”；AI 访谈题另加一列“变量名_追问”
 * 量表得分    问卷用到的量表，每个分数一列“量表缩写.分数编号”
 * 质量标记    最后一列
 * </pre>
 *
 * 单元格是 String、Long、Double、LocalDateTime 或 null（缺失）。原始值模式输出选项值和数字，
 * 标签模式输出选项文字和“是/否”这类显示文字；数字题、量表题的数值两种模式相同。
 */
public final class ResponseTable {

    /** 多选题、质量标记连接多个值用的分隔符。 */
    public static final String SEPARATOR = ";";

    private static final Map<String, String> STATE_LABELS = Map.of(
            "submitted", "已提交",
            "flagged", "可疑",
            "invalid", "无效",
            "in_progress", "进行中",
            "abandoned", "放弃",
            "withdrawn", "已撤回");

    private static final ScaleScorer SCORER = new ScaleScorer();
    private static final Pattern NUMERIC = Pattern.compile("^-?(0|[1-9]\\d{0,14})(\\.\\d{1,10})?$");

    /** 一份答卷。answers、computed、hidden 是数据库里存的原样，flags 是质量标记 {code, message}。 */
    public record Response(
            long id,
            String state,
            LocalDateTime startedAt,
            LocalDateTime submittedAt,
            Long durationMs,
            String distribution,
            Map<String, Object> answers,
            Map<String, Object> computed,
            Map<String, Object> hidden,
            List<Flag> flags,
            Integer version) {

        /** 不记版本号的答卷（单个版本的导出、空跑）。 */
        public Response(long id, String state, LocalDateTime startedAt, LocalDateTime submittedAt, Long durationMs, String distribution,
                        Map<String, Object> answers, Map<String, Object> computed, Map<String, Object> hidden, List<Flag> flags) {
            this(id, state, startedAt, submittedAt, durationMs, distribution, answers, computed, hidden, flags, null);
        }
    }

    public record Flag(String code, String message) {}

    /**
     * 一列。name 是列名（变量名），title 是题干或说明，values 是“值 = 文字”的取值说明，没有时为空串。
     * 三者一起构成 Excel 的“变量说明”工作表。
     */
    /**
     * values 是给人看的列说明（“值=文字；值=文字”）；labels 是结构化的取值标签，SPSS 语法用它（RPT-02），
     * 选项文字里有全角分号也不会被切开。没有取值标签的列 labels 为空。
     */
    public record Column(String name, String title, String values, Map<String, String> labels) {
        public Column(String name, String title, String values) {
            this(name, title, values, Map.of());
        }

        public Column {
            labels = labels == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(labels));
        }
    }

    public record Table(List<Column> columns, List<List<Object>> rows) {}

    /** 列怎样从一份答卷取值。 */
    private interface Cell {
        Object of(Response response, boolean labels);
    }

    private record Spec(Column column, Cell cell) {}

    private ResponseTable() {
    }

    public static Table build(SurveyDefinition survey, List<ScaleDefinition> scales, List<Response> responses, boolean labels) {
        QuestionTypes types = QuestionTypes.builtIn();
        List<Spec> specs = new ArrayList<>();
        fixedColumns(specs, responses.stream().map(Response::version).filter(java.util.Objects::nonNull).distinct().count() > 1);
        for (SurveyDefinition.HiddenField field : survey.hiddenFields()) {
            String name = field.name();
            specs.add(new Spec(new Column(name, "隐藏字段", ""), (response, asLabels) -> scalar(response.hidden().get(name))));
        }
        computedColumns(survey, specs);
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                boolean answerable = types.find(item.type()).map(QuestionType::answerable).orElse(true);
                if (answerable && item.code() != null) {
                    itemColumns(item, specs);
                }
            }
        }
        for (ScaleDefinition scale : scales) {
            scaleColumns(survey, scale, specs);
        }
        specs.add(new Spec(new Column("质量标记", "可疑原因，原始值模式是规则编号", ""), ResponseTable::flags));

        List<Column> columns = specs.stream().map(Spec::column).toList();
        List<List<Object>> rows = new ArrayList<>();
        for (Response response : responses) {
            List<Object> row = new ArrayList<>(specs.size());
            for (Spec spec : specs) {
                row.add(spec.cell().of(response, labels));
            }
            rows.add(row);
        }
        return new Table(columns, rows);
    }

    private static void fixedColumns(List<Spec> specs, boolean multipleVersions) {
        specs.add(new Spec(new Column("答卷编号", "系统生成的答卷编号", ""), (response, labels) -> response.id()));
        if (multipleVersions) {
            // 合并了几个版本的答卷时（MGT-10）加一列版本号，方便按版本拆开核对。
            specs.add(new Spec(new Column("版本", "这份答卷填写时的发布版本；合并导出的版本之间没有破坏性改动，旧版本没有的题为空", ""),
                    (response, labels) -> response.version()));
        }
        specs.add(new Spec(new Column("状态", "答卷状态", "submitted=已提交；flagged=可疑；invalid=无效；in_progress=进行中",
                labels("submitted", "已提交", "flagged", "可疑", "invalid", "无效", "in_progress", "进行中")),
                (response, labels) -> labels ? STATE_LABELS.getOrDefault(response.state(), response.state()) : response.state()));
        specs.add(new Spec(new Column("开始时间", "开始填写的时间", ""), (response, labels) -> response.startedAt()));
        specs.add(new Spec(new Column("提交时间", "提交的时间，没有提交时为空", ""), (response, labels) -> response.submittedAt()));
        specs.add(new Spec(new Column("用时（秒）", "从开始到提交的用时，四舍五入到秒", ""),
                (response, labels) -> response.durationMs() == null ? null : Math.round(response.durationMs() / 1000.0)));
        specs.add(new Spec(new Column("投放链接", "答卷来自哪个投放链接", ""), (response, labels) -> response.distribution()));
    }

    /** 计算变量、流程赋值和随机分组都存在 computed 里，按声明顺序各占一列。 */
    private static void computedColumns(SurveyDefinition survey, List<Spec> specs) {
        Map<String, Map<String, String>> armLabels = new LinkedHashMap<>();
        Set<String> names = new LinkedHashSet<>();
        Map<String, String> titles = new LinkedHashMap<>();
        for (SurveyDefinition.Variable variable : survey.variables()) {
            names.add(variable.name());
            titles.putIfAbsent(variable.name(), "计算变量");
        }
        collectFlow(survey.flow(), names, titles, armLabels);
        for (String name : names) {
            Map<String, String> arms = armLabels.getOrDefault(name, Map.of());
            specs.add(new Spec(new Column(name, titles.get(name), describe(arms), arms), (response, labels) -> {
                Object value = response.computed().get(name);
                if (labels && value != null && arms.containsKey(String.valueOf(value))) {
                    return arms.get(String.valueOf(value));
                }
                return scalar(value);
            }));
        }
    }

    private static void collectFlow(List<SurveyDefinition.FlowNode> flow, Set<String> names, Map<String, String> titles,
            Map<String, Map<String, String>> armLabels) {
        if (flow == null) {
            return;
        }
        for (SurveyDefinition.FlowNode node : flow) {
            switch (node) {
                case SurveyDefinition.FlowSet set -> {
                    names.add(set.name());
                    titles.putIfAbsent(set.name(), "流程赋值");
                }
                case SurveyDefinition.FlowRandomizer randomizer -> {
                    if (randomizer.saveAs() != null) {
                        names.add(randomizer.saveAs());
                        titles.putIfAbsent(randomizer.saveAs(), randomizer.isAssign() ? "随机分组" : "随机顺序，用逗号连接");
                        if (randomizer.isAssign()) {
                            Map<String, String> arms = armLabels.computeIfAbsent(randomizer.saveAs(), key -> new LinkedHashMap<>());
                            for (SurveyDefinition.Arm arm : randomizer.arms()) {
                                arms.put(arm.value(), arm.label() == null ? arm.value() : arm.label());
                            }
                        }
                    }
                    for (SurveyDefinition.Arm arm : randomizer.arms()) {
                        collectFlow(arm.flow(), names, titles, armLabels);
                    }
                }
                case SurveyDefinition.FlowBranch branch -> {
                    collectFlow(branch.then(), names, titles, armLabels);
                    collectFlow(branch.otherwise(), names, titles, armLabels);
                }
                default -> {
                }
            }
        }
    }

    private static void itemColumns(Item item, List<Spec> specs) {
        String code = item.code();
        switch (item.type()) {
            case "matrix_single" -> {
                Map<String, String> columns = options(item.props().get("columns"));
                for (Map.Entry<String, String> row : options(item.props().get("rows")).entrySet()) {
                    String rowValue = row.getKey();
                    specs.add(new Spec(new Column(code + "." + rowValue, item.title() + " - " + row.getValue(), describe(columns), columns), (response, labels) -> {
                        if (!(response.answers().get(code) instanceof Map<?, ?> cells) || cells.get(rowValue) == null) {
                            return null;
                        }
                        Object cell = cells.get(rowValue);
                        return labels ? columns.getOrDefault(String.valueOf(cell), String.valueOf(cell)) : optionScalar(cell);
                    }));
                }
            }
            case "matrix_multiple" -> {
                // QT-15：每一行一列，选中的列用分隔符连起来，同多选题
                Map<String, String> columns = options(item.props().get("columns"));
                for (Map.Entry<String, String> row : options(item.props().get("rows")).entrySet()) {
                    String rowValue = row.getKey();
                    specs.add(new Spec(new Column(code + "." + rowValue, item.title() + " - " + row.getValue(), describe(columns), columns), (response, labels) -> {
                        if (!(response.answers().get(code) instanceof Map<?, ?> cells) || !(cells.get(rowValue) instanceof Collection<?> picked) || picked.isEmpty()) {
                            return null;
                        }
                        List<String> parts = new ArrayList<>();
                        for (Object value : picked) {
                            parts.add(labels ? columns.getOrDefault(String.valueOf(value), String.valueOf(value)) : String.valueOf(value));
                        }
                        return String.join(SEPARATOR, parts);
                    }));
                }
            }
            case "multi_blank" -> {
                // QT-16：每一空一列
                for (Map.Entry<String, String> blank : options(item.props().get("rows")).entrySet()) {
                    String blankValue = blank.getKey();
                    specs.add(new Spec(new Column(code + "." + blankValue, item.title() + " - " + blank.getValue(), ""), (response, labels) ->
                            response.answers().get(code) instanceof Map<?, ?> cells && cells.get(blankValue) instanceof String text && !text.isBlank() ? text : null));
                }
            }
            case "ranking" -> {
                // QT-18：每个选项一列，值是它的名次（1 是第一名），没排的为空
                for (Map.Entry<String, String> choice : options(item.props().get("choices")).entrySet()) {
                    String choiceValue = choice.getKey();
                    specs.add(new Spec(new Column(code + "." + choiceValue, item.title() + " - " + choice.getValue() + "（名次）", "1 是第一名"), (response, labels) -> {
                        if (!(response.answers().get(code) instanceof List<?> ranked)) {
                            return null;
                        }
                        int index = ranked.stream().map(String::valueOf).toList().indexOf(choiceValue);
                        return index < 0 ? null : index + 1;
                    }));
                }
            }
            case "multiple_choice" -> {
                Map<String, String> choices = options(item.props().get("choices"));
                specs.add(new Spec(new Column(code, item.title(), describe(choices), choices), (response, labels) -> {
                    if (!(response.answers().get(code) instanceof Collection<?> selected)) {
                        return null;
                    }
                    List<String> parts = new ArrayList<>();
                    for (Object element : selected) {
                        String value = String.valueOf(optionValue(element));
                        parts.add(labels ? choices.getOrDefault(value, value) : value);
                    }
                    return String.join(SEPARATOR, parts);
                }));
                otherColumn(item, specs);
            }
            case "single_choice", "dropdown" -> {
                Map<String, String> choices = options(item.props().get("choices"));
                specs.add(new Spec(new Column(code, item.title(), describe(choices), choices), (response, labels) -> {
                    Object value = optionValue(response.answers().get(code));
                    if (value == null) {
                        return null;
                    }
                    return labels ? choices.getOrDefault(String.valueOf(value), String.valueOf(value)) : optionScalar(value);
                }));
                otherColumn(item, specs);
            }
            case "yes_no", "consent" -> {
                boolean consent = "consent".equals(item.type());
                String yes = text(item, consent ? "agreeLabel" : "yesLabel", consent ? "同意" : "是");
                String no = text(item, consent ? "declineLabel" : "noLabel", consent ? "不同意" : "否");
                specs.add(new Spec(new Column(code, item.title(), "true=" + yes + "；false=" + no, labels("true", yes, "false", no)), (response, labels) -> {
                    Object value = response.answers().get(code);
                    if (!(value instanceof Boolean flag)) {
                        return scalar(value);
                    }
                    return labels ? (flag ? yes : no) : String.valueOf(flag);
                }));
            }
            case "ai.interview" -> {
                specs.add(new Spec(new Column(code, item.title(), ""), (response, labels) -> interview(response.answers().get(code))));
                specs.add(new Spec(new Column(code + "_追问", item.title() + "（AI 追问和回复，每轮“问：…”“答：…”各一行）", ""),
                        (response, labels) -> InterviewAnswer.transcript(response.answers().get(code))));
            }
            default -> specs.add(new Spec(new Column(code, item.title(), ""), (response, labels) -> scalar(response.answers().get(code))));
        }
    }

    /** 选项里有“其他（请注明）”时，填写的文字单独一列，两种模式相同。 */
    private static void otherColumn(Item item, List<Spec> specs) {
        if (!(item.props().get("choices") instanceof List<?> list) || list.stream().noneMatch(o -> o instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("allowText")))) {
            return;
        }
        String code = item.code();
        specs.add(new Spec(new Column(code + "_其他", item.title() + "（选项补充的文字）", ""), (response, labels) -> {
            Object answer = response.answers().get(code);
            List<String> texts = new ArrayList<>();
            if (answer instanceof Collection<?> selected) {
                selected.forEach(element -> addText(element, texts));
            } else {
                addText(answer, texts);
            }
            return texts.isEmpty() ? null : String.join(SEPARATOR, texts);
        }));
    }

    private static void addText(Object element, List<String> texts) {
        if (element instanceof Map<?, ?> map && map.get("text") instanceof String text && !text.isBlank()) {
            texts.add(text);
        }
    }

    private static void scaleColumns(SurveyDefinition survey, ScaleDefinition scale, List<Spec> specs) {
        String prefix = scale.abbreviation() != null && !scale.abbreviation().isBlank() ? scale.abbreviation() : scale.id();
        String scaleName = localized(scale.name(), scale.id());
        Map<Long, List<ScoreResult>> cache = new LinkedHashMap<>();
        List<ScaleDefinition.Score> scores = scale.scoresOrEmpty();
        for (int i = 0; i < scores.size(); i++) {
            ScaleDefinition.Score score = scores.get(i);
            int index = i;
            specs.add(new Spec(new Column(prefix + "." + score.id(), scaleName + " - " + localized(score.label(), score.id()), "量表得分，按量表的计分规则算出"),
                    (response, labels) -> {
                        List<ScoreResult> results = cache.computeIfAbsent(response.id(), id -> {
                            Map<String, Integer> answers = ScaleUsageAnalyzer.scaleAnswers(survey, scale, response.answers());
                            return answers.isEmpty() ? List.of() : SCORER.score(scale, answers);
                        });
                        return results.isEmpty() ? null : results.get(index).value();
                    }));
        }
    }

    private static Object flags(Response response, boolean labels) {
        if (response.flags().isEmpty()) {
            return null;
        }
        return String.join(SEPARATOR, response.flags().stream().map(flag -> labels ? flag.message() : flag.code()).toList());
    }

    /** 访谈题的回答正文（AI-11）；旧数据是纯字符串。格式认不出时写原样，数据不会丢。 */
    private static Object interview(Object answer) {
        if (answer == null) {
            return null;
        }
        String text = InterviewAnswer.text(answer);
        if (text != null) {
            return text.isEmpty() ? null : text;
        }
        return answer instanceof Map<?, ?> map ? String.valueOf(map) : scalar(answer);
    }

    /** 选项答案可能是值本身，也可能是带补充文字的 {value, text}。 */
    private static Object optionValue(Object answer) {
        return answer instanceof Map<?, ?> map ? map.get("value") : answer;
    }

    /** 整数统一成 Long，小数是 Double，布尔写成 true/false，其余转成文字。 */
    static Object scalar(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            double d = number.doubleValue();
            if (number instanceof Long || number instanceof Integer || number instanceof Short || number instanceof Byte
                    || (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15)) {
                return number.longValue();
            }
            return d;
        }
        if (value instanceof String text) {
            return text;
        }
        return String.valueOf(value);
    }

    /** 选项值像 "1"、"2" 这样是规整的数字时按数字输出，统计软件读进去就是数值；"01" 这类保留文字。 */
    static Object optionScalar(Object value) {
        if (value instanceof String text && NUMERIC.matcher(text).matches()) {
            return text.contains(".") ? (Object) Double.parseDouble(text) : (Object) Long.parseLong(text);
        }
        return scalar(value);
    }

    private static Map<String, String> options(Object source) {
        Map<String, String> options = new LinkedHashMap<>();
        if (source instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof Map<?, ?> option) {
                    String value = String.valueOf(option.get("value"));
                    options.put(value, option.get("label") == null ? value : String.valueOf(option.get("label")));
                }
            }
        }
        return options;
    }

    private static Map<String, String> labels(String... pairs) {
        Map<String, String> labels = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            labels.put(pairs[i], pairs[i + 1]);
        }
        return labels;
    }

    private static String describe(Map<String, String> options) {
        List<String> parts = new ArrayList<>();
        options.forEach((value, label) -> parts.add(value + "=" + label));
        return String.join("；", parts);
    }

    private static String text(Item item, String key, String fallback) {
        return item.props().get(key) instanceof String value ? value : fallback;
    }

    private static String localized(Map<String, String> text, String fallback) {
        if (text == null || text.isEmpty()) {
            return fallback;
        }
        return text.getOrDefault("zh", text.getOrDefault("zh-CN", text.values().iterator().next()));
    }
}
