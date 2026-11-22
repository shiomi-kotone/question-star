package com.wenqu.core.compiler;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 把 flow 树和题目上的 jumps 合并成的一张图，所有可达性和数据流分析都在这张图上做。 */
final class ControlFlowGraph {

    /** 从 from 指向 to 的边让图出现了环。 */
    record BackEdge(CfgNode from, CfgNode to) {
    }

    private final Map<String, CfgNode> nodes = new LinkedHashMap<>();
    private String entry;

    void add(CfgNode node) {
        nodes.put(node.id, node);
    }

    void setEntry(String entry) {
        this.entry = entry;
    }

    String entry() {
        return entry;
    }

    CfgNode node(String id) {
        return nodes.get(id);
    }

    boolean contains(String id) {
        return nodes.containsKey(id);
    }

    Collection<CfgNode> nodes() {
        return nodes.values();
    }

    Set<CfgNode> reachable() {
        Set<CfgNode> visited = new LinkedHashSet<>();
        Deque<CfgNode> stack = new ArrayDeque<>();
        if (entry != null) {
            stack.push(nodes.get(entry));
        }
        while (!stack.isEmpty()) {
            CfgNode node = stack.pop();
            if (!visited.add(node)) {
                continue;
            }
            for (CfgNode.Edge edge : node.edges) {
                if (edge.to() != null) {
                    stack.push(nodes.get(edge.to()));
                }
            }
        }
        return visited;
    }

    /** 深度优先找回边，每条回边对应一个循环。 */
    List<BackEdge> backEdges() {
        List<BackEdge> result = new ArrayList<>();
        if (entry != null) {
            visitForCycles(nodes.get(entry), new HashSet<>(), new HashSet<>(), result);
        }
        return result;
    }

    private void visitForCycles(CfgNode node, Set<CfgNode> done, Set<CfgNode> onStack, List<BackEdge> result) {
        done.add(node);
        onStack.add(node);
        for (CfgNode.Edge edge : node.edges) {
            if (edge.to() == null) {
                continue;
            }
            CfgNode target = nodes.get(edge.to());
            if (onStack.contains(target)) {
                result.add(new BackEdge(node, target));
            } else if (!done.contains(target)) {
                visitForCycles(target, done, onStack, result);
            }
        }
        onStack.remove(node);
    }

    /** 可达节点的拓扑序，只能在没有环的图上调用。 */
    List<CfgNode> topologicalOrder() {
        Map<CfgNode, Integer> incoming = new HashMap<>();
        Set<CfgNode> reachable = reachable();
        reachable.forEach(node -> incoming.put(node, 0));
        for (CfgNode node : reachable) {
            for (CfgNode.Edge edge : node.edges) {
                if (edge.to() != null) {
                    incoming.merge(nodes.get(edge.to()), 1, Integer::sum);
                }
            }
        }
        Deque<CfgNode> ready = new ArrayDeque<>();
        ready.add(nodes.get(entry));
        List<CfgNode> order = new ArrayList<>();
        while (!ready.isEmpty()) {
            CfgNode node = ready.poll();
            order.add(node);
            for (CfgNode.Edge edge : node.edges) {
                if (edge.to() == null) {
                    continue;
                }
                CfgNode target = nodes.get(edge.to());
                if (incoming.merge(target, -1, Integer::sum) == 0) {
                    ready.add(target);
                }
            }
        }
        return order;
    }
}
