package com.wenqu.core.compiler;

import com.wenqu.core.compiler.CfgNode.Kind;
import com.wenqu.core.compiler.CompileReport.PathSummary;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * CHK-12、CHK-13：枚举路径并估算耗时。先走负担大的分支，路径过多被截断时留下的是负担最重的部分。
 *
 * <p>最短耗时只算一定会出现的题，选填题只算读题；最长耗时把所有题都算上。
 */
final class PathAnalyzer {

    private static final Pattern TAGS = Pattern.compile("<[^>]+>");

    record Result(List<PathSummary> paths, boolean truncated) {
    }

    private record Cost(double min, double max, int answerable) {
    }

    private record Draft(String label, int items, double min, double max, List<String> nodes) {
    }

    private final CompileContext context;
    private final Map<CfgNode, Double> heaviest = new HashMap<>();
    private final List<Draft> drafts = new ArrayList<>();
    private boolean truncated;

    PathAnalyzer(CompileContext context) {
        this.context = context;
    }

    Result run() {
        if (context.graph.entry() == null || !context.graph.backEdges().isEmpty()) {
            return new Result(List.of(), false);
        }
        walk(context.graph.node(context.graph.entry()), new ArrayList<>(), new ArrayList<>(), 0, 0, 0);
        drafts.sort(Comparator.comparingDouble(Draft::max).reversed());
        List<PathSummary> summaries = new ArrayList<>();
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            summaries.add(new PathSummary("p" + (i + 1), draft.label(), draft.items(), (int) Math.round(draft.min()), (int) Math.round(draft.max()), draft.nodes()));
        }
        return new Result(summaries, truncated);
    }

    private void walk(CfgNode node, List<String> labels, List<String> nodes, int items, double min, double max) {
        if (drafts.size() >= context.options.maxPaths()) {
            truncated = true;
            return;
        }
        int nodeMark = nodes.size();
        addBlock(node, nodes);
        Cost cost = cost(node);
        int nextItems = items + cost.answerable();
        double nextMin = min + cost.min();
        double nextMax = max + cost.max();
        if (node.kind == Kind.END) {
            nodes.add(node.ending.id());
        }
        List<CfgNode.Edge> edges = new ArrayList<>(node.edges);
        edges.sort(Comparator.comparingDouble((CfgNode.Edge edge) -> edge.to() == null ? 0 : heaviestFrom(context.graph.node(edge.to()))).reversed());
        boolean live = edges.stream().anyMatch(edge -> edge.to() != null);
        if (!live) {
            drafts.add(new Draft(String.join(" · ", labels), nextItems, nextMin, nextMax, List.copyOf(nodes)));
        }
        for (CfgNode.Edge edge : edges) {
            if (edge.to() == null) {
                continue;
            }
            if (edge.label() != null) {
                labels.add(edge.label());
            }
            walk(context.graph.node(edge.to()), labels, nodes, nextItems, nextMin, nextMax);
            if (edge.label() != null) {
                labels.remove(labels.size() - 1);
            }
        }
        while (nodes.size() > nodeMark) {
            nodes.remove(nodes.size() - 1);
        }
    }

    private static void addBlock(CfgNode node, List<String> nodes) {
        if ((node.kind == Kind.BLOCK || node.kind == Kind.ITEM) && (nodes.isEmpty() || !nodes.get(nodes.size() - 1).equals(node.block.id()))) {
            nodes.add(node.block.id());
        }
    }

    private double heaviestFrom(CfgNode node) {
        Double known = heaviest.get(node);
        if (known != null) {
            return known;
        }
        double best = 0;
        for (CfgNode.Edge edge : node.edges) {
            if (edge.to() != null) {
                best = Math.max(best, heaviestFrom(context.graph.node(edge.to())));
            }
        }
        double total = cost(node).max() + best;
        heaviest.put(node, total);
        return total;
    }

    private Cost cost(CfgNode node) {
        if (node.kind != Kind.ITEM) {
            return new Cost(0, 0, 0);
        }
        Item item = node.item;
        var type = context.typeOf(item);
        if (type.isEmpty()) {
            return new Cost(0, 0, 0);
        }
        QuestionType questionType = type.get();
        double read = readingSeconds(item);
        double answer = questionType.answerSeconds(item.props(), context.options.timing());
        double max = read + answer;
        double min;
        if (item.visibleIf() != null || node.conditionalBlock) {
            min = 0;
        } else {
            min = item.required() ? max : read;
        }
        return new Cost(min, max, questionType.answerable() ? 1 : 0);
    }

    private double readingSeconds(Item item) {
        String text = (item.title() == null ? "" : item.title()) + (item.description() == null ? "" : item.description());
        String plain = TAGS.matcher(text).replaceAll("");
        return plain.codePointCount(0, plain.length()) / context.options.timing().charsPerSecond();
    }
}
