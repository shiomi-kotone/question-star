package com.wenqu.core.scale;

import com.wenqu.core.scale.ScalePostCheck.Finding;
import com.wenqu.core.scale.ScalePostCheck.Report;
import com.wenqu.core.scale.ScaleScorer.ScoreResult;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.math3.stat.descriptive.DescriptiveStatistics;

/**
 * 回收后的量表分析（SCL-04、SCL-10）：按题目来源把答卷还原成量表作答，算出各分数的分布，再做事后体检。
 *
 * <p>降级的量表不展示常模比较，也不引用原量表报告的信度，只给本次样本自己的结果。
 */
public final class ScaleUsageAnalyzer {

    private final ScaleScorer scorer = new ScaleScorer();
    private final ScalePostCheck postCheck = new ScalePostCheck();

    public Map<String, Object> analyze(SurveyDefinition survey, ScaleDefinition scale, String status, List<String> issues, List<Map<String, Object>> responses) {
        Map<String, String> codeByScaleItem = codeByScaleItem(survey, scale);
        Map<String, Set<Integer>> validValues = validValues(scale);
        List<Map<String, Integer>> answers = new ArrayList<>();
        for (Map<String, Object> response : responses) {
            Map<String, Integer> mapped = toScaleAnswers(response, codeByScaleItem, validValues);
            if (!mapped.isEmpty()) {
                answers.add(mapped);
            }
        }
        boolean intact = "intact".equals(status);
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("id", "scale:" + scale.id());
        tree.put("scaleId", scale.id());
        tree.put("version", scale.version());
        tree.put("name", scale.name());
        tree.put("abbreviation", scale.abbreviation());
        tree.put("status", status);
        tree.put("issues", issues);
        tree.put("n", answers.size());
        tree.put("scores", scoreSummaries(scale, answers, intact));
        tree.put("postCheck", postCheck(scale, answers, intact));
        return tree;
    }

    /** 把一份答卷还原成这份量表的作答（量表题编号 → 选项值），导出（RPT-01）逐份计分时也用它。 */
    public static Map<String, Integer> scaleAnswers(SurveyDefinition survey, ScaleDefinition scale, Map<String, Object> response) {
        return toScaleAnswers(response, codeByScaleItem(survey, scale), validValues(scale));
    }

    private static Map<String, String> codeByScaleItem(SurveyDefinition survey, ScaleDefinition scale) {
        Map<String, String> codeByScaleItem = new HashMap<>();
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if (item.origin().isScaleItem() && scale.id().equals(item.origin().scaleId()) && item.code() != null) {
                    codeByScaleItem.put(item.origin().itemId(), item.code());
                }
            }
        }
        return codeByScaleItem;
    }

    /** 每道题允许的选项值。题目被改动而降级后，答案可能超出原量表的选项。 */
    private static Map<String, Set<Integer>> validValues(ScaleDefinition scale) {
        Map<String, Set<Integer>> byScale = new HashMap<>();
        scale.responseScalesOrEmpty().forEach(responseScale -> {
            Set<Integer> values = new HashSet<>();
            responseScale.options().forEach(option -> values.add(option.value()));
            byScale.put(responseScale.id(), values);
        });
        Map<String, Set<Integer>> valid = new HashMap<>();
        scale.itemsOrEmpty().forEach(item -> valid.put(item.id(), byScale.getOrDefault(item.responseScale(), Set.of())));
        return valid;
    }

    private static Map<String, Integer> toScaleAnswers(Map<String, Object> response, Map<String, String> codeByScaleItem, Map<String, Set<Integer>> validValues) {
        Map<String, Integer> mapped = new HashMap<>();
        codeByScaleItem.forEach((itemId, code) -> {
            Object answer = response.get(code);
            Object value = answer instanceof Map<?, ?> map ? map.get("value") : answer;
            if (value != null) {
                try {
                    int number = Integer.parseInt(String.valueOf(value).replaceAll("\\.0+$", ""));
                    if (validValues.getOrDefault(itemId, Set.of()).contains(number)) {
                        mapped.put(itemId, number);
                    }
                } catch (NumberFormatException e) {
                    // 量表题的值都是整数，取不到时按没有作答处理。
                }
            }
        });
        return mapped;
    }

    private List<Map<String, Object>> scoreSummaries(ScaleDefinition scale, List<Map<String, Integer>> answers, boolean intact) {
        Map<String, List<ScoreResult>> byScore = new LinkedHashMap<>();
        for (Map<String, Integer> answer : answers) {
            for (ScoreResult result : scorer.score(scale, answer)) {
                byScore.computeIfAbsent(result.id(), key -> new ArrayList<>()).add(result);
            }
        }
        List<Map<String, Object>> summaries = new ArrayList<>();
        byScore.forEach((id, results) -> summaries.add(summarize(scale, id, results, intact)));
        return summaries;
    }

    private static Map<String, Object> summarize(ScaleDefinition scale, String id, List<ScoreResult> results, boolean intact) {
        DescriptiveStatistics stats = new DescriptiveStatistics();
        results.stream().filter(result -> result.value() != null).forEach(result -> stats.addValue(result.value()));
        ScoreResult first = results.get(0);
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("id", "scale:" + scale.id() + ":" + id);
        tree.put("scoreId", id);
        tree.put("label", first.label());
        tree.put("n", (int) stats.getN());
        tree.put("mean", stats.getN() == 0 ? null : round(stats.getMean()));
        tree.put("sd", stats.getN() < 2 ? null : round(stats.getStandardDeviation()));
        tree.put("rangeMin", first.rangeMin());
        tree.put("rangeMax", first.rangeMax());
        tree.put("midpoint", first.midpoint());
        tree.put("literatureAlpha", intact ? literatureAlpha(scale, id) : null);
        return tree;
    }

    private static Double literatureAlpha(ScaleDefinition scale, String scoreId) {
        return scale.dimensionsOrEmpty().stream()
                .filter(dimension -> dimension.id().equals(scoreId) && dimension.reliability() != null)
                .map(dimension -> dimension.reliability().alpha())
                .findFirst()
                .orElse(null);
    }

    private Map<String, Object> postCheck(ScaleDefinition scale, List<Map<String, Integer>> answers, boolean intact) {
        Report report = postCheck.run(scale, answers);
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("completeResponses", report.completeResponses());
        Map<String, Double> alpha = new LinkedHashMap<>();
        report.alphaByDimension().forEach((dimension, value) -> alpha.put(dimension, value == null || value.isNaN() ? null : round(value)));
        tree.put("alphaByDimension", alpha);
        List<Map<String, Object>> findings = new ArrayList<>();
        for (Finding finding : report.findings()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("severity", finding.severity());
            entry.put("code", finding.code());
            entry.put("dimension", finding.dimension());
            entry.put("item", finding.item());
            entry.put("value", Double.isNaN(finding.value()) ? null : round(finding.value()));
            entry.put("message", finding.message());
            findings.add(entry);
        }
        tree.put("findings", findings);
        tree.put("comparableToLiterature", intact);
        return tree;
    }

    private static double round(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
