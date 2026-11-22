package com.wenqu.core.runtime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 随机分组（LOG-15）。分组结果由服务端决定，前端只读取。
 *
 * <p>shuffle（打乱顺序）在开始作答时就定下，每个人都会看到全部分支，早定晚定都一样；
 * assign（分组）在填写者走到随机分组时才分配（{@link #assignOne}），没走到的人不占名额，
 * 按人数均衡时比较的是真正进入实验的人。
 */
public final class RandomAssigner {

    /** 已分配的人数：随机节点 id → 分组 value → 人数。走到时才分配，所以只数真正走到的人。 */
    public interface Counts {
        long of(String randomizerId, String armValue);
    }

    private final Random random;

    public RandomAssigner(Random random) {
        this.random = random;
    }

    /** 开始作答时只定下 shuffle 的顺序，assign 留到走到时再分配。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> assignShuffles(Map<String, Object> compiled) {
        Map<String, Object> assignments = new LinkedHashMap<>();
        Map<String, Map<String, Object>> nodes = (Map<String, Map<String, Object>>) compiled.get("nodes");
        for (Map<String, Object> node : nodes.values()) {
            if ("randomizer".equals(node.get("kind")) && "shuffle".equals(node.get("mode"))) {
                List<String> order = new ArrayList<>();
                ((List<Map<String, Object>>) node.get("arms")).forEach(arm -> order.add((String) arm.get("value")));
                Collections.shuffle(order, random);
                assignments.put((String) node.get("id"), order);
            }
        }
        return assignments;
    }

    /**
     * 填写者走到一个 assign 随机分组时，按它的均衡方式选一组。
     *
     * @param randomizerId 随机分组的节点编号（SurveyWalker.Result.pending）
     */
    @SuppressWarnings("unchecked")
    public String assignOne(Map<String, Object> compiled, String randomizerId, Counts counts) {
        Map<String, Map<String, Object>> nodes = (Map<String, Map<String, Object>>) compiled.get("nodes");
        for (Map<String, Object> node : nodes.values()) {
            if ("randomizer".equals(node.get("kind")) && randomizerId.equals(node.get("id"))) {
                return choose(randomizerId, (List<Map<String, Object>>) node.get("arms"), (String) node.get("balance"), counts);
            }
        }
        throw new IllegalArgumentException("没有这个随机分组：" + randomizerId);
    }

    /** 一次定下全部随机分组（shuffle 和 assign）。只给不按“走到时分配”的场合用，比如测试。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> assign(Map<String, Object> compiled, Counts counts) {
        Map<String, Object> assignments = new LinkedHashMap<>();
        Map<String, Map<String, Object>> nodes = (Map<String, Map<String, Object>>) compiled.get("nodes");
        for (Map<String, Object> node : nodes.values()) {
            if (!"randomizer".equals(node.get("kind"))) {
                continue;
            }
            String id = (String) node.get("id");
            List<Map<String, Object>> arms = (List<Map<String, Object>>) node.get("arms");
            if ("shuffle".equals(node.get("mode"))) {
                List<String> order = new ArrayList<>();
                arms.forEach(arm -> order.add((String) arm.get("value")));
                Collections.shuffle(order, random);
                assignments.put(id, order);
            } else {
                assignments.put(id, choose(id, arms, (String) node.get("balance"), counts));
            }
        }
        return assignments;
    }

    private String choose(String id, List<Map<String, Object>> arms, String balance, Counts counts) {
        return switch (balance) {
            case "weighted" -> weighted(arms);
            case "random" -> (String) arms.get(random.nextInt(arms.size())).get("value");
            default -> leastFilled(id, arms, counts);
        };
    }

    /** 人数最少的分组里随机选一个，保持各组均衡。 */
    private String leastFilled(String id, List<Map<String, Object>> arms, Counts counts) {
        long smallest = Long.MAX_VALUE;
        List<String> candidates = new ArrayList<>();
        for (Map<String, Object> arm : arms) {
            String value = (String) arm.get("value");
            long count = counts.of(id, value);
            if (count < smallest) {
                smallest = count;
                candidates.clear();
            }
            if (count == smallest) {
                candidates.add(value);
            }
        }
        return candidates.get(random.nextInt(candidates.size()));
    }

    private String weighted(List<Map<String, Object>> arms) {
        double total = 0;
        for (Map<String, Object> arm : arms) {
            total += ((Number) arm.get("weight")).doubleValue();
        }
        double point = random.nextDouble() * total;
        for (Map<String, Object> arm : arms) {
            point -= ((Number) arm.get("weight")).doubleValue();
            if (point < 0) {
                return (String) arm.get("value");
            }
        }
        return (String) arms.get(arms.size() - 1).get("value");
    }
}
