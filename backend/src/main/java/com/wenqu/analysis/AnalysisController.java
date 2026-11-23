package com.wenqu.analysis;

import com.wenqu.analysis.AnalysisService.Summary;
import com.wenqu.analysis.ResponseService.ResponseDetail;
import com.wenqu.analysis.ResponseService.ResponsePage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AnalysisController {

    private final ResponseService responses;
    private final AnalysisService analysis;
    private final ReportService reports;

    public AnalysisController(ResponseService responses, AnalysisService analysis, ReportService reports) {
        this.reports = reports;
        this.responses = responses;
        this.analysis = analysis;
    }

    @GetMapping("/surveys/{id}/responses")
    public ResponsePage list(
            @PathVariable Long id,
            @RequestParam(required = false) String state,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String filter) {
        return responses.list(id, state, page, pageSize, filter);
    }

    @GetMapping("/responses/{id}")
    public ResponseDetail detail(@PathVariable Long id) {
        return responses.detail(id);
    }

    @GetMapping("/surveys/{id}/analysis/scales")
    public List<Map<String, Object>> scales(
            @PathVariable Long id,
            @RequestParam(required = false) Long versionId,
            @RequestParam(required = false) String filter,
            @RequestParam(defaultValue = "false") boolean excludeFlagged) {
        return analysis.scales(id, versionId, filter, excludeFlagged);
    }

    @PostMapping("/responses/{id}/invalidate")
    public ResponseDetail invalidate(@PathVariable Long id) {
        return responses.invalidate(id);
    }

    @PostMapping("/responses/{id}/restore")
    public ResponseDetail restore(@PathVariable Long id) {
        return responses.restore(id);
    }

    /** RSP-06：批量标记无效或恢复，请求体 {action: "invalidate" | "restore", ids}。 */
    @PostMapping("/surveys/{id}/responses/batch")
    public ResponseService.BatchResult batch(@PathVariable Long id, @RequestBody BatchRequest request) {
        return responses.batch(id, request.action(), request.ids());
    }

    public record BatchRequest(String action, List<Long> ids) {}

    /** RES-04、RPT-04：按研究问题分章的研究报告，范围参数同分题统计。 */
    @GetMapping("/surveys/{id}/analysis/report")
    public Map<String, Object> report(
            @PathVariable Long id,
            @RequestParam(required = false) Long versionId,
            @RequestParam(required = false) String filter,
            @RequestParam(defaultValue = "false") boolean excludeFlagged) {
        return reports.report(id, versionId, filter, excludeFlagged);
    }

    @GetMapping("/surveys/{id}/analysis/summary")
    public Summary summary(
            @PathVariable Long id,
            @RequestParam(required = false) Long versionId,
            @RequestParam(required = false) String filter,
            @RequestParam(defaultValue = "false") boolean excludeFlagged) {
        return analysis.summary(id, versionId, filter, excludeFlagged);
    }

    @GetMapping("/surveys/{id}/analysis/compare/variables")
    public Map<String, Object> compareVariables(@PathVariable Long id, @RequestParam(required = false) Long versionId) {
        return analysis.compareVariables(id, versionId);
    }

    /** ANA-06、ANA-08 组间比较：不依赖 AI。 */
    @PostMapping("/surveys/{id}/analysis/compare")
    public Map<String, Object> compare(@PathVariable Long id, @Valid @RequestBody CompareRequest request) {
        return analysis.compare(id, request.group(), request.outcome(), request.versionId(), request.filter(), Boolean.TRUE.equals(request.excludeFlagged()));
    }

    /** ANA-13：变量列表用组间比较的数值结果（/analysis/compare/variables 的 outcomes）。 */
    @PostMapping("/surveys/{id}/analysis/correlation")
    public Map<String, Object> correlation(@PathVariable Long id, @RequestBody CorrelationRequest request) {
        return analysis.correlation(id, request.variables(), request.method(), request.versionId(), request.filter(), Boolean.TRUE.equals(request.excludeFlagged()));
    }

    @PostMapping("/surveys/{id}/analysis/crosstab")
    public Map<String, Object> crosstab(@PathVariable Long id, @Valid @RequestBody CrosstabRequest request) {
        return analysis.crosstab(id, request.row(), request.column(), request.versionId(), request.filter(), Boolean.TRUE.equals(request.excludeFlagged()));
    }

    /** ANA-19 结论体检：不依赖 AI，模型关闭时照常可用。 */
    @PostMapping("/surveys/{id}/analysis/robustness")
    public Map<String, Object> robustness(@PathVariable Long id, @Valid @RequestBody RobustnessRequest request) {
        List<AnalysisService.CrosstabRequest> crosstabs = request.crosstabs() == null ? List.of()
                : request.crosstabs().stream().map(pair -> new AnalysisService.CrosstabRequest(pair.row(), pair.column())).toList();
        List<AnalysisService.CompareRequest> comparisons = comparisons(request.comparisons());
        String channel = request.channel() == null || request.channel().isBlank() ? null : request.channel();
        return analysis.robustness(id, request.versionId(), request.filter(), crosstabs, comparisons, correlation(request.correlation()), channel);
    }

    @GetMapping("/surveys/{id}/analysis/robustness/channels")
    public List<Map<String, Object>> robustnessChannels(@PathVariable Long id, @RequestParam(required = false) Long versionId) {
        return analysis.robustnessChannels(id, versionId);
    }

    public record CrosstabRequest(@NotBlank String row, @NotBlank String column, Long versionId, String filter, Boolean excludeFlagged) {}

    /** method：auto（默认）、pearson、spearman。 */
    public record CorrelationRequest(List<String> variables, String method, Long versionId, String filter, Boolean excludeFlagged) {}

    public record CrosstabPair(@NotBlank String row, @NotBlank String column) {}

    public record CompareRequest(@NotBlank String group, @NotBlank String outcome, Long versionId, String filter, Boolean excludeFlagged) {}

    public record ComparePair(@NotBlank String group, @NotBlank String outcome) {}

    /** 分析页“相关分析”算过的那组变量和方法（ANA-13）。 */
    public record CorrelationPair(List<String> variables, String method) {}

    /** 可复现包（RPT-10）：和分析页同样的范围和选择。 */
    public record PackageRequest(Long versionId, String filter, Boolean excludeFlagged, List<@Valid CrosstabPair> crosstabs,
                                 List<@Valid ComparePair> comparisons, CorrelationPair correlation) {}

    public record RobustnessRequest(Long versionId, String filter, List<@Valid CrosstabPair> crosstabs, List<@Valid ComparePair> comparisons,
                                    CorrelationPair correlation, String channel) {}

    public static AnalysisService.CorrelationSelection correlation(CorrelationPair pair) {
        return pair == null || pair.variables() == null || pair.variables().isEmpty() ? null : new AnalysisService.CorrelationSelection(pair.variables(), pair.method());
    }

    static List<AnalysisService.CompareRequest> comparisons(List<ComparePair> pairs) {
        return pairs == null ? List.of() : pairs.stream().map(pair -> new AnalysisService.CompareRequest(pair.group(), pair.outcome())).toList();
    }
}
