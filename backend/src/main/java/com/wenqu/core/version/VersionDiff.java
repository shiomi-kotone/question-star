package com.wenqu.core.version;

import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 版本对比（MGT-10）：比较两份问卷定义，按“新旧答卷还能不能放在一起分析”给每处改动分级（docs/功能细化.md 第六节）。
 *
 * <ul>
 *   <li>安全：改错字、改说明、调外观、改结束页。答卷的含义不变。</li>
 *   <li>注意：增加题目或选项、调整顺序、改必答、改校验、措辞改写。能合并，但旧答卷在新内容上为空，或回答条件略有不同。</li>
 *   <li>破坏：删题、改题型或变量名、删选项、同一个值换了含义、改分值、改逻辑和随机分组、改动量表原题、改对填写者的承诺。
 *       新旧答卷要分开统计。</li>
 * </ul>
 *
 * <p>按 id 对应题目、题组、结束页、流程节点，按名字对应计算变量和隐藏字段，按 value 对应选项和矩阵的行列。
 * 直接读问卷定义的通用结构，不依赖编译结果，所以草稿有错误时也能比较。
 * <p>对应功能：CHK-14 变更影响分析。
 */
public final class VersionDiff {

    public enum Level {
        SAFE("safe"), ATTENTION("attention"), BREAKING("breaking");

        private final String wire;

        Level(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    /** 一处字段的前后值，用于展开查看。 */
    public record Detail(String field, String before, String after) {}

    /**
     * 一处改动。target 是 item、block、flow、variable、hidden、ending、rq、settings、meta；
     * kind 是 added、removed、changed、moved；summary 说改了什么，reason 说为什么是这个级别。
     */
    public record Change(Level level, String target, String id, String label, String kind, String summary, String reason, List<Detail> details) {}

    public record Result(List<Change> changes) {
        /** 最高的级别，没有改动时为 null。 */
        public Level level() {
            return changes.stream().map(Change::level).max(Enum::compareTo).orElse(null);
        }

        public long count(Level level) {
            return changes.stream().filter(change -> change.level() == level).count();
        }
    }

    private static final QuestionTypes TYPES = QuestionTypes.builtIn();
    private static final Pattern NEGATION = Pattern.compile("[不没无非未别勿莫]|\\b(?:not|no|never|none)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIGITS = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final Map<String, String> ANONYMITY = Map.of("anonymous", "匿名", "confidential", "保密", "identified", "实名");
    private static final Set<String> SAFE_SETTINGS = Set.of("displayMode", "showProgress", "showQuestionNumber", "allowBack", "themeId", "result", "echo");
    private static final Set<String> SAFE_PROPS = Set.of("placeholder");
    private static final Set<String> SCALE_SIZE_PROPS = Set.of("levels", "max");
    private static final Set<String> ANCHOR_PROPS = Set.of("minLabel", "maxLabel");
    private static final Set<String> OPTION_PROPS = Set.of("choices", "columns");

    private final List<Change> changes = new ArrayList<>();

    private VersionDiff() {
    }

    public static Result compare(Map<String, Object> before, Map<String, Object> after) {
        VersionDiff diff = new VersionDiff();
        diff.meta(map(before.get("meta")), map(after.get("meta")));
        diff.settings(map(before.get("settings")), map(after.get("settings")));
        diff.hiddenFields(list(before.get("hiddenFields")), list(after.get("hiddenFields")));
        diff.variables(list(before.get("variables")), list(after.get("variables")));
        diff.researchQuestions(list(before.get("researchQuestions")), list(after.get("researchQuestions")));
        diff.blocksAndItems(before, after);
        diff.flow(list(before.get("flow")), list(after.get("flow")), byId(list(before.get("blocks")), "id"), byId(list(after.get("blocks")), "id"));
        diff.endings(list(before.get("endings")), list(after.get("endings")));
        return new Result(List.copyOf(diff.changes));
    }

    // ---------- 措辞 ----------

    /** 改错字：最多改 2 个字且不超过两成，而且否定词和数字都没变（“满意”改“不满意”、“7 天”改“30 天”都只差一两个字，意思却变了）。 */
    static boolean isTypoFix(String before, String after) {
        String a = before == null ? "" : before.strip();
        String b = after == null ? "" : after.strip();
        if (a.equals(b)) {
            return true;
        }
        if (!sameMatches(NEGATION, a, b) || !sameMatches(DIGITS, a, b)) {
            return false;
        }
        int distance = editDistance(a, b);
        int length = Math.max(a.codePointCount(0, a.length()), b.codePointCount(0, b.length()));
        return distance <= 2 && distance * 5 <= length;
    }

    private static boolean sameMatches(Pattern pattern, String a, String b) {
        return matches(pattern, a).equals(matches(pattern, b));
    }

    private static List<String> matches(Pattern pattern, String text) {
        List<String> found = new ArrayList<>();
        var matcher = pattern.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group().toLowerCase());
        }
        return found;
    }

