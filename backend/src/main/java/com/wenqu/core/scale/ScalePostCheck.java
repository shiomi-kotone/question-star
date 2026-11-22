package com.wenqu.core.scale;

import com.wenqu.core.scale.ScaleDefinition.Dimension;
import com.wenqu.core.scale.ScaleDefinition.Item;
import com.wenqu.core.scale.ScaleDefinition.ResponseScale;
import com.wenqu.core.stats.Reliability;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 事后体检：回收后用真实数据检查维度归属和反向计分。
 * 只给提示，不会自动修改量表或答卷。
 */
public final class ScalePostCheck {

    static final int SMALL_SAMPLE = 30;
    static final double LOW_ALPHA = 0.6;
    static final double WEAK_ITEM = 0.2;
    static final double DIMENSION_GAP = 0.1;
    static final double MIN_ALPHA_GAIN = 0.01;

    public Report run(ScaleDefinition scale, List<Map<String, Integer>> responses) {
        List<Finding> findings = new ArrayList<>();
        Map<String, Double> alphas = new LinkedHashMap<>();
        List<Map<String, Integer>> complete = responses.stream()
                .filter(response -> scale.itemsOrEmpty().stream().allMatch(item -> response.containsKey(item.id())))
                .toList();

        if (complete.size() < SMALL_SAMPLE) {
            findings.add(new Finding("info", "SMALL_SAMPLE", null, null, complete.size(),
                    "完整答卷只有 " + complete.size() + " 份，以下结果可能不稳定"));
        }
        if (complete.size() < 3) {
            return new Report(complete.size(), alphas, findings);
        }

        Map<String, List<Item>> itemsByDimension = new LinkedHashMap<>();
        Map<String, double[][]> matrices = new LinkedHashMap<>();
        for (Dimension dimension : scale.dimensionsOrEmpty()) {
            List<Item> items = scale.itemsOrEmpty().stream()
                    .filter(item -> dimension.id().equals(item.dimension()))
                    .toList();
            if (items.isEmpty()) {
                continue;
            }
            double[][] data = matrix(scale, items, complete);
            itemsByDimension.put(dimension.id(), items);
            if (items.size() >= 2) {
                double alpha = Reliability.cronbachAlpha(data);
                alphas.put(dimension.id(), alpha);
                if (!Double.isNaN(alpha) && alpha < LOW_ALPHA) {
                    findings.add(new Finding("warning", "LOW_ALPHA", dimension.id(), null, alpha, "这个维度的内部一致性偏低"));
                }
                data = correctDirections(scale, dimension.id(), items, data, findings);
            }
            matrices.put(dimension.id(), data);
        }

        for (Map.Entry<String, double[][]> entry : matrices.entrySet()) {
            checkItems(entry.getKey(), itemsByDimension.get(entry.getKey()), entry.getValue(), matrices, findings);
        }
        return new Report(complete.size(), alphas, findings);
    }

    /**
     * 找方向标错的题。一道题方向错了会拖累同维度其他题的题总相关，
     * 所以每次只认定“翻转后信度提升最大”的一题，翻转后再继续找。
     */
    private double[][] correctDirections(ScaleDefinition scale, String dimension, List<Item> items, double[][] data, List<Finding> findings) {
        double[][] current = data;
        boolean[] flipped = new boolean[items.size()];
        while (true) {
            double currentAlpha = Reliability.cronbachAlpha(current);
            if (Double.isNaN(currentAlpha)) {
                return current;
            }
            int best = -1;
            double bestAlpha = currentAlpha + MIN_ALPHA_GAIN;
            for (int index = 0; index < items.size(); index++) {
                if (flipped[index] || !(Reliability.correctedItemTotal(current, index) < 0)) {
                    continue;
                }
                double candidate = Reliability.cronbachAlpha(flip(scale, items.get(index), current, index));
                if (candidate > bestAlpha) {
                    bestAlpha = candidate;
                    best = index;
                }
            }
            if (best < 0) {
                return current;
            }
            findings.add(new Finding("warning", "DIRECTION_SUSPECT", dimension, items.get(best).id(),
                    Reliability.correctedItemTotal(current, best), "这道题方向可能反了，请检查反向计分"));
            current = flip(scale, items.get(best), current, best);
            flipped[best] = true;
        }
    }

    private void checkItems(String dimension, List<Item> items, double[][] data, Map<String, double[][]> matrices, List<Finding> findings) {
        if (items.size() < 2) {
            return;
        }
        for (int index = 0; index < items.size(); index++) {
            Item item = items.get(index);
            double own = Reliability.correctedItemTotal(data, index);
            if (Double.isNaN(own)) {
                continue;
            }
            if (own < WEAK_ITEM) {
                findings.add(new Finding("warning", "WEAK_ITEM", dimension, item.id(), own, "这道题和同维度其他题关系很弱"));
            }
            for (Map.Entry<String, double[][]> other : matrices.entrySet()) {
                if (other.getKey().equals(dimension)) {
                    continue;
                }
                double correlation = Reliability.correlation(Reliability.column(data, index), Reliability.totals(other.getValue(), -1));
                if (!Double.isNaN(correlation) && correlation > own + DIMENSION_GAP) {
                    findings.add(new Finding("warning", "DIMENSION_SUSPECT", dimension, item.id(), correlation,
                            "这道题和“" + other.getKey() + "”维度的相关更高，可能归错了维度"));
                }
            }
        }
    }

    private static double[][] flip(ScaleDefinition scale, Item item, double[][] data, int column) {
        ResponseScale responseScale = ScaleScorer.responseScaleOf(scale, item);
        double sum = responseScale.minScore() + responseScale.maxScore();
        double[][] copy = new double[data.length][];
        for (int row = 0; row < data.length; row++) {
            copy[row] = data[row].clone();
            copy[row][column] = sum - data[row][column];
        }
        return copy;
    }

    private static double[][] matrix(ScaleDefinition scale, List<Item> items, List<Map<String, Integer>> responses) {
        double[][] data = new double[responses.size()][items.size()];
        for (int row = 0; row < responses.size(); row++) {
            for (int col = 0; col < items.size(); col++) {
                Item item = items.get(col);
                data[row][col] = ScaleScorer.itemScore(scale, item, responses.get(row).get(item.id()));
            }
        }
        return data;
    }

    public record Report(int completeResponses, Map<String, Double> alphaByDimension, List<Finding> findings) {}

    public record Finding(String severity, String code, String dimension, String item, double value, String message) {}
}
