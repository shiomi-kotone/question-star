package com.wenqu.core.result;

import com.wenqu.core.expr.Expr;
import com.wenqu.core.expr.ExprParser;
import com.wenqu.core.expr.ExprRange;
import com.wenqu.core.expr.ExprSyntaxException;
import com.wenqu.core.runtime.SurveyWalker;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.scale.ScaleScorer;
import com.wenqu.core.scale.ScaleScorer.ScoreResult;
import com.wenqu.core.scale.ScaleUsageAnalyzer;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyDefinition.ResultSettings;
import com.wenqu.core.survey.SurveyDefinition.Variable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 结果页（PKG-06、PKG-13）：提交后给填写者看的分数。每个数字都能追溯到这份答卷：
 * 计算变量列出表达式和其中每个引用取到的值，量表分数列出每道题的选项、计分和是否反向。
 *
 * <p>守的规则（docs/量表格式.md 第七节）：临床量表、不允许反馈的量表不展示；降级为参照框架的量表不能再叫原量表的名字，也不展示；
 * 没有常模时不给百分位，只和量表中点比较。只读答卷和发布快照，不访问数据库，同样的输入得到同样的结果。
 */
public final class ResultBuilder {

    public static final String NOTE_REFERENCE = "这些分数只根据你这次的回答算出，只供参考，不是诊断。";
    public static final String NOTE_NO_NORM = "没有常模数据的分数只和量表中点比较，不和其他人比较。";

    private final ScaleScorer scorer = new ScaleScorer();

    /** 问卷用到的一份量表，intact 为假表示题目改动过、已降级为参照框架（SCL-06）。 */
    public record ScaleRef(String scaleId, String version, boolean intact) {}

    /**
     * @param answers  保存下来的答案（题目编号 → 原始答案）
     * @param computed 服务端重放算出的计算变量
     * @param symbols  发布快照编译产物里的 symbols，用来把原始答案换成表达式里的值（选项换算成分值等）
     * @param ranges   编译报告里推出的变量范围
     */
    public record Input(
            SurveyDefinition survey,
            Map<String, Object> answers,
            Map<String, Object> computed,
            Map<String, Object> symbols,
            Map<String, ExprRange.Interval> ranges,
            List<ScaleRef> scales,
            ScaleCatalog catalog) {}

    public record Result(List<Score> scores, List<ScaleResult> scales, List<String> notes) {
        /** 不叫 isEmpty：序列化时会被当成一个字段。 */
        public boolean nothingToShow() {
            return scores.isEmpty() && scales.isEmpty();
        }
    }

    /** 一个计算变量。value 为空表示有题没答、算不出来；min、max 为空表示推不出范围。 */
    public record Score(String name, String label, Double value, Double min, Double max, String expr, List<Term> terms) {}

    /** 表达式里的一个引用和它取到的值。 */
    public record Term(String name, String label, Object value) {}

    public record ScaleResult(String scaleId, String name, String abbreviation, List<ScaleScore> scores) {}

    /** percentile 只在量表带常模时有值，population 是常模的人群。 */
    public record ScaleScore(String id, String label, String status, Double value, double min, double max, double midpoint,
                             String relativeToMidpoint, Double percentile, String population, int answered, int total, List<ScaleItem> items) {}

    /** 量表里的一道题：选了哪一项、计几分、是否反向计分。没答的题 answer 为空。 */
    public record ScaleItem(String code, String title, Integer answer, String answerLabel, Double score, boolean reverse) {}

    public Result build(Input input) {
        ResultSettings settings = input.survey().settings().result();
        if (settings == null) {
            return new Result(List.of(), List.of(), List.of());
        }
        List<Score> scores = new ArrayList<>();
        for (String name : settings.variables()) {
            variable(input.survey(), name).ifPresent(variable -> scores.add(score(input, variable)));
        }
        List<ScaleResult> scales = settings.scales() ? scales(input) : List.of();
        List<String> notes = new ArrayList<>();
        if (!scores.isEmpty() || !scales.isEmpty()) {
            notes.add(NOTE_REFERENCE);
        }
        boolean withoutNorm = scales.stream().flatMap(scale -> scale.scores().stream())
                .anyMatch(score -> score.value() != null && score.percentile() == null);
        if (withoutNorm) {
            notes.add(NOTE_NO_NORM);
        }
        return new Result(List.copyOf(scores), List.copyOf(scales), List.copyOf(notes));
    }

    private static Optional<Variable> variable(SurveyDefinition survey, String name) {
        return survey.variables().stream().filter(variable -> variable.name().equals(name) && "number".equals(variable.type())).findFirst();
    }

    private Score score(Input input, Variable variable) {
        Object raw = input.computed().get(variable.name());
        Double value = raw instanceof Number number ? number.doubleValue() : null;
        ExprRange.Interval range = input.ranges().get(variable.name());
        String label = variable.label() == null || variable.label().isBlank() ? variable.name() : variable.label();
        return new Score(variable.name(), label, value, range == null ? null : range.min(), range == null ? null : range.max(),
                variable.expr(), terms(input, variable.expr()));
    }

    /** 表达式里出现的引用，按出现顺序、去重。 */
    private static List<Term> terms(Input input, String source) {
        Expr expression;
        try {
            expression = ExprParser.parse(source);
        } catch (ExprSyntaxException e) {
            return List.of();
        }
        Map<String, Term> terms = new LinkedHashMap<>();
        collect(expression, input, terms);
        return List.copyOf(terms.values());
    }

