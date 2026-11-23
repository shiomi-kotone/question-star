package com.wenqu.core.stats;

import com.wenqu.core.runtime.SurveyWalker;
import com.wenqu.core.runtime.SurveyWalker.Step;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 水流图（ANA-18）和流失分析（ANA-11）：把每份答卷按发布快照重放成轨迹，汇总到流程图的节点和连线上。
 *
 * <p>答卷按 {@link ResponseOutcome} 分四类：完成、拒绝知情同意、填写中（不算流失）、流失，和回收概览同一套规则。
 * 无效、撤回和测试答卷由调用方排除，传进来也会被忽略。
 *
 * <p>没提交的答卷，walker 仍会一直走到结束页，所以要截断：最后一道“可见且有答案”的题之后的第一道可见题是停留题，
 * 轨迹截到停留题为止。一题都没答时停留题是第一道可见题；答完了最后一道可见题却没提交时没有停留题，记为“答完这一页没提交”。
 */
public final class FlowStream {

    public static final int ACTIVE_WINDOW_MINUTES = ResponseOutcome.ACTIVE_WINDOW_MINUTES;

    private static final Set<String> FLOW_KINDS = Set.of("block", "branch", "randomizer", "set", "end");

    private final Clock clock;

    public FlowStream(Clock clock) {
        this.clock = clock;
    }

    /** 一份答卷里水流图需要的字段。ending 是提交时存下的结束页，updatedAt 是最后一次保存的时间。 */
    public record Response(String state, Map<String, Object> answers, Map<String, Object> hidden, Map<String, Object> assignments, String ending, LocalDateTime updatedAt,
                           boolean screened) {
        public Response(String state, Map<String, Object> answers, Map<String, Object> hidden, Map<String, Object> assignments, String ending, LocalDateTime updatedAt) {
            this(state, answers, hidden, assignments, ending, updatedAt, false);
        }

    }

    /** 流程图节点。passed 是流经人数（题组含跳过），entered 和 skipped 只对题组有意义，arrived 只对结束页有意义。 */
    public record NodeStat(String kind, int passed, int entered, int skipped, int arrived, int left, int active) {
    }

    /** shown 是看到这道题的人数，left 是停在这道题离开的人数。 */
    public record ItemStat(String block, int shown, int left) {
    }

    /** 相邻两个流程节点之间的人数。via 是 flow（顺着流程）或 jump（题目跳转）。 */
    public record Transition(String from, String to, String via, int count) {
    }

    /** started = completed + declined + screened + dropped + active。mismatch 是重放的结束页和存下的不一致的完成答卷。 */
    public record Totals(int started, int completed, int declined, int screened, int dropped, int active, int mismatch) {
    }

    /** nodes 以节点编号为键，items 以题目 id 为键，blockExits 以题组 id 为键（答完这一页没提交的人数）。 */
    public record Result(Totals totals, Map<String, NodeStat> nodes, Map<String, ItemStat> items, Map<String, Integer> blockExits, List<Transition> transitions, int activeWindowMinutes) {
    }

    public Result analyze(Map<String, Object> compiled, SurveyDefinition definition, List<Response> responses) {
        return new Run(compiled, definition).execute(responses);
    }

    private static final class NodeCount {
        final String kind;
        int passed;
        int entered;
        int skipped;
        int arrived;
        int left;
        int active;

        NodeCount(String kind) {
            this.kind = kind;
        }
    }

    private static final class ItemCount {
        final String block;
        int shown;
        int left;

        ItemCount(String block) {
            this.block = block;
        }
    }

    private record Edge(String from, String to, String via) {
    }

    /** 截断后的一条轨迹，以及停在哪里：停留题，或者答完了哪一个题组。 */
    private record Trail(List<Step> steps, String stayItem, String stayBlock, boolean afterLast) {
    }

    private final class Run {
        private final Map<String, Object> compiled;
        private final Map<String, Map<String, Object>> nodes;
        private final Map<String, Map<String, Object>> symbols;
        private final Map<String, Map<String, Object>> itemsInfo;
        private final List<String> consentCodes = new ArrayList<>();
        private final Map<String, NodeCount> nodeCounts = new LinkedHashMap<>();
        private final Map<String, ItemCount> itemCounts = new LinkedHashMap<>();
        private final Map<String, Integer> blockExits = new LinkedHashMap<>();
        private final Map<Edge, Integer> edges = new LinkedHashMap<>();
        private int completed;
        private int declined;
        private int screened;
        private int dropped;
        private int active;
        private int mismatch;

