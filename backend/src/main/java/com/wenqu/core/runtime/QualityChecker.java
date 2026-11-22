package com.wenqu.core.runtime;

import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.TimingModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 质量层（SEC-03～05）：只标记，不删除，是否剔除由研究者决定。阈值见 docs/功能细化.md 第七节。 */
public final class QualityChecker {

    public record Flag(String code, String message) {
    }

    private static final Pattern TAGS = Pattern.compile("<[^>]+>");
    private static final int STRAIGHT_LINE_MINIMUM = 5;
    private static final Set<String> RATING_TYPES = Set.of("likert", "rating");

    private final QuestionTypes types;
    private final TimingModel timing;

    public QualityChecker(QuestionTypes types, TimingModel timing) {
        this.types = types;
        this.timing = timing;
    }

    public List<Flag> check(SurveyDefinition survey, SurveyWalker.Result walk, Map<String, Object> answers, Long durationMillis) {
        Map<String, Item> items = new HashMap<>();
        Map<String, Block> blockOf = new HashMap<>();
        for (Block block : survey.blocks()) {
            for (Item item : block.items()) {
                items.put(item.id(), item);
                blockOf.put(item.id(), block);
            }
        }
        List<Flag> flags = new ArrayList<>();
        checkSpeed(walk, items, durationMillis, flags);
        checkStraightLining(walk, items, blockOf, answers, flags);
        checkAttention(walk, items, answers, flags);
        return flags;
    }

    /**
     * 按实际走过的题估算的最短耗时（秒）：每道可见的题都要读，必答题再加作答时间。
     * 答题过快检测（SEC-03）和发布前空跑（CHK-18）的模拟用时都用它。
     */
    public double minimumSeconds(SurveyDefinition survey, SurveyWalker.Result walk) {
        Map<String, Item> items = new HashMap<>();
        survey.blocks().forEach(block -> block.items().forEach(item -> items.put(item.id(), item)));
        return minimumSeconds(walk, items);
    }

    private double minimumSeconds(SurveyWalker.Result walk, Map<String, Item> items) {
        double expected = 0;
        for (SurveyWalker.VisibleItem visible : walk.items()) {
            Item item = items.get(visible.id());
            String text = (item.title() == null ? "" : item.title()) + (item.description() == null ? "" : item.description());
            String plain = TAGS.matcher(text).replaceAll("");
            double read = plain.codePointCount(0, plain.length()) / timing.charsPerSecond();
            double answer = types.find(item.type()).map((QuestionType type) -> type.answerSeconds(item.props(), timing)).orElse(0.0);
            expected += visible.required() ? read + answer : read;
        }
        return expected;
    }

    /** 用实际走过的题估算最短耗时，用时不足三分之一时标记。 */
    private void checkSpeed(SurveyWalker.Result walk, Map<String, Item> items, Long durationMillis, List<Flag> flags) {
        if (durationMillis == null) {
            return;
        }
        double expected = minimumSeconds(walk, items);
        double seconds = durationMillis / 1000.0;
        if (expected > 0 && seconds < expected / 3) {
            flags.add(new Flag("SEC-03", String.format("用时 %.0f 秒，预计至少需要 %.0f 秒", seconds, expected)));
        }
    }

    private static void checkStraightLining(SurveyWalker.Result walk, Map<String, Item> items, Map<String, Block> blockOf, Map<String, Object> answers, List<Flag> flags) {
        Map<String, List<String>> perBlock = new HashMap<>();
        for (SurveyWalker.VisibleItem visible : walk.items()) {
            Item item = items.get(visible.id());
            Object answer = item.code() == null ? null : answers.get(item.code());
            if (answer == null) {
                continue;
            }
            List<String> values = perBlock.computeIfAbsent(blockOf.get(item.id()).id(), key -> new ArrayList<>());
            if (RATING_TYPES.contains(item.type())) {
                values.add(String.valueOf(answer));
            } else if ("matrix_single".equals(item.type()) && answer instanceof Map<?, ?> cells) {
                cells.values().forEach(cell -> values.add(String.valueOf(cell)));
            }
        }
        perBlock.forEach((block, values) -> {
            Set<String> distinct = new HashSet<>(values);
            if (values.size() >= STRAIGHT_LINE_MINIMUM && distinct.size() == 1) {
                flags.add(new Flag("SEC-04", "同一页 " + values.size() + " 道量表题全部选了同一项"));
            }
        });
    }

    private static void checkAttention(SurveyWalker.Result walk, Map<String, Item> items, Map<String, Object> answers, List<Flag> flags) {
        for (SurveyWalker.VisibleItem visible : walk.items()) {
            Item item = items.get(visible.id());
            if (!item.hasTag("attention-check") || item.code() == null || item.props().get("expected") == null) {
                continue;
            }
            Object answer = answers.get(item.code());
            Object value = answer instanceof Map<?, ?> map ? map.get("value") : answer;
            if (value != null && !String.valueOf(item.props().get("expected")).equals(String.valueOf(value))) {
                flags.add(new Flag("SEC-05", "注意力题“" + item.code() + "”答错了"));
            }
        }
    }
}
