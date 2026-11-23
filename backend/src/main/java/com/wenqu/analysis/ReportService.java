package com.wenqu.analysis;

import com.wenqu.common.JsonColumns;
import com.wenqu.coding.CodingService;
import com.wenqu.core.report.ResearchReport;
import com.wenqu.core.stats.Robustness;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * 研究报告（RES-04、RPT-04）：按研究问题分章（{@link ResearchReport}），每道题带上分析页同样的统计结果和结论体检的判定。
 * 研究问题的计划分析（RES-06）由 {@link PlannedAnalysisService} 执行，结果、写下的版本和体检判定一起放进对应的章。
 * 不经过 AI；页面上的 AI 解读是另外按需生成、按研究问题归档的。打印和存为 PDF 由浏览器完成。
 */
@Service
public class ReportService {

    private final AnalysisService analysis;
    private final VersionMapper versions;
    private final SurveyAccess access;
    private final JsonColumns json;
    private final CodingService coding;
    private final PlannedAnalysisService plannedAnalyses;

    public ReportService(AnalysisService analysis, VersionMapper versions, SurveyAccess access, JsonColumns json, CodingService coding,
                         PlannedAnalysisService plannedAnalyses) {
        this.coding = coding;
        this.plannedAnalyses = plannedAnalyses;
        this.analysis = analysis;
        this.versions = versions;
        this.access = access;
        this.json = json;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> report(Long surveyId, Long versionId, String filter, boolean excludeFlagged) {
        SurveyRow survey = access.active(surveyId);
        AnalysisService.Summary summary = analysis.summary(surveyId, versionId, filter, excludeFlagged);
        VersionRow version = versions.selectById(summary.versionId());
        Map<String, Object> definition = json.map(version.getDefinition());

        Map<String, String> plans = new HashMap<>();
        for (Map<String, Object> question : (List<Map<String, Object>>) definition.getOrDefault("researchQuestions", List.of())) {
            if (question.get("analysisPlan") instanceof String plan && !plan.isBlank()) {
                plans.put(String.valueOf(question.get("id")), plan);
            }
        }
        Map<String, String> whyAsked = new HashMap<>();
        for (Map<String, Object> block : (List<Map<String, Object>>) definition.getOrDefault("blocks", List.of())) {
            for (Map<String, Object> item : (List<Map<String, Object>>) block.getOrDefault("items", List.of())) {
                if (item.get("whyAsked") instanceof String why && !why.isBlank()) {
                    whyAsked.put(String.valueOf(item.get("code")), why);
                }
            }
        }
        List<ResearchReport.ScaleState> scales = new ArrayList<>();
        for (Map<String, Object> use : (List<Map<String, Object>>) json.map(version.getCheckReport()).getOrDefault("scales", List.of())) {
            scales.add(new ResearchReport.ScaleState(String.valueOf(use.get("scaleId")), String.valueOf(use.get("version")), (String) use.get("name"),
                    String.valueOf(use.get("status"))));
        }
        Map<String, Map<String, Object>> results = new LinkedHashMap<>();
        summary.results().forEach(result -> results.put(String.valueOf(result.get("id")), result));
        Set<String> resultIds = results.keySet();

        ResearchReport.Report report = ResearchReport.build(new ResearchReport.Inputs(SurveyReader.read(definition), plans, whyAsked, scales, resultIds));
        // 计划分析（RES-06）按同样的范围执行；能执行的也交给结论体检，页面再交给 AI 解读
        PlannedAnalysisService.Run planned = plannedAnalyses.run(surveyId, version, versionId, filter, excludeFlagged);
        // 结论体检的基线固定含可疑答卷（ANA-19），和这里是否排除可疑无关；页面上写明。
        Map<String, Map<String, Object>> robustness = Robustness.digest(analysis.robustness(surveyId, versionId, filter, planned.crosstabs(),
                planned.comparisons(), planned.correlation(), null));

        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("title", survey.getTitle());
        tree.put("kind", survey.getKind());
        tree.put("n", summary.n());
        tree.put("versionNumber", summary.versionNumber());
        tree.put("versions", summary.versions().stream().filter(AnalysisService.ScopeVersion::included).map(AnalysisService.ScopeVersion::number)
                .sorted().collect(Collectors.toList()));
        tree.put("filter", filter == null || filter.isBlank() ? null : filter);
        tree.put("excludeFlagged", excludeFlagged);
        tree.put("generatedAt", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        tree.put("chapters", report.chapters());
        tree.put("background", report.background());
        tree.put("unlinked", report.unlinked());
        tree.put("empty", report.empty());
        tree.put("provenance", report.provenance());
        tree.put("scales", scales);
        tree.put("results", results);
        tree.put("robustness", robustness);
        tree.put("planned", planned.planned());
        Map<String, Object> requests = new LinkedHashMap<>();
        requests.put("crosstabs", planned.crosstabs());
        requests.put("comparisons", planned.comparisons());
        requests.put("correlation", planned.correlation());
        tree.put("plannedRequests", requests);
        // 开放题编码（RSP-07）：只放复核过回答的题。编码覆盖全部版本的有效答卷，不随上面的范围变化
        Map<String, CodingService.CodableItem> coded = new LinkedHashMap<>();
        coding.items(surveyId).stream().filter(item -> item.reviewed() > 0).forEach(item -> coded.put(item.code(), item));
        tree.put("coding", coded);
        return tree;
    }
}
