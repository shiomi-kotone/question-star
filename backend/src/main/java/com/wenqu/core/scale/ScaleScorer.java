package com.wenqu.core.scale;

import com.wenqu.core.scale.ScaleDefinition.Item;
import com.wenqu.core.scale.ScaleDefinition.Norm;
import com.wenqu.core.scale.ScaleDefinition.ResponseScale;
import com.wenqu.core.scale.ScaleDefinition.Score;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.commons.math3.distribution.NormalDistribution;

/** 按 docs/量表格式.md 第四节的规则计分，不访问数据库，结果可重复。 */
public final class ScaleScorer {

    private static final int DEFAULT_DECIMALS = 2;

    public List<ScoreResult> score(ScaleDefinition scale, Map<String, Integer> answers) {
        List<ScoreResult> results = new ArrayList<>();
        for (Score score : scale.scoresOrEmpty()) {
            results.add(scoreOne(scale, score, answers));
        }
        return results;
    }

    /** 选项值换算成计分值，反向题在这里处理。 */
    public static double itemScore(ScaleDefinition scale, Item item, int answer) {
        ResponseScale responseScale = responseScaleOf(scale, item);
        double raw = responseScale.options().stream()
                .filter(option -> option.value() == answer)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("题目 " + item.id() + " 没有选项值 " + answer))
                .scoreValue();
        return item.isReverse() ? responseScale.minScore() + responseScale.maxScore() - raw : raw;
    }

    public static List<Item> itemsOf(ScaleDefinition scale, Score score) {
        ScaleDefinition.Source source = score.source();
        if (Boolean.TRUE.equals(source.allItems())) {
            return scale.itemsOrEmpty();
        }
        if (source.dimension() != null) {
            return scale.itemsOrEmpty().stream().filter(item -> source.dimension().equals(item.dimension())).toList();
        }
        return scale.itemsOrEmpty().stream().filter(item -> source.items().contains(item.id())).toList();
    }

    private ScoreResult scoreOne(ScaleDefinition scale, Score score, Map<String, Integer> answers) {
        List<Item> items = itemsOf(scale, score);
        List<Double> answered = new ArrayList<>();
        double lowest = 0;
        double highest = 0;
        for (Item item : items) {
            ResponseScale responseScale = responseScaleOf(scale, item);
            lowest += responseScale.minScore();
            highest += responseScale.maxScore();
            Integer answer = answers.get(item.id());
            if (answer != null) {
                answered.add(itemScore(scale, item, answer));
            }
        }

        boolean mean = "mean".equals(score.aggregate());
        double rangeMin = mean ? lowest / items.size() : lowest;
        double rangeMax = mean ? highest / items.size() : highest;
        double[] targetRange = targetRange(score, rangeMin, rangeMax);
        double midpoint = (targetRange[0] + targetRange[1]) / 2;

        if (!enoughAnswers(score, answered.size(), items.size())) {
            return new ScoreResult(score.id(), score.label(), "insufficient", null,
                    targetRange[0], targetRange[1], midpoint, null, answered.size(), items.size(), null, null);
        }

        double average = answered.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        double aggregated = mean ? average : average * items.size();
        double value = aggregated;
        if (isRescale(score)) {
            value = (aggregated - rangeMin) / (rangeMax - rangeMin) * (targetRange[1] - targetRange[0]) + targetRange[0];
        }

        Double zScore = null;
        Double percentile = null;
        Norm norm = score.norm();
        if (norm != null && "normal".equals(norm.type())) {
            double z = (value - norm.mean()) / norm.sd();
            zScore = round(z, 2);
            percentile = round(new NormalDistribution().cumulativeProbability(z) * 100, 1);
        } else if (norm != null && "table".equals(norm.type())) {
            percentile = round(interpolate(norm.points(), value), 1);
        }

        int decimals = score.decimals() == null ? DEFAULT_DECIMALS : score.decimals();
        return new ScoreResult(score.id(), score.label(), "ok", round(value, decimals),
                targetRange[0], targetRange[1], midpoint, relation(value, midpoint),
                answered.size(), items.size(), zScore, percentile);
    }

    private static boolean enoughAnswers(Score score, int answered, int total) {
        if ("require_all".equals(score.missing().policy())) {
            return answered == total;
        }
        return answered >= score.missing().minAnswered() && answered > 0;
    }

    private static boolean isRescale(Score score) {
        return score.transform() != null && "rescale".equals(score.transform().type());
    }

    private static double[] targetRange(Score score, double rangeMin, double rangeMax) {
        if (isRescale(score)) {
            return new double[] {score.transform().to().get(0), score.transform().to().get(1)};
        }
        return new double[] {rangeMin, rangeMax};
    }

    private static String relation(double value, double midpoint) {
        int order = Double.compare(round(value, 6), round(midpoint, 6));
        return order > 0 ? "above" : order < 0 ? "below" : "equal";
    }

    private static double interpolate(List<List<Double>> points, double value) {
        if (value <= points.get(0).get(0)) {
            return points.get(0).get(1);
        }
        for (int i = 1; i < points.size(); i++) {
            List<Double> left = points.get(i - 1);
            List<Double> right = points.get(i);
            if (value <= right.get(0)) {
                double ratio = (value - left.get(0)) / (right.get(0) - left.get(0));
                return left.get(1) + ratio * (right.get(1) - left.get(1));
            }
        }
        return points.get(points.size() - 1).get(1);
    }

    static ResponseScale responseScaleOf(ScaleDefinition scale, Item item) {
        return scale.responseScalesOrEmpty().stream()
                .filter(candidate -> candidate.id().equals(item.responseScale()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("找不到选项组 " + item.responseScale()));
    }

    private static double round(double value, int decimals) {
        return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).doubleValue();
    }

    /**
     * 单个分数的结果。没有常模时 zScore、percentile 恒为空，
     * 界面只能根据 relativeToMidpoint 说“高于或低于量表中点”。
     */
    public record ScoreResult(
            String id,
            Map<String, String> label,
            String status,
            Double value,
            double rangeMin,
            double rangeMax,
            double midpoint,
            String relativeToMidpoint,
            int answered,
            int total,
            Double zScore,
            Double percentile) {}
}
