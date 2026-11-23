package com.wenqu.core.stats;

import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.scale.ScaleScorer;
import com.wenqu.core.scale.ScaleScorer.ScoreResult;
import com.wenqu.core.scale.ScaleUsageAnalyzer;
import com.wenqu.core.stats.GroupComparison.Spec;
import com.wenqu.core.stats.SurveyStatistics.Category;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.FlowBranch;
import com.wenqu.core.survey.SurveyDefinition.FlowNode;
import com.wenqu.core.survey.SurveyDefinition.FlowRandomizer;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 组间比较（ANA-06、ANA-08）能用哪些变量，以及怎样从一份答卷里取出它们。
 *
 * <pre>
 * 分组变量  random  随机分组（mode 为 assign 且有 saveAs），取值和名称来自各组
 *           item    单选、下拉、是否题（知情同意题和注意力题除外）
 *           hidden  隐藏字段，取值是答卷里出现过的值，空白算没有分组
 * 数值结果  item        李克特、星级、NPS、数字题，和至少一个选项带分值的单选、下拉题
 *           matrix_row  矩阵单选的一行（列带分值），编号“变量名.行值”
 *           variable    数字类型的计算变量
 *           scale       问卷用到的量表的每个分数，编号“scale:量表编号:分数编号”，没答够的为空
 * </pre>
 */
public final class ComparisonVariables {

    public static final String RANDOM = "random";
    public static final String ITEM = "item";
    public static final String HIDDEN = "hidden";
    public static final String MATRIX_ROW = "matrix_row";
    public static final String VARIABLE = "variable";
    public static final String SCALE = "scale";

    private static final Set<String> GROUP_TYPES = Set.of("single_choice", "dropdown", "yes_no");
    private static final Set<String> NUMERIC_TYPES = Set.of("likert", "rating", "nps", "number", "slider");
    private static final Set<String> SCORED_TYPES = Set.of("single_choice", "dropdown");
    private static final String SCALE_PREFIX = "scale:";

    public record Variable(String code, String label, String kind) {
    }

    /** 请求里的变量不能用于组间比较。message 直接给用户看。 */
    public static final class InvalidVariable extends RuntimeException {
        public InvalidVariable(String message) {
            super(message);
        }
    }

    private ComparisonVariables() {
    }

    public static List<Variable> groups(SurveyDefinition survey) {
        List<Variable> groups = new ArrayList<>();
        randomGroups(survey).keySet().forEach(code -> groups.add(new Variable(code, code, RANDOM)));
        for (Item item : items(survey)) {
            if (isGroupItem(item)) {
                groups.add(new Variable(item.code(), title(item), ITEM));
            }
        }
        survey.hiddenFields().forEach(field -> groups.add(new Variable(field.name(), field.name(), HIDDEN)));
        return groups;
    }

    public static List<Variable> outcomes(SurveyDefinition survey, List<ScaleDefinition> scales) {
        List<Variable> outcomes = new ArrayList<>();
        for (Item item : items(survey)) {
            if (isNumericItem(item)) {
                outcomes.add(new Variable(item.code(), title(item), ITEM));
            } else if (isScoredMatrix(item)) {
                for (Category row : SurveyStatistics.options(item.props().get("rows"))) {
                    outcomes.add(new Variable(item.code() + "." + row.value(), title(item) + " · " + row.label(), MATRIX_ROW));
                }
            }
        }
        survey.variables().stream()
                .filter(variable -> "number".equals(variable.type()))
                .forEach(variable -> outcomes.add(new Variable(variable.name(), variable.name(), VARIABLE)));
        for (ScaleDefinition scale : scales) {
            for (ScaleDefinition.Score score : scale.scoresOrEmpty()) {
                outcomes.add(new Variable(SCALE_PREFIX + scale.id() + ":" + score.id(), scaleName(scale) + " · " + text(score.label(), score.id()), SCALE));
            }
        }
        return outcomes;
    }

    /** @throws InvalidVariable 分组变量或数值结果不在可选范围里，或者两者相同 */
    public static Spec spec(SurveyDefinition survey, List<ScaleDefinition> scales, String groupCode, String outcome) {
        Variable group = groups(survey).stream().filter(entry -> entry.code().equals(groupCode)).findFirst()
                .orElseThrow(() -> new InvalidVariable("“" + groupCode + "”不能作分组变量。分组变量要是随机分组、单选、下拉、是否题或隐藏字段"));
        Variable result = outcomes(survey, scales).stream().filter(entry -> entry.code().equals(outcome)).findFirst()
                .orElseThrow(() -> new InvalidVariable("“" + outcome + "”不是数值结果。数值结果要是量表、星级、NPS、数字题、带分值的选择题、计算变量或量表分数"));
        if (outcome.equals(groupCode)) {
            throw new InvalidVariable("分组变量和数值结果不能是同一道题");
        }
        return new Spec(group.code(), group.label(), result.code(), result.label(), RANDOM.equals(group.kind()), categories(survey, group),
                groupReader(group), outcomeReader(survey, scales, result));
    }

