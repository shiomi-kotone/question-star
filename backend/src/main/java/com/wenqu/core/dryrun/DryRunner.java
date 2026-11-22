package com.wenqu.core.dryrun;

import com.wenqu.core.runtime.AnswerValidator;
import com.wenqu.core.runtime.QualityChecker;
import com.wenqu.core.runtime.RandomAssigner;
import com.wenqu.core.runtime.SurveyWalker;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.TimingModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 发布前空跑（CHK-18）：按问卷流程生成一批模拟答卷。只在内存里进行，不写数据库，同一个种子得到同样的结果。
 *
 * <pre>
 * 作答方式  像真人一样按顺序填：解释器走一遍，给路径上第一道空题生成答案，再走一遍，直到没有空题。
 *           每答一题都重新走，选项显示条件和题目显示条件随答案实时变化（和填写端一样）；
 *           前面的答案改变了后面的显示和跳转时，被隐藏的题的答案不会保留（和服务端重放一样）
 * 把关      用服务端提交时的同一套代码：SurveyWalker 走流程、AnswerValidator 校验、QualityChecker 打质量标记、
 *           RandomAssigner 随机分组。和填写端一样，打乱顺序开始时就定，分组走到时才分配，
 *           按已经走到这个随机分组的模拟答卷计数，保持进入实验的人各组均衡
 * 跨题校验  不通过的题重新生成，最多 MAX_ATTEMPTS 次；试过一半后，规则里引用的其他题也一起重新生成
 *           （比如“结束日期不早于开始日期”，真人会改两个日期中的任意一个）。
 *           选答题试够了放弃作答，必答题仍不通过时这份答卷“卡住”
 * 作答者    选答题作答概率 ANSWER_OPTIONAL；DECLINE 拒绝知情同意，CARELESS 答错注意力题，
 *           STRAIGHT 量表题连选同一档，SPEEDER 用时只有预计最短耗时的 0.1～0.3 倍；其余用时是 1～2.5 倍
 * </pre>
 *
 * 比例是为了让质量标记、拒绝知情同意的结束页这些分支都被走到，不代表真实人群。
 */
public final class DryRunner {

    public static final int MAX_COUNT = 500;
    static final int MAX_ATTEMPTS = 20;
    static final double ANSWER_OPTIONAL = 0.8;
    static final double DECLINE = 0.05;
    static final double CARELESS = 0.1;
    static final double STRAIGHT = 0.05;
    static final double SPEEDER = 0.05;

    public static final String SUBMITTED = "submitted";
    public static final String FLAGGED = "flagged";
    public static final String DECLINED = "declined";
    public static final String STUCK = "stuck";

    /**
     * 一份模拟答卷。answers 是校验后保留的答案（和数据库里存的一样），state 是 submitted、flagged、declined 或 stuck。
     * 卡住时 stuckItem、stuckMessage 写明卡在哪道题、哪条校验。
     */
    public record Simulated(
            int serial,
            String state,
            Map<String, Object> answers,
            Map<String, Object> computed,
            Map<String, Object> hidden,
            Map<String, Object> assignments,
            List<String> path,
            String ending,
            long durationMs,
            List<QualityChecker.Flag> flags,
            String stuckItem,
            String stuckMessage) {

        public boolean collected() {
            return SUBMITTED.equals(state) || FLAGGED.equals(state);
        }
    }

    /** 每道题的统计：出现几次（可见且可作答），被跨题校验拒绝重答了几次。 */
    public record ItemStats(int shown, int rejected) {
    }

    public record Run(long seed, List<Simulated> responses, Map<String, ItemStats> items) {
    }

    private final QuestionTypes types;
    private final AnswerValidator validator;
    private final QualityChecker quality;

    public DryRunner(QuestionTypes types, TimingModel timing) {
        this.types = types;
        this.validator = new AnswerValidator(types);
        this.quality = new QualityChecker(types, timing);
    }

