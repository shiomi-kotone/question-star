package com.wenqu.core.echo;

import com.wenqu.core.stats.SurveyStatistics;
import com.wenqu.core.stats.SurveyStatistics.Category;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.EchoSettings;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 回声（FIL-16）：提交后让填写者看到同辈的汇总结果。
 *
 * <p>保护规则（docs/设计巧思.md 第三节、ANA-20 小样本保护）：
 * <ul>
 *   <li>收到的答卷满门槛（至少 10 份）才显示；不够时只说还差多少。</li>
 *   <li>人数在 1～{@value #MIN_CELL} 之间的选项不显示人数和比例（“少于 5 人”）。</li>
 *   <li>单选这类各项人数加起来等于作答人数的题，如果只遮住了一个格子，用总数减去其余各项就能算出来，
 *       所以再遮住人数最少的另一个非零格子（二次遮盖）。多选各项不相加，没有这个问题。</li>
 *   <li>只汇总选择题和量表题，不展示文字答案。</li>
 * </ul>
 * 只读答卷，不访问数据库，同样的输入得到同样的结果。
 */
public final class EchoBuilder {

    /** 少于这个人数的选项不显示人数。 */
    public static final int MIN_CELL = 5;
    public static final Set<String> TYPES = Set.of("single_choice", "dropdown", "multiple_choice", "yes_no", "likert", "rating", "nps");
    public static final String NOTE_SUPPRESSED = "人数少于 " + MIN_CELL + " 的选项不显示具体人数，避免推断出个人的回答。";

    private EchoBuilder() {
    }

    /** status 是 ready（够门槛）或 waiting（还不够）；n 是收到的答卷数，含这一份。 */
    public record Echo(String status, int n, int threshold, List<EchoItem> items, List<String> notes) {}

    /** answered 是这题的作答人数；multiple 为真时各项比例的分母是作答人数，加起来可以超过 100%。 */
    public record EchoItem(String code, String title, String type, int answered, boolean multiple, List<EchoOption> options) {}

    /** count、percent 为 null 表示被遮住；mine 表示这位填写者选了它。 */
    public record EchoOption(String value, String label, Integer count, Integer percent, boolean suppressed, boolean mine) {}

    /**
     * @param responses 范围内全部收到的答卷的答案（题目编号 → 原始答案），含这位填写者的
     * @param mine      这位填写者的答案
     */
    public static Echo build(SurveyDefinition survey, List<Map<String, Object>> responses, Map<String, Object> mine) {
        EchoSettings settings = survey.settings().echo();
        if (settings == null) {
            return null;
        }
        int threshold = Math.max(settings.minResponses(), 10);
        int n = responses.size();
        if (n < threshold) {
            return new Echo("waiting", n, threshold, List.of(), List.of());
        }
        List<EchoItem> items = new ArrayList<>();
        boolean suppressed = false;
        for (String code : settings.items()) {
            Optional<Item> found = item(survey, code);
            if (found.isEmpty() || !TYPES.contains(found.get().type()) || found.get().hasTag("attention-check")) {
                continue;
            }
            EchoItem item = summarize(found.get(), responses, mine.get(code));
            suppressed |= item.options().stream().anyMatch(EchoOption::suppressed);
            items.add(item);
        }
        return new Echo("ready", n, threshold, List.copyOf(items), suppressed ? List.of(NOTE_SUPPRESSED) : List.of());
    }

    private static Optional<Item> item(SurveyDefinition survey, String code) {
        return survey.blocks().stream().flatMap(block -> block.items().stream()).filter(item -> code.equals(item.code())).findFirst();
    }

    private static EchoItem summarize(Item item, List<Map<String, Object>> responses, Object own) {
        List<Category> categories = labelled(item);
        boolean multiple = "multiple_choice".equals(item.type());
        int[] counts = new int[categories.size()];
        int answered = 0;
        for (Map<String, Object> response : responses) {
            Object answer = response.get(item.code());
            Set<String> chosen = values(answer);
            if (chosen.isEmpty()) {
                continue;
            }
            answered++;
            for (int i = 0; i < categories.size(); i++) {
                if (chosen.contains(categories.get(i).value())) {
                    counts[i]++;
                }
            }
        }
        boolean[] hidden = new boolean[counts.length];
        int small = 0;
        for (int i = 0; i < counts.length; i++) {
            hidden[i] = counts[i] > 0 && counts[i] < MIN_CELL;
            if (hidden[i]) {
                small++;
            }
        }
        if (!multiple && small == 1) {
            // 二次遮盖：只遮一个格子时，用作答人数减去其余各项就能还原它。
            int smallest = -1;
            for (int i = 0; i < counts.length; i++) {
                if (!hidden[i] && counts[i] > 0 && (smallest < 0 || counts[i] < counts[smallest])) {
                    smallest = i;
                }
            }
            if (smallest >= 0) {
                hidden[smallest] = true;
            }
        }
        Set<String> mine = values(own);
        List<EchoOption> options = new ArrayList<>();
        for (int i = 0; i < categories.size(); i++) {
            Category category = categories.get(i);
            Integer count = hidden[i] ? null : counts[i];
            Integer percent = hidden[i] || answered == 0 ? null : (int) Math.round(counts[i] * 100.0 / answered);
            options.add(new EchoOption(category.value(), category.label(), count, percent, hidden[i], mine.contains(category.value())));
        }
        return new EchoItem(item.code(), item.title(), item.type(), answered, multiple, List.copyOf(options));
    }

    /** 量表两端加上说明：“1 · 完全不符合”。 */
    private static List<Category> labelled(Item item) {
        List<Category> categories = SurveyStatistics.categories(item);
        if (!("likert".equals(item.type()) || "rating".equals(item.type())) || categories.isEmpty()) {
            return categories;
        }
        List<Category> labelled = new ArrayList<>(categories);
        if (item.props().get("minLabel") instanceof String low && !low.isBlank()) {
            Category first = labelled.get(0);
            labelled.set(0, new Category(first.value(), first.label() + " · " + low));
        }
        if (item.props().get("maxLabel") instanceof String high && !high.isBlank()) {
            Category last = labelled.get(labelled.size() - 1);
            labelled.set(labelled.size() - 1, new Category(last.value(), last.label() + " · " + high));
        }
        return labelled;
    }

    /** 答案统一成取值集合：单选是一个，多选是多个，没答是空集。 */
    private static Set<String> values(Object answer) {
        Set<String> values = new HashSet<>();
        if (answer == null) {
            return values;
        }
        if (answer instanceof Collection<?> list) {
            list.forEach(element -> {
                if (element != null) {
                    values.add(SurveyStatistics.label(element));
                }
            });
        } else if (!"".equals(answer)) {
            values.add(SurveyStatistics.label(answer));
        }
        return values;
    }
}