    static int editDistance(String a, String b) {
        int[] x = a.codePoints().toArray();
        int[] y = b.codePoints().toArray();
        int[] previous = new int[y.length + 1];
        int[] current = new int[y.length + 1];
        for (int j = 0; j <= y.length; j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= x.length; i++) {
            current[0] = i;
            for (int j = 1; j <= y.length; j++) {
                int cost = x[i - 1] == y[j - 1] ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[y.length];
    }

    // ---------- 问卷信息和设置 ----------

    private void meta(Map<String, Object> before, Map<String, Object> after) {
        for (String field : List.of("title", "description")) {
            if (!Objects.equals(text(before.get(field)), text(after.get(field)))) {
                add(Level.SAFE, "meta", null, "问卷", "changed", "title".equals(field) ? "问卷标题改了" : "问卷说明改了", "只是展示文字",
                        List.of(new Detail(field, text(before.get(field)), text(after.get(field)))));
            }
        }
        if (!Objects.equals(text(before.get("kind")), text(after.get("kind")))) {
            add(Level.ATTENTION, "meta", null, "问卷", "changed", "问卷类型改了", "检查规则和专用页面会变，答卷本身不受影响",
                    List.of(new Detail("kind", text(before.get("kind")), text(after.get("kind")))));
        }
    }

    private void settings(Map<String, Object> before, Map<String, Object> after) {
        Set<String> keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String key : keys) {
            Object a = before.get(key);
            Object b = after.get(key);
            if (Objects.equals(a, b)) {
                continue;
            }
            Detail detail = new Detail(key, show(a), show(b));
            if ("anonymity".equals(key)) {
                add(Level.BREAKING, "settings", key, "对填写者的承诺", "changed",
                        "对填写者的承诺从“" + ANONYMITY.getOrDefault(text(a) == null ? "confidential" : text(a), show(a)) + "”改成“"
                                + ANONYMITY.getOrDefault(text(b) == null ? "confidential" : text(b), show(b)) + "”",
                        "前后答卷是在不同的承诺下收集的，不能合在一起报告", List.of(detail));
            } else if (SAFE_SETTINGS.contains(key)) {
                add(Level.SAFE, "settings", key, "外观和填写方式", "changed", "填写设置“" + key + "”改了", "只影响展示，不改变答案的含义", List.of(detail));
            } else {
                add(Level.ATTENTION, "settings", key, "问卷设置", "changed", "问卷设置“" + key + "”改了", "填写条件有变化，比如限时、回执码或 AI 功能", List.of(detail));
            }
        }
    }

    private void hiddenFields(List<Map<String, Object>> before, List<Map<String, Object>> after) {
        Map<String, Map<String, Object>> a = byId(before, "name");
        Map<String, Map<String, Object>> b = byId(after, "name");
        for (String name : union(a.keySet(), b.keySet())) {
            Map<String, Object> x = a.get(name);
            Map<String, Object> y = b.get(name);
            if (x == null) {
                add(Level.ATTENTION, "hidden", name, name, "added", "新增隐藏字段“" + name + "”", "旧答卷没有这个字段", List.of());
            } else if (y == null) {
                add(Level.ATTENTION, "hidden", name, name, "removed", "删除隐藏字段“" + name + "”", "新答卷不再记录这个字段", List.of());
            } else if (!x.equals(y)) {
                add(Level.ATTENTION, "hidden", name, name, "changed", "隐藏字段“" + name + "”的来源或默认值改了", "字段的取值方式变了", details(x, y, Set.of("source", "default")));
            }
        }
    }

    private void variables(List<Map<String, Object>> before, List<Map<String, Object>> after) {
        Map<String, Map<String, Object>> a = byId(before, "name");
        Map<String, Map<String, Object>> b = byId(after, "name");
        for (String name : union(a.keySet(), b.keySet())) {
            Map<String, Object> x = a.get(name);
            Map<String, Object> y = b.get(name);
            if (x == null) {
                add(Level.ATTENTION, "variable", name, name, "added", "新增计算变量“" + name + "”", "旧答卷没有这个计算结果", List.of());
            } else if (y == null) {
                add(Level.ATTENTION, "variable", name, name, "removed", "删除计算变量“" + name + "”", "新答卷不再计算它", List.of());
            } else {
                if (!Objects.equals(x.get("expr"), y.get("expr")) || !Objects.equals(x.get("type"), y.get("type"))) {
                    add(Level.BREAKING, "variable", name, name, "changed", "计算变量“" + name + "”的算法改了", "前后算出的分数不能直接比较",
                            details(x, y, Set.of("expr", "type")));
                }
                if (!Objects.equals(x.get("label"), y.get("label"))) {
                    add(Level.SAFE, "variable", name, name, "changed", "计算变量“" + name + "”的显示名称改了", "只是展示文字", details(x, y, Set.of("label")));
                }
            }
        }
    }

    private void researchQuestions(List<Map<String, Object>> before, List<Map<String, Object>> after) {
        Map<String, Map<String, Object>> a = byId(before, "id");
        Map<String, Map<String, Object>> b = byId(after, "id");
        for (String id : union(a.keySet(), b.keySet())) {
            Map<String, Object> x = a.get(id);
            Map<String, Object> y = b.get(id);
            if (Objects.equals(x, y)) {
                continue;
            }
            String label = text((y != null ? y : x).get("text"));
            String kind = x == null ? "added" : y == null ? "removed" : "changed";
            boolean plansChanged = x != null && y != null && !Objects.equals(x.get("analyses"), y.get("analyses"));
            String summary = switch (kind) {
                case "added" -> "新增研究问题";
                case "removed" -> "删除研究问题";
                default -> plansChanged ? "研究问题的计划分析改了" : "研究问题改了";
            };
            // RES-06：计划分析改动不影响答卷，但发布时已有答卷的话，报告会把改动后的分析标为“不是预先计划”
            String reason = plansChanged ? "不改变答卷；如果已经收到答卷，报告会标出改动后的分析不是预先计划的" : "研究问题是分析时的说明，不改变答卷";
            add(Level.SAFE, "rq", id, label == null ? id : label, kind, summary, reason,
                    x != null && y != null ? details(x, y, Set.of("text", "analysisPlan", "analyses")) : List.of());
        }
    }

    // ---------- 题组和题目 ----------

    private record Placed(Map<String, Object> item, String block) {}

    private void blocksAndItems(Map<String, Object> before, Map<String, Object> after) {
        List<Map<String, Object>> blocksBefore = list(before.get("blocks"));
        List<Map<String, Object>> blocksAfter = list(after.get("blocks"));
        Map<String, Map<String, Object>> a = byId(blocksBefore, "id");
        Map<String, Map<String, Object>> b = byId(blocksAfter, "id");
        for (String id : union(a.keySet(), b.keySet())) {
            Map<String, Object> x = a.get(id);
            Map<String, Object> y = b.get(id);
            String label = blockLabel(y != null ? y : x);
            if (x == null) {
                add(Level.SAFE, "block", id, label, "added", "新增题组“" + label + "”", "题组里的题单独列出", List.of());
                continue;
            }
            if (y == null) {
                add(Level.SAFE, "block", id, label, "removed", "删除题组“" + label + "”", "题组里的题单独列出", List.of());
                continue;
            }
            if (!Objects.equals(text(x.get("title")), text(y.get("title")))) {
                add(Level.SAFE, "block", id, label, "changed", "题组标题改了", "只是展示文字", details(x, y, Set.of("title")));
            }
            if (!Objects.equals(text(x.get("visibleIf")), text(y.get("visibleIf")))) {
                add(Level.BREAKING, "block", id, label, "changed", "题组“" + label + "”的显示条件改了", "回答这组题的人群变了", details(x, y, Set.of("visibleIf")));
            }
            if (!Objects.equals(x.get("pickItems"), y.get("pickItems"))) {
                add(Level.BREAKING, "block", id, label, "changed", "题组“" + label + "”每人抽几题改了", "每个人看到的题不同，各题的回答人数会变", details(x, y, Set.of("pickItems")));
            }
            if (!Objects.equals(Boolean.TRUE.equals(x.get("shuffleItems")), Boolean.TRUE.equals(y.get("shuffleItems")))) {
                add(Level.ATTENTION, "block", id, label, "changed", "题组“" + label + "”是否打乱题序改了", "题序会影响回答", details(x, y, Set.of("shuffleItems")));
            }
        }

        Map<String, Placed> itemsBefore = items(blocksBefore);
        Map<String, Placed> itemsAfter = items(blocksAfter);
        for (String id : union(itemsBefore.keySet(), itemsAfter.keySet())) {
            Placed x = itemsBefore.get(id);
            Placed y = itemsAfter.get(id);
            if (x == null) {
                Map<String, Object> item = y.item();
                if (answerable(item)) {
                    add(Level.ATTENTION, "item", id, itemLabel(item), "added", "新增题目“" + itemLabel(item) + "”", "旧版本的答卷这题为空", List.of());
                } else {
                    add(Level.SAFE, "item", id, itemLabel(item), "added", "新增说明文字", "不需要作答", List.of());
                }
            } else if (y == null) {
                Map<String, Object> item = x.item();
                if (answerable(item)) {
                    add(Level.BREAKING, "item", id, itemLabel(item), "removed", "删除题目“" + itemLabel(item) + "”", "这题已有的答案在新版本里没有对应，新答卷这题为空", List.of());
                } else {
                    add(Level.SAFE, "item", id, itemLabel(item), "removed", "删除说明文字", "不需要作答", List.of());
                }
            } else {
                item(id, x, y, a, b);
            }
        }
        itemOrder(blocksBefore, blocksAfter, itemsBefore, itemsAfter);
    }

    private void item(String id, Placed before, Placed after, Map<String, Map<String, Object>> blocksBefore, Map<String, Map<String, Object>> blocksAfter) {
        Map<String, Object> x = before.item();
        Map<String, Object> y = after.item();
        String label = itemLabel(y);
        boolean scaleItem = "scale".equals(map(x.get("origin")).get("type"));

        if (!Objects.equals(x.get("type"), y.get("type"))) {
            add(Level.BREAKING, "item", id, label, "changed", "“" + label + "”的题型改了", "答案的形式变了，前后答卷不能合在一起统计", details(x, y, Set.of("type")));
        }
        if (!Objects.equals(x.get("code"), y.get("code"))) {
            add(Level.BREAKING, "item", id, label, "changed", "“" + label + "”的变量名改了", "导出的列名和引用它的表达式都会变", details(x, y, Set.of("code")));
        }
        if (!Objects.equals(text(x.get("title")), text(y.get("title")))) {
            Detail detail = new Detail("title", text(x.get("title")), text(y.get("title")));
            if (scaleItem) {
                add(Level.BREAKING, "item", id, label, "changed", "改动了量表原题“" + label + "”", "量表会降级为参照框架，不能再按原量表计分和报告（SCL-06）", List.of(detail));
            } else if (isTypoFix(text(x.get("title")), text(y.get("title")))) {
                add(Level.SAFE, "item", id, label, "changed", "“" + label + "”的题干改了错字", "只差一两个字，否定词和数字都没变", List.of(detail));
            } else {
                add(Level.ATTENTION, "item", id, label, "changed", "“" + label + "”的题干改写了", "措辞变了，前后的答案不完全可比", List.of(detail));
            }
        }
        for (String field : List.of("description", "whyAsked")) {
            if (!Objects.equals(text(x.get(field)), text(y.get(field)))) {
                add(Level.SAFE, "item", id, label, "changed", "“" + label + "”的说明改了", "只是展示文字", details(x, y, Set.of(field)));
            }
        }
        if (!Objects.equals(Boolean.TRUE.equals(x.get("required")), Boolean.TRUE.equals(y.get("required")))
                || !Objects.equals(text(x.get("requiredIf")), text(y.get("requiredIf")))) {
            add(Level.ATTENTION, "item", id, label, "changed", "“" + label + "”是否必答改了", "缺失率会变", details(x, y, Set.of("required", "requiredIf")));
        }
        if (!Objects.equals(text(x.get("visibleIf")), text(y.get("visibleIf"))) || !Objects.equals(text(x.get("enableIf")), text(y.get("enableIf")))
                || !Objects.equals(x.get("jumps"), y.get("jumps"))) {
            add(Level.BREAKING, "item", id, label, "changed", "“" + label + "”的显示条件或跳转改了", "回答这题、走到后面题目的人群变了",
                    details(x, y, Set.of("visibleIf", "enableIf", "jumps")));
        }
        if (!Objects.equals(x.get("validations"), y.get("validations"))) {
            add(Level.ATTENTION, "item", id, label, "changed", "“" + label + "”的校验规则改了", "能填的答案范围变了", details(x, y, Set.of("validations")));
        }
        if (!Objects.equals(x.get("tags"), y.get("tags"))) {
            add(Level.ATTENTION, "item", id, label, "changed", "“" + label + "”的标记改了", "注意力检查、背景题这类标记会影响质量标记和分析分组", details(x, y, Set.of("tags")));
        }
        if (!Objects.equals(x.get("rq"), y.get("rq")) || !Objects.equals(x.get("classification"), y.get("classification"))) {
            add(Level.SAFE, "item", id, label, "changed", "“" + label + "”挂靠的研究问题或归类改了", "分析时的说明，不改变答卷", details(x, y, Set.of("rq", "classification")));
        }
        props(id, label, scaleItem, map(x.get("props")), map(y.get("props")));
        if (!Objects.equals(before.block(), after.block())) {
            add(Level.ATTENTION, "item", id, label, "moved", "“" + label + "”从题组“" + blockLabel(blocksBefore.get(before.block())) + "”移到了“"
                    + blockLabel(blocksAfter.get(after.block())) + "”", "题目的位置和前后文变了", List.of());
        }
    }

    private void props(String id, String label, boolean scaleItem, Map<String, Object> before, Map<String, Object> after) {
        for (String key : union(before.keySet(), after.keySet())) {
            Object a = before.get(key);
            Object b = after.get(key);
            if (Objects.equals(a, b)) {
                continue;
            }
            if (OPTION_PROPS.contains(key)) {
                options(id, label, scaleItem, "choices".equals(key) ? "选项" : "列", list(a), list(b), true);
            } else if ("rows".equals(key)) {
                options(id, label, scaleItem, "行", list(a), list(b), false);
            } else if (SCALE_SIZE_PROPS.contains(key)) {
                add(Level.BREAKING, "item", id, label, "changed", "“" + label + "”的等级数从 " + show(a) + " 改成 " + show(b), "分值范围变了，前后分数不能直接比较",
                        List.of(new Detail(key, show(a), show(b))));
            } else if (ANCHOR_PROPS.contains(key)) {
                boolean typo = isTypoFix(text(a), text(b));
                add(scaleItem ? Level.BREAKING : typo ? Level.SAFE : Level.ATTENTION, "item", id, label, "changed", "“" + label + "”两端的说明改了",
                        scaleItem ? "改动了量表原题的选项说明" : typo ? "只差一两个字" : "选项的含义可能变了", List.of(new Detail(key, show(a), show(b))));
            } else if (SAFE_PROPS.contains(key)) {
                add(Level.SAFE, "item", id, label, "changed", "“" + label + "”的输入提示改了", "只是展示文字", List.of(new Detail(key, show(a), show(b))));
            } else {
                add(Level.ATTENTION, "item", id, label, "changed", "“" + label + "”的设置“" + key + "”改了", "能填的答案或填写方式变了", List.of(new Detail(key, show(a), show(b))));
            }
        }
    }

    /**
     * 选项、矩阵的列（scored = true，带分值）和矩阵的行，按 value 对应。
     * 同一个 value 换了含义是最危险的改动：旧答卷里的值会被当成新选项读出来。
     */
    private void options(String id, String label, boolean scaleItem, String noun, List<Map<String, Object>> before, List<Map<String, Object>> after, boolean scored) {
        Map<String, Map<String, Object>> a = byId(before, "value");
        Map<String, Map<String, Object>> b = byId(after, "value");
        for (String value : union(a.keySet(), b.keySet())) {
            Map<String, Object> x = a.get(value);
            Map<String, Object> y = b.get(value);
            if (x == null) {
                add(scaleItem ? Level.BREAKING : Level.ATTENTION, "item", id, label, "changed", "“" + label + "”新增" + noun + "“" + text(y.get("label")) + "”",
                        scaleItem ? "改动了量表原题的选项" : "旧答卷不可能选到它，分布会变", List.of(new Detail(noun, null, text(y.get("label")))));
                continue;
            }
            if (y == null) {
                add(Level.BREAKING, "item", id, label, "changed", "“" + label + "”删除了" + noun + "“" + text(x.get("label")) + "”",
                        "已有答卷里选了它的答案在新版本里没有对应", List.of(new Detail(noun, text(x.get("label")), null)));
                continue;
            }
            String labelBefore = text(x.get("label"));
            String labelAfter = text(y.get("label"));
            if (!Objects.equals(labelBefore, labelAfter)) {
                Detail detail = new Detail(noun + " " + value, labelBefore, labelAfter);
                if (!scaleItem && isTypoFix(labelBefore, labelAfter)) {
                    add(Level.SAFE, "item", id, label, "changed", "“" + label + "”的" + noun + "“" + labelAfter + "”改了错字", "只差一两个字", List.of(detail));
                } else {
                    add(Level.BREAKING, "item", id, label, "changed", "“" + label + "”的" + noun + "“" + labelBefore + "”改成了“" + labelAfter + "”（值都是 " + value + "）",
                            "同一个值换了含义，旧答卷会被读成新的" + noun, List.of(detail));
                }
            }
            if (scored && !Objects.equals(number(x.get("score")), number(y.get("score")))) {
                add(Level.BREAKING, "item", id, label, "changed", "“" + label + "”的" + noun + "“" + labelAfter + "”分值从 " + show(x.get("score")) + " 改成 " + show(y.get("score")),
                        "计算变量和量表得分前后不一致", List.of(new Detail(noun + " " + value + " 分值", show(x.get("score")), show(y.get("score")))));
            }
            if (!Objects.equals(text(x.get("visibleIf")), text(y.get("visibleIf")))) {
                add(Level.BREAKING, "item", id, label, "changed", "“" + label + "”的" + noun + "“" + labelAfter + "”显示条件改了", "能看到这个选项的人群变了",
                        List.of(new Detail(noun + " " + value + " 显示条件", text(x.get("visibleIf")), text(y.get("visibleIf")))));
            }
            for (String flag : List.of("exclusive", "allowText")) {
                if (!Objects.equals(Boolean.TRUE.equals(x.get(flag)), Boolean.TRUE.equals(y.get(flag)))) {
                    add(Level.ATTENTION, "item", id, label, "changed", "“" + label + "”的" + noun + "“" + labelAfter + "”" + ("exclusive".equals(flag) ? "是否互斥" : "是否可填写文字") + "改了",
                            "能选的组合或补充内容变了", List.of(new Detail(noun + " " + value + " " + flag, show(x.get(flag)), show(y.get(flag)))));
                }
            }
        }
        List<String> orderBefore = before.stream().map(option -> String.valueOf(option.get("value"))).filter(b::containsKey).toList();
        List<String> orderAfter = after.stream().map(option -> String.valueOf(option.get("value"))).filter(a::containsKey).toList();
        if (!orderBefore.equals(orderAfter)) {
            add(Level.ATTENTION, "item", id, label, "moved", "“" + label + "”的" + noun + "顺序变了", "顺序会影响选择（首因效应）",
                    List.of(new Detail(noun + "顺序", String.join("、", orderBefore), String.join("、", orderAfter))));
        }
    }

    /** 两边都有、而且所在题组没变的题，相对顺序变了的标出来。用最长公共子序列找出最少的“挪动过”的题。 */
    private void itemOrder(List<Map<String, Object>> blocksBefore, List<Map<String, Object>> blocksAfter, Map<String, Placed> itemsBefore, Map<String, Placed> itemsAfter) {
        Map<String, Map<String, Object>> b = byId(blocksAfter, "id");
        for (Map<String, Object> block : blocksBefore) {
            String blockId = String.valueOf(block.get("id"));
            if (!b.containsKey(blockId)) {
                continue;
            }
            List<String> x = sameBlock(list(block.get("items")), blockId, itemsAfter);
            List<String> y = sameBlock(list(b.get(blockId).get("items")), blockId, itemsBefore);
            Set<String> kept = new HashSet<>(lcs(x, y));
            for (String id : y) {
                if (!kept.contains(id)) {
                    String label = itemLabel(itemsAfter.get(id).item());
                    add(Level.ATTENTION, "item", id, label, "moved", "“" + label + "”在题组里的顺序变了", "题序会影响回答", List.of());
                }
            }
        }
    }

    private static List<String> sameBlock(List<Map<String, Object>> items, String blockId, Map<String, Placed> other) {
        return items.stream().map(item -> String.valueOf(item.get("id")))
                .filter(id -> other.containsKey(id) && blockId.equals(other.get(id).block()))
                .toList();
    }

    // ---------- 流程 ----------

    private record FlowInfo(Map<String, Map<String, Object>> logic, Map<String, String> blockContext, List<String> blockOrder, List<String> endings) {}

    private void flow(List<Map<String, Object>> before, List<Map<String, Object>> after, Map<String, Map<String, Object>> blocksBefore, Map<String, Map<String, Object>> blocksAfter) {
        FlowInfo x = flowInfo(before);
        FlowInfo y = flowInfo(after);
        for (String id : union(x.logic().keySet(), y.logic().keySet())) {
            Map<String, Object> a = x.logic().get(id);
            Map<String, Object> b = y.logic().get(id);
            Map<String, Object> node = b != null ? b : a;
            String type = text(node.get("type"));
            String noun = switch (type) {
                case "branch" -> "分支";
                case "randomizer" -> "随机分组";
                default -> "赋值";
            };
            if (a == null || b == null) {
                add(Level.BREAKING, "flow", id, noun + " " + id, a == null ? "added" : "removed", (a == null ? "新增" : "删除") + noun + "“" + id + "”",
                        "randomizer".equals(type) ? "实验设计变了，组间比较要按版本分开" : "走到各个题组的人群变了", List.of());
                continue;
            }
            switch (type) {
                case "branch" -> {
                    if (!Objects.equals(text(a.get("when")), text(b.get("when")))) {
                        add(Level.BREAKING, "flow", id, "分支 " + id, "changed", "分支“" + id + "”的条件改了", "走到各个题组的人群变了", details(a, b, Set.of("when")));
                    }
                }
                case "randomizer" -> randomizer(id, a, b);
                default -> {
                    if (!Objects.equals(a.get("name"), b.get("name")) || !Objects.equals(text(a.get("value")), text(b.get("value")))) {
                        add(Level.BREAKING, "flow", id, "赋值 " + id, "changed", "赋值“" + id + "”改了", "流程里算出的值变了", details(a, b, Set.of("name", "value")));
                    }
                }
            }
        }
        for (String block : union(x.blockContext().keySet(), y.blockContext().keySet())) {
            String a = x.blockContext().get(block);
            String b = y.blockContext().get(block);
            if (a != null && b != null && !a.equals(b)) {
                String label = blockLabel(blocksAfter.getOrDefault(block, blocksBefore.get(block)));
                add(Level.BREAKING, "flow", block, label, "moved", "题组“" + label + "”在流程里的位置变了", "现在走到这个题组的条件不同了",
                        List.of(new Detail("位置", context(a), context(b))));
            }
        }
        List<String> orderBefore = x.blockOrder().stream().filter(id -> y.blockContext().containsKey(id) && Objects.equals(x.blockContext().get(id), y.blockContext().get(id))).toList();
        List<String> orderAfter = y.blockOrder().stream().filter(id -> x.blockContext().containsKey(id) && Objects.equals(x.blockContext().get(id), y.blockContext().get(id))).toList();
        Set<String> kept = new HashSet<>(lcs(orderBefore, orderAfter));
        for (String id : orderAfter) {
            if (!kept.contains(id)) {
                String label = blockLabel(blocksAfter.get(id));
                add(Level.ATTENTION, "flow", id, label, "moved", "题组“" + label + "”的先后顺序变了", "前面的题会影响后面的回答", List.of());
            }
        }
        if (!x.endings().equals(y.endings())) {
            add(Level.SAFE, "flow", null, "流程", "changed", "流程走到的结束页改了", "结束页只影响填写者看到的文字",
                    List.of(new Detail("结束页", String.join("、", x.endings()), String.join("、", y.endings()))));
        }
    }

    private void randomizer(String id, Map<String, Object> a, Map<String, Object> b) {
        Map<String, Map<String, Object>> armsA = byId(list(a.get("arms")), "value");
        Map<String, Map<String, Object>> armsB = byId(list(b.get("arms")), "value");
        boolean design = !Objects.equals(a.get("mode"), b.get("mode")) || !Objects.equals(a.get("balance"), b.get("balance"))
                || !Objects.equals(a.get("saveAs"), b.get("saveAs")) || !armsA.keySet().equals(armsB.keySet());
        boolean labels = false;
        for (String value : armsA.keySet()) {
            Map<String, Object> x = armsA.get(value);
            Map<String, Object> y = armsB.get(value);
            if (y == null) {
                continue;
            }
            design |= !Objects.equals(number(x.get("weight")), number(y.get("weight")));
            labels |= !Objects.equals(text(x.get("label")), text(y.get("label")));
        }
        if (design) {
            add(Level.BREAKING, "flow", id, "随机分组 " + id, "changed", "随机分组“" + id + "”的设计改了", "组别、权重或分配方式变了，组间比较要按版本分开",
                    List.of(new Detail("组别", String.join("、", armsA.keySet()), String.join("、", armsB.keySet()))));
        } else if (labels) {
            add(Level.SAFE, "flow", id, "随机分组 " + id, "changed", "随机分组“" + id + "”的组名改了", "组别的值没变，只是显示名称", List.of());
        }
    }

    private static FlowInfo flowInfo(List<Map<String, Object>> flow) {
        Map<String, Map<String, Object>> logic = new LinkedHashMap<>();
        Map<String, String> context = new LinkedHashMap<>();
        List<String> order = new ArrayList<>();
        List<String> endings = new ArrayList<>();
        walk(flow, "", logic, context, order, endings);
        return new FlowInfo(logic, context, order, endings);
    }

    private static void walk(List<Map<String, Object>> flow, String path, Map<String, Map<String, Object>> logic, Map<String, String> context,
                             List<String> order, List<String> endings) {
        for (Map<String, Object> node : flow) {
            String type = text(node.get("type"));
            if (type == null) {
                continue;
            }
            switch (type) {
                case "block" -> {
                    String block = text(node.get("block"));
                    context.putIfAbsent(block, path);
                    order.add(block);
                }
                case "branch" -> {
                    String id = text(node.get("id"));
                    logic.put(id, node);
                    walk(list(node.get("then")), path + "/branch:" + id + ":then", logic, context, order, endings);
                    walk(list(node.get("else")), path + "/branch:" + id + ":else", logic, context, order, endings);
                }
                case "randomizer" -> {
                    String id = text(node.get("id"));
                    logic.put(id, node);
                    for (Map<String, Object> arm : list(node.get("arms"))) {
                        walk(list(arm.get("flow")), path + "/randomizer:" + id + ":" + arm.get("value"), logic, context, order, endings);
                    }
                }
                case "set" -> logic.put(text(node.get("id")), node);
                case "end" -> endings.add(path + ">" + node.get("ending"));
                default -> {
                }
            }
        }
    }

    /** 把内部的位置路径写成人能读的话：“顶层”“分支 f1 的‘是’一侧”。 */
    private static String context(String path) {
        if (path.isEmpty()) {
            return "流程顶层";
        }
        List<String> parts = new ArrayList<>();
        for (String segment : path.substring(1).split("/")) {
            String[] piece = segment.split(":", 3);
            if ("branch".equals(piece[0])) {
                parts.add("分支 " + piece[1] + " 的“" + ("then".equals(piece[2]) ? "是" : "否") + "”一侧");
            } else {
                parts.add("随机分组 " + piece[1] + " 的 " + piece[2] + " 组");
            }
        }
        return String.join(" → ", parts);
    }

    private void endings(List<Map<String, Object>> before, List<Map<String, Object>> after) {
        Map<String, Map<String, Object>> a = byId(before, "id");
        Map<String, Map<String, Object>> b = byId(after, "id");
        for (String id : union(a.keySet(), b.keySet())) {
            Map<String, Object> x = a.get(id);
            Map<String, Object> y = b.get(id);
            if (Objects.equals(x, y)) {
                continue;
            }
            String label = text((y != null ? y : x).get("title"));
            String kind = x == null ? "added" : y == null ? "removed" : "changed";
            String summary = switch (kind) {
                case "added" -> "新增结束页“" + label + "”";
                case "removed" -> "删除结束页“" + label + "”";
                default -> "结束页“" + label + "”改了";
            };
            add(Level.SAFE, "ending", id, label, kind, summary, "结束页只影响填写者看到的文字", x != null && y != null ? details(x, y, Set.of("title", "body", "redirectUrl")) : List.of());
        }
    }

    // ---------- 工具 ----------

    private void add(Level level, String target, String id, String label, String kind, String summary, String reason, List<Detail> details) {
        changes.add(new Change(level, target, id, label, kind, summary, reason, List.copyOf(details)));
    }

    private static List<Detail> details(Map<String, Object> before, Map<String, Object> after, Set<String> fields) {
        List<Detail> details = new ArrayList<>();
        for (String field : fields.stream().sorted().toList()) {
            if (!Objects.equals(before.get(field), after.get(field))) {
                details.add(new Detail(field, show(before.get(field)), show(after.get(field))));
            }
        }
        return details;
    }

    private static Map<String, Placed> items(List<Map<String, Object>> blocks) {
        Map<String, Placed> items = new LinkedHashMap<>();
        for (Map<String, Object> block : blocks) {
            String blockId = String.valueOf(block.get("id"));
            for (Map<String, Object> item : list(block.get("items"))) {
                items.putIfAbsent(String.valueOf(item.get("id")), new Placed(item, blockId));
            }
        }
        return items;
    }

    private static boolean answerable(Map<String, Object> item) {
        return TYPES.find(text(item.get("type"))).map(QuestionType::answerable).orElse(true);
    }

    private static String itemLabel(Map<String, Object> item) {
        String title = text(item.get("title"));
        String fallback = text(item.get("code")) != null ? text(item.get("code")) : String.valueOf(item.get("id"));
        return shorten(title == null || title.isBlank() ? fallback : title);
    }

    private static String blockLabel(Map<String, Object> block) {
        if (block == null) {
            return "（已删除）";
        }
        String title = text(block.get("title"));
        return shorten(title == null || title.isBlank() ? String.valueOf(block.get("id")) : title);
    }

    private static String shorten(String text) {
        String clean = text.strip().replaceAll("\\s+", " ");
        return clean.codePointCount(0, clean.length()) <= 30 ? clean : clean.substring(0, clean.offsetByCodePoints(0, 29)) + "…";
    }

    private static Map<String, Map<String, Object>> byId(List<Map<String, Object>> list, String key) {
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Map<String, Object> entry : list) {
            byId.putIfAbsent(String.valueOf(entry.get(key)), entry);
        }
        return byId;
    }

    /** 先按前一版的顺序，再补上新增的，保证输出顺序稳定。 */
    private static List<String> union(Collection<String> before, Collection<String> after) {
        LinkedHashSet<String> all = new LinkedHashSet<>(before);
        all.addAll(after);
        return List.copyOf(all);
    }

    private static List<String> lcs(List<String> a, List<String> b) {
        int[][] length = new int[a.size() + 1][b.size() + 1];
        for (int i = a.size() - 1; i >= 0; i--) {
            for (int j = b.size() - 1; j >= 0; j--) {
                length[i][j] = a.get(i).equals(b.get(j)) ? length[i + 1][j + 1] + 1 : Math.max(length[i + 1][j], length[i][j + 1]);
            }
        }
        List<String> common = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < a.size() && j < b.size()) {
            if (a.get(i).equals(b.get(j))) {
                common.add(a.get(i));
                i++;
                j++;
            } else if (length[i + 1][j] >= length[i][j + 1]) {
                i++;
            } else {
                j++;
            }
        }
        return common;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> maps = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                maps.add((Map<String, Object>) map);
            }
        }
        return maps;
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static Double number(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private static String show(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue())) {
            return String.valueOf(number.longValue());
        }
        return String.valueOf(value);
    }
}