        @SuppressWarnings("unchecked")
        Run(Map<String, Object> compiled, SurveyDefinition definition) {
            this.compiled = compiled;
            this.nodes = (Map<String, Map<String, Object>>) compiled.get("nodes");
            this.symbols = (Map<String, Map<String, Object>>) compiled.get("symbols");
            this.itemsInfo = (Map<String, Map<String, Object>>) compiled.get("items");
            nodes.forEach((id, node) -> {
                String kind = (String) node.get("kind");
                if (FLOW_KINDS.contains(kind)) {
                    nodeCounts.put(id, new NodeCount(kind));
                }
            });
            for (Block block : definition.blocks()) {
                blockExits.put(block.id(), 0);
                for (Item item : block.items()) {
                    itemCounts.put(item.id(), new ItemCount(block.id()));
                    if ("consent".equals(item.type()) && item.code() != null) {
                        consentCodes.add(item.code());
                    }
                }
            }
        }

        Result execute(List<Response> responses) {
            for (Response response : responses) {
                ResponseOutcome kind = classify(response);
                if (kind != null) {
                    add(response, kind);
                }
            }
            Map<String, NodeStat> nodeStats = new LinkedHashMap<>();
            nodeCounts.forEach((id, count) -> nodeStats.put(id,
                    new NodeStat(count.kind, count.passed, count.entered, count.skipped, count.arrived, count.left, count.active)));
            Map<String, ItemStat> itemStats = new LinkedHashMap<>();
            itemCounts.forEach((id, count) -> itemStats.put(id, new ItemStat(count.block, count.shown, count.left)));
            List<Transition> transitions = new ArrayList<>();
            edges.forEach((edge, count) -> transitions.add(new Transition(edge.from(), edge.to(), edge.via(), count)));
            Totals totals = new Totals(completed + declined + screened + dropped + active, completed, declined, screened, dropped, active, mismatch);
            return new Result(totals, nodeStats, itemStats, blockExits, transitions, ACTIVE_WINDOW_MINUTES);
        }

        private ResponseOutcome classify(Response response) {
            return ResponseOutcome.classify(response.state(), response.ending(), response.updatedAt(), LocalDateTime.now(clock), response.screened());
        }

        private void add(Response response, ResponseOutcome kind) {
            switch (kind) {
                case COMPLETED -> {
                    completed++;
                    SurveyWalker.Result walk = replay(response, answersOf(response));
                    if (!Objects.equals(walk.ending(), response.ending())) {
                        mismatch++;
                    }
                    record(new Trail(walk.trace(), null, null, false), kind);
                }
                case DECLINED -> {
                    declined++;
                    // 拒绝的答卷答案已清空，按“每道知情同意题都选了不同意”重放。
                    Map<String, Object> answers = new LinkedHashMap<>();
                    consentCodes.forEach(code -> answers.put(code, false));
                    SurveyWalker.Result walk = replay(response, answers);
                    List<Step> steps = Objects.equals(walk.ending(), response.ending()) ? walk.trace() : untilFirstBlock(walk.trace());
                    record(new Trail(steps, null, null, false), kind);
                }
                case SCREENED -> {
                    screened++;
                    // 被配额筛掉的答卷答案不保留，只能画到第一个题组之前。
                    record(new Trail(untilFirstBlock(replay(response, Map.of()).trace()), null, null, false), kind);
                }
                case DROPPED, ACTIVE -> {
                    if (kind == ResponseOutcome.DROPPED) {
                        dropped++;
                    } else {
                        active++;
                    }
                    Map<String, Object> answers = answersOf(response);
                    // 随机分组走到时才分配（LOG-15）：还没分配的人停在随机分组前，不算进第一组。
                    record(truncate(replay(response, answers, true).trace(), answers), kind);
                }
            }
        }

        private SurveyWalker.Result replay(Response response, Map<String, Object> answers) {
            return replay(response, answers, false);
        }

        private SurveyWalker.Result replay(Response response, Map<String, Object> answers, boolean stopAtUnassigned) {
            return SurveyWalker.walk(compiled, new SurveyWalker.Input(answers, orEmpty(response.hidden()), orEmpty(response.assignments())), stopAtUnassigned);
        }

        private static Map<String, Object> answersOf(Response response) {
            return orEmpty(response.answers());
        }

        private static Map<String, Object> orEmpty(Map<String, Object> map) {
            return map == null ? Map.of() : map;
        }