    private static void collect(Expr expression, Input input, Map<String, Term> terms) {
        switch (expression) {
            case Expr.Var variable -> {
                String key = variable.path() == null ? variable.name() : variable.name() + "." + variable.path();
                terms.computeIfAbsent(key, ignored -> term(input, variable, key));
            }
            case Expr.ListOf list -> list.items().forEach(item -> collect(item, input, terms));
            case Expr.Op operation -> operation.args().forEach(argument -> collect(argument, input, terms));
            case Expr.Lit literal -> {
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Term term(Input input, Expr.Var reference, String key) {
        Optional<Variable> variable = input.survey().variables().stream().filter(candidate -> candidate.name().equals(reference.name())).findFirst();
        if (variable.isPresent()) {
            String label = variable.get().label() == null || variable.get().label().isBlank() ? variable.get().name() : variable.get().label();
            return new Term(key, label, input.computed().get(reference.name()));
        }
        Optional<Item> item = itemByCode(input.survey(), reference.name());
        Object symbol = input.symbols().get(reference.name());
        Object value = symbol instanceof Map<?, ?> map ? SurveyWalker.normalize(input.answers().get(reference.name()), (Map<String, Object>) map) : null;
        if (reference.path() != null) {
            value = value instanceof Map<?, ?> cells ? cells.get(reference.path()) : null;
        }
        String label = item.map(found -> found.title() == null || found.title().isBlank() ? found.code() : found.title()).orElse(reference.name());
        return new Term(key, reference.path() == null ? label : label + " · " + reference.path(), value);
    }

    private static Optional<Item> itemByCode(SurveyDefinition survey, String code) {
        return survey.blocks().stream().flatMap(block -> block.items().stream()).filter(item -> code.equals(item.code())).findFirst();
    }

    private List<ScaleResult> scales(Input input) {
        List<ScaleResult> results = new ArrayList<>();
        for (ScaleRef ref : input.scales()) {
            if (!ref.intact()) {
                continue;
            }
            Optional<ScaleDefinition> found = input.catalog().find(ref.scaleId(), ref.version());
            if (found.isEmpty() || !found.get().allowsFeedback()) {
                continue;
            }
            ScaleDefinition scale = found.get();
            Map<String, Integer> answers = ScaleUsageAnalyzer.scaleAnswers(input.survey(), scale, input.answers());
            if (answers.isEmpty()) {
                continue;
            }
            Map<String, Item> surveyItems = surveyItemsOf(input.survey(), scale);
            List<ScoreResult> scored = scorer.score(scale, answers);
            List<ScaleScore> scores = new ArrayList<>();
            for (int i = 0; i < scored.size(); i++) {
                ScoreResult result = scored.get(i);
                ScaleDefinition.Score definition = scale.scoresOrEmpty().get(i);
                List<ScaleItem> items = new ArrayList<>();
                for (ScaleDefinition.Item item : ScaleScorer.itemsOf(scale, definition)) {
                    items.add(item(scale, item, surveyItems.get(item.id()), answers.get(item.id())));
                }
                String population = result.percentile() != null && definition.norm() != null ? definition.norm().population() : null;
                scores.add(new ScaleScore(result.id(), text(result.label(), result.id()), result.status(), result.value(), result.rangeMin(), result.rangeMax(),
                        result.midpoint(), result.relativeToMidpoint(), result.percentile(), population, result.answered(), result.total(), List.copyOf(items)));
            }
            results.add(new ScaleResult(scale.id(), text(scale.name(), scale.id()), scale.abbreviation(), List.copyOf(scores)));
        }
        return results;
    }

    private static ScaleItem item(ScaleDefinition scale, ScaleDefinition.Item item, Item surveyItem, Integer answer) {
        String title = surveyItem != null && surveyItem.title() != null ? surveyItem.title() : text(item.text(), item.id());
        String code = surveyItem == null ? null : surveyItem.code();
        if (answer == null) {
            return new ScaleItem(code, title, null, null, null, item.isReverse());
        }
        String answerLabel = scale.responseScalesOrEmpty().stream()
                .filter(responseScale -> responseScale.id().equals(item.responseScale()))
                .flatMap(responseScale -> responseScale.options().stream())
                .filter(option -> option.value() == answer)
                .findFirst()
                .map(option -> text(option.label(), String.valueOf(answer)))
                .orElse(String.valueOf(answer));
        return new ScaleItem(code, title, answer, answerLabel, ScaleScorer.itemScore(scale, item, answer), item.isReverse());
    }

    /** 量表题编号 → 问卷里的题。 */
    private static Map<String, Item> surveyItemsOf(SurveyDefinition survey, ScaleDefinition scale) {
        Map<String, Item> items = new HashMap<>();
        survey.blocks().forEach(block -> block.items().forEach(item -> {
            if (item.origin().isScaleItem() && scale.id().equals(item.origin().scaleId())) {
                items.putIfAbsent(item.origin().itemId(), item);
            }
        }));
        return items;
    }

    private static String text(Map<String, String> localized, String fallback) {
        if (localized == null || localized.isEmpty()) {
            return fallback;
        }
        String zh = localized.get("zh");
        if (zh != null && !zh.isBlank()) {
            return zh;
        }
        String en = localized.get("en");
        return en != null && !en.isBlank() ? en : localized.values().iterator().next();
    }
}
