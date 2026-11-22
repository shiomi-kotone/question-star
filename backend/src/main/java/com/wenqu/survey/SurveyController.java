package com.wenqu.survey;

import com.wenqu.core.stats.ResponseOverview;
import com.wenqu.survey.SurveyService.DraftView;
import com.wenqu.survey.SurveyService.PageResult;
import com.wenqu.survey.SurveyService.PreviewView;
import com.wenqu.survey.SurveyService.SurveyDetail;
import com.wenqu.survey.SurveyService.SurveySummary;
import com.wenqu.survey.SurveyService.VersionSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/surveys")
public class SurveyController {

    private final SurveyService service;
    private final VersionService versionService;

    public SurveyController(SurveyService service, VersionService versionService) {
        this.versionService = versionService;
        this.service = service;
    }

    @GetMapping
    public PageResult<SurveySummary> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String state,
            @RequestParam(defaultValue = "false") boolean trashed,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.list(q, state, trashed, page, pageSize);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SurveyDetail create(@Valid @RequestBody CreateRequest request) {
        return service.create(request.title(), request.kind(), request.definition(), request.template());
    }

    @GetMapping("/{id}")
    public SurveyDetail get(@PathVariable Long id) {
        return service.get(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }

    @PostMapping("/{id}/restore")
    public SurveyDetail restore(@PathVariable Long id) {
        return service.restore(id);
    }

    @PostMapping("/{id}/duplicate")
    public SurveyDetail duplicate(@PathVariable Long id) {
        return service.duplicate(id);
    }

    @GetMapping("/{id}/draft")
    public DraftView draft(@PathVariable Long id) {
        return service.draft(id);
    }

    @PutMapping("/{id}/draft")
    public Map<String, Integer> saveDraft(@PathVariable Long id, @Valid @RequestBody SaveDraftRequest request) {
        return Map.of("revision", service.saveDraft(id, request.revision(), request.definition()));
    }

    @PostMapping("/{id}/check")
    public Map<String, Object> check(@PathVariable Long id) {
        return service.check(id);
    }

    @GetMapping("/{id}/preview")
    public PreviewView preview(@PathVariable Long id) {
        return service.preview(id);
    }

    @PostMapping("/{id}/publish")
    public SurveyDetail publish(@PathVariable Long id, @RequestBody(required = false) PublishRequest request) {
        return service.publish(id, request != null && Boolean.TRUE.equals(request.acknowledgeWarnings()),
                request != null && Boolean.TRUE.equals(request.acknowledgeBreaking()));
    }

    @PostMapping("/{id}/{action:pause|resume|end|reopen|archive|unarchive}")
    public SurveyDetail changeState(@PathVariable Long id, @PathVariable String action) {
        return service.changeState(id, action);
    }

    @GetMapping("/{id}/versions")
    public List<VersionSummary> versions(@PathVariable Long id) {
        return service.versions(id);
    }

    /** MGT-10：a、b 是版本编号、draft 或 published。 */
    @GetMapping("/{id}/versions/{a}/diff/{b}")
    public VersionService.DiffView diff(@PathVariable Long id, @PathVariable String a, @PathVariable String b) {
        return versionService.diff(id, a, b);
    }

    /** MGT-11：把这个版本的内容恢复成草稿。 */
    @PostMapping("/{id}/versions/{number}/rollback")
    public VersionService.RollbackView rollback(@PathVariable Long id, @PathVariable int number, @Valid @RequestBody RollbackRequest request) {
        return versionService.rollback(id, number, request.revision());
    }

    @GetMapping("/{id}/overview")
    public ResponseOverview overview(@PathVariable Long id) {
        return service.overview(id);
    }

    /** template：模板 key（MGT-13），给了就用模板的定义和类型，kind 以模板为准。 */
    public record CreateRequest(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 32) String kind, JsonNode definition, String template) {}

    public record SaveDraftRequest(@NotNull Integer revision, JsonNode definition) {}

    /** acknowledgeBreaking：确认相对当前发布版本的破坏性改动（MGT-10）。 */
    public record PublishRequest(Boolean acknowledgeWarnings, Boolean acknowledgeBreaking) {}

    public record RollbackRequest(@NotNull Integer revision) {}
}
