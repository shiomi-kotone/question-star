package com.wenqu.core.dryrun;

import com.wenqu.core.dryrun.DryRunner.ItemStats;
import com.wenqu.core.dryrun.DryRunner.Run;
import com.wenqu.core.dryrun.DryRunner.Simulated;
import com.wenqu.core.export.CsvWriter;
import com.wenqu.core.export.ResponseTable;
import com.wenqu.core.runtime.QualityChecker;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.scale.ScaleUsageAnalyzer;
import com.wenqu.core.stats.ComparisonVariables;
import com.wenqu.core.stats.GroupComparison;
import com.wenqu.core.stats.SurveyStatistics;
import com.wenqu.core.stats.SurveyStatistics.Category;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 空跑报告（CHK-18）：模拟答卷交给真实的统计、量表分析、组间比较和导出代码跑一遍，再把看到的问题写成发现。
 *
 * <pre>
 * DRY-STUCK          必答题的校验规则在多次随机尝试里都没满足，模拟作答者交不了卷           warning
 * DRY-NEVER-SHOWN    编译检查认为能走到，但模拟答卷里一次都没出现的题                       warning
 * DRY-RQ-EMPTY       研究问题挂靠的题都没有收到回答                                         warning
 * DRY-NONE-COLLECTED 没有一份模拟答卷完成                                                   warning
 * DRY-HARD-RULE      校验规则拒绝了超过一半的随机答案，填写者可能经常看到提示               info
 * DRY-ENDING-UNUSED  一次都没到达的结束页                                                   info
 * DRY-ANALYSIS-FAILED、DRY-EXPORT-FAILED  统计或导出抛了异常，是程序的问题                  error
 * </pre>
 */
public final class DryRunReport {

    static final double HARD_RULE_SHARE = 0.5;
    /** 报告里最多列出几项组间比较，随机分组 × 数值结果可能很多。 */
    static final int MAX_COMPARISONS = 20;
    private static final Map<String, String> FLAG_LABELS = Map.of("SEC-03", "答题过快", "SEC-04", "整页同选", "SEC-05", "注意力题答错");

    private DryRunReport() {
    }

    public static Map<String, Object> build(SurveyDefinition survey, List<ScaleDefinition> scales, Run run) {
        QuestionTypes types = QuestionTypes.builtIn();
        List<Simulated> collected = run.responses().stream().filter(Simulated::collected).toList();
        List<Map<String, Object>> values = collected.stream().map(DryRunReport::values).toList();
        List<Map<String, Object>> findings = new ArrayList<>();

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("seed", String.valueOf(run.seed()));
        report.put("count", run.responses().size());
        report.put("outcomes", outcomes(run.responses()));
        report.put("endings", endings(survey, run.responses(), findings));
        report.put("items", items(survey, types, run, collected, stuckItems(run.responses()), findings));
        report.put("groups", groups(survey, collected));
        report.put("flags", flags(collected));
        report.put("analysis", analysis(survey, scales, types, values, findings));
        report.put("comparisons", comparisons(survey, scales, values));
        report.put("export", export(survey, scales, collected, findings));
        report.put("researchQuestions", researchQuestions(survey, collected, findings));
        stuck(survey, run.responses(), findings);
        if (collected.isEmpty()) {
            findings.add(0, finding("warning", "DRY-NONE-COLLECTED", "没有一份模拟答卷完成，下面的统计和导出都是空的。先看卡住的原因。", null));
        }
        findings.sort((a, b) -> rank(a) - rank(b));
        report.put("findings", findings);
        return report;
    }

    /** 统计用的“变量名 → 值”，和分析页一样把答案、计算变量、隐藏字段合在一起。 */
    static Map<String, Object> values(Simulated simulated) {
        Map<String, Object> values = new LinkedHashMap<>(simulated.answers());
        values.putAll(simulated.computed());
        values.putAll(simulated.hidden());
        return values;
    }