    public Run run(SurveyDefinition survey, Map<String, Object> compiled, int count, long seed) {
        if (count < 1 || count > MAX_COUNT) {
            throw new IllegalArgumentException("模拟答卷数要在 1 到 " + MAX_COUNT + " 之间");
        }
        Random random = new Random(seed);
        RandomAssigner assigner = new RandomAssigner(random);
        Map<String, Long> armCounts = new HashMap<>();
        Map<String, Item> items = new HashMap<>();
        survey.blocks().forEach(block -> block.items().forEach(item -> items.put(item.id(), item)));
        Map<String, int[]> shown = new LinkedHashMap<>();
        Map<String, int[]> rejected = new LinkedHashMap<>();
        survey.blocks().forEach(block -> block.items().forEach(item -> {
            shown.put(item.id(), new int[1]);
            rejected.put(item.id(), new int[1]);
        }));

        List<Simulated> responses = new ArrayList<>();
        for (int serial = 1; serial <= count; serial++) {
            Map<String, Object> assignments = new LinkedHashMap<>(assigner.assignShuffles(compiled));
            RandomAssigner.Counts counts = (randomizer, arm) -> armCounts.getOrDefault(randomizer + "\u0000" + arm, 0L);
            Respondent respondent = new Respondent(serial, random, survey, compiled, items, assignments, rejected, pending -> {
                String arm = assigner.assignOne(compiled, pending, counts);
                armCounts.merge(pending + "\u0000" + arm, 1L, Long::sum);
                return arm;
            });
            Simulated simulated = respondent.fill();
            responses.add(simulated);
            respondent.lastWalk().items().forEach(visible -> {
                Item item = items.get(visible.id());
                if (visible.enabled() && answerable(item)) {
                    shown.get(visible.id())[0]++;
                }
            });
        }
        Map<String, ItemStats> stats = new LinkedHashMap<>();
        shown.forEach((id, value) -> stats.put(id, new ItemStats(value[0], rejected.get(id)[0])));
        return new Run(seed, responses, stats);
    }

    /** 语法树里的变量名：{"var": 名, "path": 行}，其余节点递归。 */
    static void collectVars(Object tree, Set<String> names) {
        if (tree instanceof Map<?, ?> node) {
            if (node.get("var") instanceof String name) {
                names.add(name);
            }
            node.values().forEach(child -> collectVars(child, names));
        } else if (tree instanceof Collection<?> list) {
            list.forEach(child -> collectVars(child, names));
        }
    }

    private boolean answerable(Item item) {
        return item.code() != null && types.find(item.type()).map(QuestionType::answerable).orElse(false);
    }

    /** 一个模拟作答者：随机决定这人的作答习惯，然后一页一页地填。 */
    private final class Respondent {
        private final int serial;
        private final Random random;
        private final SurveyDefinition survey;
        private final Map<String, Object> compiled;
        private final Map<String, Item> items;
        private final Map<String, Object> assignments;
        private final Map<String, int[]> rejected;
        private final java.util.function.Function<String, String> assign;
        private final AnswerGenerator generator;
        private final Map<String, Object> hidden = new LinkedHashMap<>();
        private final Map<String, Object> answers = new LinkedHashMap<>();
        private final Set<String> skipped = new HashSet<>();
        private final Map<String, Integer> attempts = new HashMap<>();
        private final boolean declines;
        private final boolean careless;
        private final Double fixedLevel;
        private final boolean speeder;
        private SurveyWalker.Result walk;

        Respondent(int serial, Random random, SurveyDefinition survey, Map<String, Object> compiled, Map<String, Item> items,
                Map<String, Object> assignments, Map<String, int[]> rejected, java.util.function.Function<String, String> assign) {
            this.serial = serial;
            this.assign = assign;
            this.random = random;
            this.survey = survey;
            this.compiled = compiled;
            this.items = items;
            this.assignments = assignments;
            this.rejected = rejected;
            this.generator = new AnswerGenerator(random);
            this.declines = random.nextDouble() < DECLINE;
            this.careless = random.nextDouble() < CARELESS;
            this.fixedLevel = random.nextDouble() < STRAIGHT ? random.nextDouble() : null;
            this.speeder = random.nextDouble() < SPEEDER;
            // 隐藏字段取声明的默认值；模拟不了真实链接里带的参数。
            survey.hiddenFields().forEach(field -> hidden.put(field.name(), field.defaultValue()));
        }

        SurveyWalker.Result lastWalk() {
            return walk;
        }

        Simulated fill() {
            int limit = 4 * (countAnswerable() + 2) * MAX_ATTEMPTS;
            for (int round = 0; round < limit; round++) {
                walk = SurveyWalker.walk(compiled, new SurveyWalker.Input(answers, hidden, assignments), true);
                SurveyWalker.VisibleItem pending = nextEmpty();
                if (pending != null) {
                    answerOrSkip(pending);
                    continue;
                }
                if (walk.pending() != null) {
                    // 答完了随机分组之前的题，走到随机分组时才分配。
                    assignments.put(walk.pending(), assign.apply(walk.pending()));
                    continue;
                }
                if (!walk.finished()) {
                    return stuck(null, "按当前答案走不到结束页");
                }
                AnswerValidator.Result checked = validator.validate(survey, compiled, walk, answers);
                if (checked.valid()) {
                    return finish(checked.cleaned());
                }
                for (AnswerValidator.Problem problem : checked.problems()) {
                    Simulated failure = retry(problem);
                    if (failure != null) {
                        return failure;
                    }
                }
            }
            return stuck(null, "作答轮数超过上限，可能有题目的答案互相影响、反复改变显示");
        }

