package com.wenqu.analysis;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.plan.AnalysisPlan;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.stats.ComparisonVariables;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.PlannedAnalysis;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 执行研究问题的计划分析（RES-06）：按问卷定义里的 analyses 跑交叉分析、组间比较、相关分析，范围和报告相同；
 * 再查出每项分析是在哪个版本写下的、那时已有多少答卷（{@link AnalysisPlan#origins}）。
 *
 * <p>结论体检和 AI 解读也用这些分析：交叉分析和组间比较各最多 10 项，相关分析取第一项（体检和解读一次只接受一个相关矩阵）。
 * 写错的计划不执行，只返回原因。
 */
@Service
public class PlannedAnalysisService {

    /** 和结论体检、解读的上限一致。 */
    static final int MAX_EACH = 10;

    private final AnalysisService analysis;
    private final VersionMapper versions;
    private final ResponseMapper responses;
    private final JsonColumns json;
    private final SurveyAccess access;
    private final ScaleCatalog scales;

    public PlannedAnalysisService(AnalysisService analysis, VersionMapper versions, ResponseMapper responses, JsonColumns json, SurveyAccess access,
                                  ScaleCatalog scales) {
        this.analysis = analysis;
        this.versions = versions;
        this.responses = responses;
        this.json = json;
        this.access = access;
        this.scales = scales;
    }

    /** 研究页编辑计划分析时的可选变量：categoricals 用于交叉分析，groups 和 outcomes 用于组间比较，outcomes 也用于相关分析。 */
    public record Variables(List<ComparisonVariables.Variable> categoricals, List<ComparisonVariables.Variable> groups,
                            List<ComparisonVariables.Variable> outcomes) {}

    /** 按草稿算，草稿有错误时也能用（只读题目和量表来源，不编译）。 */
    public Variables variables(Long surveyId) {
        access.active(surveyId);
        VersionRow draft = versions.selectOne(Wrappers.<VersionRow>lambdaQuery()
                .eq(VersionRow::getSurveyId, surveyId)
                .eq(VersionRow::getIsDraft, true));
        SurveyDefinition survey = SurveyReader.read(json.map(draft.getDefinition()));
        List<ScaleDefinition> used = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (SurveyDefinition.Item item : block.items()) {
                SurveyDefinition.Origin origin = item.origin();
                if (origin != null && origin.isScale() && seen.add(origin.scaleId() + "@" + origin.scaleVersion())) {
                    scales.find(origin.scaleId(), origin.scaleVersion()).ifPresent(used::add);
                }
            }
        }
        return new Variables(AnalysisPlan.categoricals(survey), ComparisonVariables.groups(survey), ComparisonVariables.outcomes(survey, used));
    }

    /**
     * planned 是每项计划分析的执行结果；后三项是交给结论体检和 AI 解读的请求，只含能执行的分析。
     */
    public record Run(List<Map<String, Object>> planned, List<AnalysisService.CrosstabRequest> crosstabs, List<AnalysisService.CompareRequest> comparisons,
                      AnalysisService.CorrelationSelection correlation) {}

    public Run run(Long surveyId, VersionRow target, Long versionId, String filter, boolean excludeFlagged) {
        SurveyDefinition survey = SurveyReader.read(json.map(target.getDefinition()));
        List<AnalysisPlan.Planned> planned = AnalysisPlan.of(survey);
        if (planned.isEmpty()) {
            return new Run(List.of(), List.of(), List.of(), null);
        }
        List<ScaleDefinition> scales = analysis.usedScales(target);
        Map<String, AnalysisPlan.Origin> origins = origins(surveyId, target);
        List<Map<String, Object>> entries = new ArrayList<>();
        List<AnalysisService.CrosstabRequest> crosstabs = new ArrayList<>();
        List<AnalysisService.CompareRequest> comparisons = new ArrayList<>();
        AnalysisService.CorrelationSelection correlation = null;
        Set<String> requested = new HashSet<>();
        for (AnalysisPlan.Planned entry : planned) {
            PlannedAnalysis spec = entry.analysis();
            Map<String, Object> tree = new LinkedHashMap<>();
            tree.put("rq", entry.rq());
            tree.put("type", spec.type());
            tree.put("key", entry.key());
            tree.put("resultId", AnalysisPlan.resultId(spec));
            tree.put("label", AnalysisPlan.describe(survey, scales, spec));
            tree.put("spec", spec);
            AnalysisPlan.Origin origin = origins.get(entry.key());
            tree.put("origin", origin == null ? null : Map.of("declaredIn", origin.declaredIn(), "responsesBefore", origin.responsesBefore(),
                    "preregistered", origin.preregistered()));
            List<String> problems = AnalysisPlan.problems(survey, scales, spec);
            Object result = null;
            String error = problems.isEmpty() ? null : String.join("；", problems);
            if (error == null) {
                try {
                    result = execute(surveyId, spec, versionId, filter, excludeFlagged);
                } catch (BusinessException e) {
                    error = e.getMessage();
                }
            }
            tree.put("result", result);
            tree.put("error", error);
            entries.add(tree);
            if (error == null && requested.add(entry.key())) {
                switch (spec.type()) {
                    case AnalysisPlan.CROSSTAB -> {
                        if (crosstabs.size() < MAX_EACH) {
                            crosstabs.add(new AnalysisService.CrosstabRequest(spec.row(), spec.column()));
                        }
                    }
                    case AnalysisPlan.COMPARE -> {
                        if (comparisons.size() < MAX_EACH) {
                            comparisons.add(new AnalysisService.CompareRequest(spec.group(), spec.outcome()));
                        }
                    }
                    default -> {
                        if (correlation == null) {
                            correlation = new AnalysisService.CorrelationSelection(spec.variables(), AnalysisPlan.method(spec));
                        }
                    }
                }
            }
        }
        return new Run(entries, crosstabs, comparisons, correlation);
    }

    private Object execute(Long surveyId, PlannedAnalysis spec, Long versionId, String filter, boolean excludeFlagged) {
        return switch (spec.type()) {
            case AnalysisPlan.CROSSTAB -> analysis.crosstab(surveyId, spec.row(), spec.column(), versionId, filter, excludeFlagged);
            case AnalysisPlan.COMPARE -> analysis.compare(surveyId, spec.group(), spec.outcome(), versionId, filter, excludeFlagged);
            default -> analysis.correlation(surveyId, spec.variables(), AnalysisPlan.method(spec), versionId, filter, excludeFlagged);
        };
    }

    /** 从第一个发布版本到目标版本，各版本的计划分析；某个版本发布前已有的答卷数（不含测试答卷，提交过就算，撤回和作废的也算：研究者可能看过）。 */
    private Map<String, AnalysisPlan.Origin> origins(Long surveyId, VersionRow target) {
        List<VersionRow> published = versions.selectList(Wrappers.<VersionRow>lambdaQuery()
                .select(VersionRow::getId, VersionRow::getNumber, VersionRow::getDefinition, VersionRow::getPublishedAt)
                .eq(VersionRow::getSurveyId, surveyId)
                .eq(VersionRow::getIsDraft, false)
                .le(VersionRow::getNumber, target.getNumber())
                .orderByAsc(VersionRow::getNumber));
        List<AnalysisPlan.VersionPlans> history = new ArrayList<>();
        for (VersionRow row : published) {
            Set<String> keys = new HashSet<>();
            AnalysisPlan.of(SurveyReader.read(json.map(row.getDefinition()))).forEach(entry -> keys.add(entry.key()));
            history.add(new AnalysisPlan.VersionPlans(row.getNumber(), row.getPublishedAt(), keys));
        }
        return AnalysisPlan.origins(history, version -> version.publishedAt() == null ? 0 : responses.selectCount(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getSurveyId, surveyId)
                .eq(ResponseRow::getIsTest, false)
                .isNotNull(ResponseRow::getSubmittedAt)
                .lt(ResponseRow::getSubmittedAt, version.publishedAt())));
    }
}