        /** 拒绝的答卷重放对不上时，只确认它进入了第一个显示的题组。 */
        private List<Step> untilFirstBlock(List<Step> trace) {
            for (int i = 0; i < trace.size(); i++) {
                Step step = trace.get(i);
                if (step.shown() && "block".equals(kindOf(step.node()))) {
                    return trace.subList(0, i + 1);
                }
            }
            return List.of();
        }

        private Trail truncate(List<Step> trace, Map<String, Object> answers) {
            int lastAnswered = -1;
            for (int i = 0; i < trace.size(); i++) {
                Step step = trace.get(i);
                if (step.shown() && isItem(step) && answered(itemId(step), answers)) {
                    lastAnswered = i;
                }
            }
            int stay = -1;
            for (int i = lastAnswered + 1; i < trace.size(); i++) {
                Step step = trace.get(i);
                if (step.shown() && isItem(step)) {
                    stay = i;
                    break;
                }
            }
            if (stay >= 0) {
                String item = itemId(trace.get(stay));
                return new Trail(trace.subList(0, stay + 1), item, blockOf(item), false);
            }
            if (lastAnswered >= 0) {
                return new Trail(trace.subList(0, lastAnswered + 1), null, blockOf(itemId(trace.get(lastAnswered))), true);
            }
            // 一道可见题都没有：只去掉结束页，不归到任何题组。
            int end = trace.size();
            while (end > 0 && "end".equals(kindOf(trace.get(end - 1).node()))) {
                end--;
            }
            return new Trail(trace.subList(0, end), null, null, false);
        }

        private boolean answered(String itemId, Map<String, Object> answers) {
            Map<String, Object> info = itemsInfo.get(itemId);
            String code = info == null ? null : (String) info.get("code");
            if (code == null || !Boolean.TRUE.equals(info.get("answerable"))) {
                return false;
            }
            return SurveyWalker.normalize(answers.get(code), symbols.get(code)) != null;
        }

        private void record(Trail trail, ResponseOutcome kind) {
            Set<String> seenItems = new HashSet<>();
            List<Step> flow = new ArrayList<>();
            for (Step step : trail.steps()) {
                if (isItem(step)) {
                    String item = itemId(step);
                    if (step.shown() && seenItems.add(item) && itemCounts.containsKey(item)) {
                        itemCounts.get(item).shown++;
                    }
                } else if (nodeCounts.containsKey(step.node())) {
                    // 合并相邻的重复节点，保留第一次的 viaJump。
                    if (flow.isEmpty() || !flow.get(flow.size() - 1).node().equals(step.node())) {
                        flow.add(step);
                    }
                }
            }
            Set<String> seenNodes = new HashSet<>();
            for (int i = 0; i < flow.size(); i++) {
                Step step = flow.get(i);
                if (seenNodes.add(step.node())) {
                    NodeCount count = nodeCounts.get(step.node());
                    count.passed++;
                    if ("block".equals(count.kind)) {
                        if (step.shown()) {
                            count.entered++;
                        } else {
                            count.skipped++;
                        }
                    } else if ("end".equals(count.kind)) {
                        count.arrived++;
                    }
                }
                if (i > 0) {
                    edges.merge(new Edge(flow.get(i - 1).node(), step.node(), step.viaJump() ? "jump" : "flow"), 1, Integer::sum);
                }
            }
            if (trail.stayBlock() == null || (kind != ResponseOutcome.DROPPED && kind != ResponseOutcome.ACTIVE)) {
                return;
            }
            NodeCount block = nodeCounts.get("block:" + trail.stayBlock());
            if (kind == ResponseOutcome.ACTIVE) {
                if (block != null) {
                    block.active++;
                }
                return;
            }
            if (block != null) {
                block.left++;
            }
            if (trail.stayItem() != null) {
                ItemCount item = itemCounts.get(trail.stayItem());
                if (item != null) {
                    item.left++;
                }
            } else if (trail.afterLast()) {
                blockExits.merge(trail.stayBlock(), 1, Integer::sum);
            }
        }

        private String kindOf(String nodeId) {
            Map<String, Object> node = nodes.get(nodeId);
            return node == null ? null : (String) node.get("kind");
        }

        private static boolean isItem(Step step) {
            return step.node().startsWith("item:");
        }

        private static String itemId(Step step) {
            return step.node().substring("item:".length());
        }

        private String blockOf(String itemId) {
            Map<String, Object> info = itemsInfo.get(itemId);
            return info == null ? null : (String) info.get("block");
        }
    }
}