        private int countAnswerable() {
            return (int) items.values().stream().filter(DryRunner.this::answerable).count();
        }

        /** 当前路径上第一道还没答、也没决定跳过的题。 */
        private SurveyWalker.VisibleItem nextEmpty() {
            for (SurveyWalker.VisibleItem visible : walk.items()) {
                Item item = items.get(visible.id());
                if (visible.enabled() && answerable(item) && !answers.containsKey(item.code()) && !skipped.contains(item.code())) {
                    return visible;
                }
            }
            return null;
        }

        private void answerOrSkip(SurveyWalker.VisibleItem visible) {
            Item item = items.get(visible.id());
            if (!visible.required() && random.nextDouble() >= ANSWER_OPTIONAL) {
                skipped.add(item.code());
                return;
            }
            put(item);
        }

        @SuppressWarnings("unchecked")
        private void put(Item item) {
            Object answer;
            if ("consent".equals(item.type())) {
                answer = !declines;
            } else if (item.hasTag("attention-check") && item.props().get("expected") != null) {
                answer = generator.attention(item, !careless);
            } else {
                Map<String, Map<String, Object>> info = (Map<String, Map<String, Object>>) compiled.get("items");
                Map<String, Object> conditions = (Map<String, Object>) info.get(item.id()).getOrDefault("choices", Map.of());
                answer = generator.answer(item, conditions, walk.values(), fixedLevel, serial);
            }
            if (answer == null) {
                // 没有可选的选项（比如选项都被显示条件隐藏了），只能不答，必答题会在校验时卡住。
                skipped.add(item.code());
                answers.remove(item.code());
            } else {
                answers.put(item.code(), answer);
            }
        }

        /** 校验不通过的题重新作答；选答题试够了就放弃，必答题试够了这份答卷卡住。 */
        private Simulated retry(AnswerValidator.Problem problem) {
            Item item = items.get(problem.itemId());
            int tried = attempts.merge(item.id(), 1, Integer::sum);
            rejected.get(item.id())[0]++;
            boolean required = walk.items().stream().anyMatch(visible -> visible.id().equals(item.id()) && visible.required());
            if (tried > MAX_ATTEMPTS) {
                if (!required) {
                    answers.remove(item.code());
                    skipped.add(item.code());
                    return null;
                }
                return stuck(item.id(), problem.message());
            }
            skipped.remove(item.code());
            put(item);
            if (tried > MAX_ATTEMPTS / 2) {
                for (String code : referencedCodes(item)) {
                    Item other = byCode(code);
                    if (other != null && answers.containsKey(code)) {
                        put(other);
                    }
                }
            }
            return null;
        }

        /** 这道题的跨题校验里引用的其他变量。 */
        @SuppressWarnings("unchecked")
        private Set<String> referencedCodes(Item item) {
            Map<String, Map<String, Object>> info = (Map<String, Map<String, Object>>) compiled.get("items");
            Set<String> codes = new LinkedHashSet<>();
            for (Map<String, Object> validation : (List<Map<String, Object>>) info.get(item.id()).getOrDefault("validations", List.of())) {
                collectVars(validation.get("expr"), codes);
            }
            codes.remove(item.code());
            return codes;
        }

        private Item byCode(String code) {
            return items.values().stream().filter(item -> code.equals(item.code()) && answerable(item)).findFirst().orElse(null);
        }

        private Simulated finish(Map<String, Object> cleaned) {
            double minimum = quality.minimumSeconds(survey, walk);
            double factor = speeder ? 0.1 + random.nextDouble() * 0.2 : 1 + random.nextDouble() * 1.5;
            long duration = Math.round(Math.max(1, minimum) * factor * 1000);
            boolean declined = walk.items().stream()
                    .map(visible -> items.get(visible.id()))
                    .anyMatch(item -> "consent".equals(item.type()) && Boolean.FALSE.equals(walk.values().get(item.code())));
            if (declined) {
                // 和服务端一样，拒绝知情同意的答卷不保留答案。
                return new Simulated(serial, DECLINED, Map.of(), Map.of(), Map.of(), assignments, walk.path(), walk.ending(), duration, List.of(), null, null);
            }
            List<QualityChecker.Flag> flags = quality.check(survey, walk, cleaned, duration);
            return new Simulated(serial, flags.isEmpty() ? SUBMITTED : FLAGGED, cleaned, walk.computed(), hidden, assignments, walk.path(), walk.ending(),
                    duration, flags, null, null);
        }

        private Simulated stuck(String itemId, String message) {
            return new Simulated(serial, STUCK, Map.of(), Map.of(), hidden, assignments, walk == null ? List.of() : walk.path(), null, 0, List.of(), itemId, message);
        }
    }
}