    private static Map<String, Object> outcomes(List<Simulated> responses) {
        Map<String, Object> tree = new LinkedHashMap<>();
        for (String state : List.of(DryRunner.SUBMITTED, DryRunner.FLAGGED, DryRunner.DECLINED, DryRunner.STUCK)) {
            tree.put(state, responses.stream().filter(response -> state.equals(response.state())).count());
        }
        return tree;
    }

    private static List<Map<String, Object>> endings(SurveyDefinition survey, List<Simulated> responses, List<Map<String, Object>> findings) {
        List<Map<String, Object>> endings = new ArrayList<>();
        for (SurveyDefinition.Ending ending : survey.endings()) {
            long count = responses.stream().filter(response -> ending.id().equals(response.ending())).count();
            endings.add(Map.of("id", ending.id(), "title", text(ending.title(), ending.id()), "count", count));
            // 一份都没走完时，结束页没到达只是卡住的结果，不另报。
            boolean anyFinished = responses.stream().anyMatch(response -> response.ending() != null);
            if (count == 0 && anyFinished) {
                findings.add(finding("info", "DRY-ENDING-UNUSED", "结束页“" + text(ending.title(), ending.id()) + "”在 " + responses.size()
                        + " 份模拟答卷里一次都没有到达。如果它只在少见的情况下出现，可以忽略。", null));
            }
        }
        return endings;
    }

    private static Set<String> stuckItems(List<Simulated> responses) {
        Set<String> ids = new HashSet<>();
        responses.stream().filter(response -> response.stuckItem() != null).forEach(response -> ids.add(response.stuckItem()));
        return ids;
    }

