package com.wenqu.ai;

import com.wenqu.ai.AiService.GenerateResult;
import com.wenqu.ai.AiService.InsightResult;
import com.wenqu.ai.AiService.ReviewResult;
import com.wenqu.ai.AiService.Status;
import com.wenqu.ai.AiService.SuggestRequest;
import com.wenqu.ai.AiService.SuggestResult;
import com.wenqu.ai.AiService.Suggestion;
import com.wenqu.analysis.AnalysisController;
import com.wenqu.analysis.AnalysisService;
import com.wenqu.analysis.AnalysisService.CrosstabRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ai")
public class AiController {

    private final AiService ai;

    public AiController(AiService ai) {
        this.ai = ai;
    }

    @GetMapping("/status")
    public Status status() {
        return ai.status();
    }

    @PostMapping("/surveys/generate")
    public GenerateResult generate(@Valid @RequestBody GenerateRequest request) {
        return ai.generate(request.goal(), request.kind());
    }

    @PostMapping("/surveys/{id}/review")
    public ReviewResult review(@PathVariable Long id) {
        return ai.review(id);
    }

    /** AI-26：rq 和 hint 至少给一个，由服务层校验，返回 422。 */
    @PostMapping("/surveys/{id}/suggest-items")
    public SuggestResult suggestItems(@PathVariable Long id, @Valid @RequestBody SuggestItemsRequest request) {
        return ai.suggestItems(id, new SuggestRequest(request.rq(), request.blockId(), request.hint(), request.count()));
    }

    @PostMapping("/surveys/{id}/classify")
    public List<Suggestion> classify(@PathVariable Long id, @Valid @RequestBody ClassifyRequest request) {
        return ai.classify(id, request.framework());
    }

    /** AI-15：开放题的编码表建议。 */
    @PostMapping("/surveys/{id}/coding/{item}/codebook")
    public AiService.CodebookSuggestion codebook(@PathVariable Long id, @PathVariable String item) {
        return ai.suggestCodebook(id, item);
    }

    /** AI-15：按编码表给还没让 AI 看过的回答一批归类建议。 */
    @PostMapping("/surveys/{id}/coding/{item}/suggest")
    public AiService.CodingRun suggestCodes(@PathVariable Long id, @PathVariable String item) {
        return ai.suggestCodes(id, item);
    }

    @PostMapping("/surveys/{id}/insights")
    public InsightResult insights(@PathVariable Long id, @RequestBody InsightRequest request) {
        List<CrosstabRequest> crosstabs = request.crosstabs() == null ? List.of() : request.crosstabs();
        List<AnalysisService.CompareRequest> comparisons = request.comparisons() == null ? List.of() : request.comparisons();
        return ai.insights(id, crosstabs, comparisons, AnalysisController.correlation(request.correlation()), request.versionId(), request.filter(),
                Boolean.TRUE.equals(request.excludeFlagged()));
    }

    public record GenerateRequest(@NotBlank @Size(max = 2000) String goal, String kind) {}

    public record SuggestItemsRequest(String rq, String blockId, @Size(max = 500) String hint, @Min(1) @Max(6) Integer count) {}

    public record ClassifyRequest(@NotBlank String framework) {}

    /** versionId 为空时和分析页一样合并可比的版本（MGT-10）。 */
    public record InsightRequest(List<CrosstabRequest> crosstabs, List<AnalysisService.CompareRequest> comparisons, AnalysisController.CorrelationPair correlation,
                                 Long versionId, String filter, Boolean excludeFlagged) {}
}