    /** 随机分组变量名 → 各组（取值和名称），按流程中出现的顺序。流程可以嵌套，只取 mode 为 assign 的。 */
    public static Map<String, List<Category>> randomGroups(SurveyDefinition survey) {
        Map<String, List<Category>> groups = new LinkedHashMap<>();
        walk(survey.flow(), groups);
        return groups;
    }

    private static void walk(List<FlowNode> flow, Map<String, List<Category>> groups) {
        if (flow == null) {
            return;
        }
        for (FlowNode node : flow) {
            if (node instanceof FlowBranch branch) {
                walk(branch.then(), groups);
                walk(branch.otherwise(), groups);
            } else if (node instanceof FlowRandomizer randomizer) {
                if ("assign".equals(randomizer.mode()) && randomizer.saveAs() != null && !randomizer.saveAs().isBlank()) {
                    groups.putIfAbsent(randomizer.saveAs(), randomizer.arms().stream()
                            .map(arm -> new Category(arm.value(), arm.label() == null || arm.label().isBlank() ? arm.value() : arm.label()))
                            .toList());
                }
                randomizer.arms().forEach(arm -> walk(arm.flow(), groups));
            }
        }
    }

    private static List<Category> categories(SurveyDefinition survey, Variable group) {
        return switch (group.kind()) {
            case RANDOM -> randomGroups(survey).get(group.code());
            case ITEM -> SurveyStatistics.categories(item(survey, group.code()));
            default -> List.of();
        };
    }

    private static Function<Map<String, Object>, String> groupReader(Variable group) {
        String code = group.code();
        return response -> {
            Object value = response.get(code);
            if (value == null) {
                return null;
            }
            String label = SurveyStatistics.label(value);
            return label.isBlank() ? null : label;
        };
    }

    /** 从一份答卷里取这个数值结果，没答或算不出时为 null。相关分析（ANA-13）也用它。 */
    public static Function<Map<String, Object>, Double> outcomeReader(SurveyDefinition survey, List<ScaleDefinition> scales, Variable outcome) {
        String id = outcome.code();
        return switch (outcome.kind()) {
            case ITEM -> {
                Item item = item(survey, id);
                yield response -> response.get(id) == null ? null : SurveyStatistics.numberOf(item, response.get(id)).orElse(null);
            }
            case MATRIX_ROW -> {
                int dot = id.indexOf('.');
                Item item = item(survey, id.substring(0, dot));
                String row = id.substring(dot + 1);
                yield response -> response.get(item.code()) instanceof Map<?, ?> cells && cells.get(row) != null
                        ? SurveyStatistics.scoreOf(item, cells.get(row)).orElse(null)
                        : null;
            }
            case VARIABLE -> response -> response.get(id) instanceof Number number ? number.doubleValue() : null;
            case SCALE -> {
                String[] parts = id.substring(SCALE_PREFIX.length()).split(":", 2);
                ScaleDefinition scale = scales.stream().filter(entry -> entry.id().equals(parts[0])).findFirst().orElseThrow();
                ScaleScorer scorer = new ScaleScorer();
                yield response -> {
                    Map<String, Integer> answers = ScaleUsageAnalyzer.scaleAnswers(survey, scale, response);
                    if (answers.isEmpty()) {
                        return null;
                    }
                    return scorer.score(scale, answers).stream().filter(score -> score.id().equals(parts[1])).findFirst().map(ScoreResult::value).orElse(null);
                };
            }
            default -> throw new IllegalStateException(outcome.kind());
        };
    }

    private static boolean isGroupItem(Item item) {
        return GROUP_TYPES.contains(item.type()) && !item.hasTag("attention-check") && !SurveyStatistics.categories(item).isEmpty();
    }

    private static boolean isNumericItem(Item item) {
        if (item.hasTag("attention-check")) {
            return false;
        }
        if (NUMERIC_TYPES.contains(item.type())) {
            return true;
        }
        return SCORED_TYPES.contains(item.type()) && hasScore(item.props().get("choices"));
    }

    private static boolean isScoredMatrix(Item item) {
        return "matrix_single".equals(item.type()) && hasScore(item.props().get("columns"));
    }

    private static boolean hasScore(Object options) {
        return options instanceof List<?> list && list.stream().anyMatch(option -> option instanceof Map<?, ?> map && map.get("score") instanceof Number);
    }

    private static List<Item> items(SurveyDefinition survey) {
        List<Item> items = new ArrayList<>();
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if (item.code() != null) {
                    items.add(item);
                }
            }
        }
        return items;
    }

    private static Item item(SurveyDefinition survey, String code) {
        return items(survey).stream().filter(item -> code.equals(item.code())).findFirst().orElseThrow();
    }

    private static String title(Item item) {
        return item.title() == null || item.title().isBlank() ? item.code() : item.title();
    }

    private static String scaleName(ScaleDefinition scale) {
        return scale.abbreviation() != null && !scale.abbreviation().isBlank() ? scale.abbreviation() : text(scale.name(), scale.id());
    }

    private static String text(Map<String, String> localized, String fallback) {
        if (localized == null || localized.isEmpty()) {
            return fallback;
        }
        String zh = localized.get("zh");
        return zh != null && !zh.isBlank() ? zh : localized.values().iterator().next();
    }
}