    /** @param stuck 有答卷卡住的题，它们另有 DRY-STUCK，不再报 DRY-HARD-RULE */
    private static List<Map<String, Object>> items(SurveyDefinition survey, QuestionTypes types, Run run, List<Simulated> collected, Set<String> stuck,
            List<Map<String, Object>> findings) {
        long reachable = run.responses().stream().filter(response -> !DryRunner.DECLINED.equals(response.state())).count();
        List<Map<String, Object>> items = new ArrayList<>();
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                boolean answerable = item.code() != null && types.find(item.type()).map(QuestionType::answerable).orElse(false);
                if (!answerable) {
                    continue;
                }
                ItemStats stats = run.items().get(item.id());
                long answered = collected.stream().filter(response -> response.answers().containsKey(item.code())).count();
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("id", item.id());
                entry.put("code", item.code());
                entry.put("title", text(item.title(), item.code()));
                entry.put("shown", stats.shown());
                entry.put("answered", answered);
                entry.put("rejected", stats.rejected());
                items.add(entry);
                if (stats.shown() == 0 && reachable > 0) {
                    findings.add(finding("warning", "DRY-NEVER-SHOWN", "“" + text(item.title(), item.code()) + "”在 " + reachable
                            + " 份模拟答卷里一次都没有出现。编译检查认为能走到它，但显示条件或跳转可能很难满足。", item.id()));
                } else if (stats.shown() > 0 && stats.rejected() > HARD_RULE_SHARE * stats.shown() && !stuck.contains(item.id())) {
                    findings.add(finding("info", "DRY-HARD-RULE", "“" + text(item.title(), item.code()) + "”的校验规则拒绝了 " + stats.rejected()
                            + " 次随机答案（出现 " + stats.shown() + " 次），填写者可能经常看到提示。", item.id()));
                }
            }
        }
        return items;
    }

    /** 随机分组各组的人数，只数完成的答卷。 */
    private static List<Map<String, Object>> groups(SurveyDefinition survey, List<Simulated> collected) {
        List<Map<String, Object>> groups = new ArrayList<>();
        ComparisonVariables.randomGroups(survey).forEach((saveAs, arms) -> {
            List<Map<String, Object>> counts = new ArrayList<>();
            for (Category arm : arms) {
                long count = collected.stream().filter(response -> arm.value().equals(String.valueOf(response.computed().get(saveAs)))).count();
                counts.add(Map.of("value", arm.value(), "label", arm.label(), "count", count));
            }
            groups.add(Map.of("code", saveAs, "arms", counts));
        });
        return groups;
    }

    private static List<Map<String, Object>> flags(List<Simulated> collected) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Simulated response : collected) {
            for (QualityChecker.Flag flag : response.flags()) {
                counts.merge(flag.code(), 1L, Long::sum);
            }
        }
        List<Map<String, Object>> flags = new ArrayList<>();
        counts.forEach((code, count) -> flags.add(Map.of("code", code, "label", FLAG_LABELS.getOrDefault(code, code), "count", count)));
        return flags;
    }

    /** 分题统计和量表分析各跑一遍，只报告跑没跑通和结果数量，不报告模拟数据的统计值。 */
    private static Map<String, Object> analysis(SurveyDefinition survey, List<ScaleDefinition> scales, QuestionTypes types, List<Map<String, Object>> values,
            List<Map<String, Object>> findings) {
        Map<String, Object> tree = new LinkedHashMap<>();
        try {
            tree.put("results", new SurveyStatistics(types).summarize(survey, values).size());
            ScaleUsageAnalyzer analyzer = new ScaleUsageAnalyzer();
            for (ScaleDefinition scale : scales) {
                analyzer.analyze(survey, scale, "intact", List.of(), values);
            }
            tree.put("scales", scales.size());
            tree.put("ok", true);
            tree.put("error", null);
        } catch (RuntimeException e) {
            tree.put("ok", false);
            tree.put("error", String.valueOf(e.getMessage()));
            findings.add(finding("error", "DRY-ANALYSIS-FAILED", "统计时出错：" + e.getMessage(), null));
        }
        return tree;
    }

    /** 随机分组 × 数值结果的组间比较（ANA-06）各跑一遍，列出每组能用的份数。 */
    private static List<Map<String, Object>> comparisons(SurveyDefinition survey, List<ScaleDefinition> scales, List<Map<String, Object>> values) {
        List<Map<String, Object>> comparisons = new ArrayList<>();
        for (ComparisonVariables.Variable group : ComparisonVariables.groups(survey)) {
            if (!ComparisonVariables.RANDOM.equals(group.kind())) {
                continue;
            }
            for (ComparisonVariables.Variable outcome : ComparisonVariables.outcomes(survey, scales)) {
                if (comparisons.size() >= MAX_COMPARISONS) {
                    return comparisons;
                }
                Map<String, Object> result = GroupComparison.run(ComparisonVariables.spec(survey, scales, group.code(), outcome.code()), values);
                List<Map<String, Object>> arms = new ArrayList<>();
                for (Object element : (List<?>) result.get("groups")) {
                    Map<?, ?> arm = (Map<?, ?>) element;
                    arms.add(Map.of("label", arm.get("label"), "n", arm.get("n")));
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("group", group.code());
                entry.put("outcome", outcome.code());
                entry.put("outcomeLabel", outcome.label());
                entry.put("testable", result.get("method") != null);
                entry.put("arms", arms);
                comparisons.add(entry);
            }
        }
        return comparisons;
    }

    private static Map<String, Object> export(SurveyDefinition survey, List<ScaleDefinition> scales, List<Simulated> collected, List<Map<String, Object>> findings) {
        Map<String, Object> tree = new LinkedHashMap<>();
        try {
            ResponseTable.Table table = ResponseTable.build(survey, scales, responses(collected), false);
            byte[] csv = CsvWriter.write(table);
            tree.put("ok", true);
            tree.put("rows", table.rows().size());
            tree.put("columns", table.columns().stream().map(ResponseTable.Column::name).toList());
            tree.put("bytes", csv.length);
            tree.put("error", null);
        } catch (RuntimeException e) {
            tree.put("ok", false);
            tree.put("error", String.valueOf(e.getMessage()));
            findings.add(finding("error", "DRY-EXPORT-FAILED", "导出时出错：" + e.getMessage(), null));
        }
        return tree;
    }

    /** 导出用的答卷：没有真实的开始和提交时间，投放写“空跑”。 */
    public static List<ResponseTable.Response> responses(List<Simulated> collected) {
        List<ResponseTable.Response> rows = new ArrayList<>();
        for (Simulated response : collected) {
            List<ResponseTable.Flag> flags = response.flags().stream().map(flag -> new ResponseTable.Flag(flag.code(), flag.message())).toList();
            rows.add(new ResponseTable.Response(response.serial(), response.state(), null, null, response.durationMs(), "空跑", response.answers(),
                    response.computed(), response.hidden(), flags));
        }
        return rows;
    }

    private static List<Map<String, Object>> researchQuestions(SurveyDefinition survey, List<Simulated> collected, List<Map<String, Object>> findings) {
        List<Map<String, Object>> questions = new ArrayList<>();
        for (SurveyDefinition.ResearchQuestion question : survey.researchQuestions()) {
            List<String> codes = new ArrayList<>();
            survey.blocks().forEach(block -> block.items().forEach(item -> {
                if (item.code() != null && item.rq().contains(question.id())) {
                    codes.add(item.code());
                }
            }));
            long answers = collected.stream().mapToLong(response -> codes.stream().filter(response.answers()::containsKey).count()).sum();
            questions.add(Map.of("id", question.id(), "text", text(question.text(), question.id()), "items", codes.size(), "answers", answers));
            if (!codes.isEmpty() && answers == 0 && !collected.isEmpty()) {
                findings.add(finding("warning", "DRY-RQ-EMPTY", "研究问题“" + text(question.text(), question.id()) + "”挂靠的 " + codes.size()
                        + " 道题在模拟答卷里都没有收到回答，这个问题回答不了。", null));
            }
        }
        return questions;
    }

    /** 卡住的答卷按“题 + 原因”合并成一条发现。 */
    private static void stuck(SurveyDefinition survey, List<Simulated> responses, List<Map<String, Object>> findings) {
        Map<String, Item> items = new LinkedHashMap<>();
        survey.blocks().forEach(block -> block.items().forEach(item -> items.put(item.id(), item)));
        Map<String, long[]> counts = new LinkedHashMap<>();
        Map<String, Simulated> examples = new LinkedHashMap<>();
        for (Simulated response : responses) {
            if (DryRunner.STUCK.equals(response.state())) {
                String key = response.stuckItem() + "\u0000" + response.stuckMessage();
                counts.computeIfAbsent(key, k -> new long[1])[0]++;
                examples.putIfAbsent(key, response);
            }
        }
        counts.forEach((key, count) -> {
            Simulated example = examples.get(key);
            Item item = example.stuckItem() == null ? null : items.get(example.stuckItem());
            String where = item == null ? "" : "在“" + text(item.title(), item.code()) + "”";
            findings.add(finding("warning", "DRY-STUCK", count[0] + " 份模拟答卷" + where + "卡住：" + example.stuckMessage()
                    + "。模拟作答者试了 " + DryRunner.MAX_ATTEMPTS + " 次随机答案都没通过，请确认真实填写者能满足这条规则。", example.stuckItem()));
        });
    }

    private static Map<String, Object> finding(String severity, String code, String message, String itemId) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("severity", severity);
        tree.put("code", code);
        tree.put("message", message);
        tree.put("itemId", itemId);
        return tree;
    }

    private static int rank(Map<String, Object> finding) {
        return switch (String.valueOf(finding.get("severity"))) {
            case "error" -> 0;
            case "warning" -> 1;
            default -> 2;
        };
    }

    private static String text(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
