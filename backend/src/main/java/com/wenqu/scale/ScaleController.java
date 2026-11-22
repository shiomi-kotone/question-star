package com.wenqu.scale;

import com.wenqu.common.CurrentUser;
import com.wenqu.core.scale.ScaleScorer.ScoreResult;
import com.wenqu.scale.ScaleLibraryService.ImportResult;
import com.wenqu.scale.ScaleLibraryService.ScaleDetail;
import com.wenqu.scale.ScaleLibraryService.ScaleSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/scales")
public class ScaleController {

    private final ScaleLibraryService library;
    private final CurrentUser user;

    public ScaleController(ScaleLibraryService library, CurrentUser user) {
        this.library = library;
        this.user = user;
    }

    @GetMapping
    public List<ScaleSummary> list() {
        return library.list();
    }

    @GetMapping("/{slug}")
    public ScaleDetail detail(@PathVariable String slug) {
        return library.detail(slug);
    }

    /** 量表库是全站共用的，只有管理员能导入（ACC-02）。 */
    @PostMapping("/import")
    public ImportResult importScale(@RequestBody String source) {
        user.requireAdmin();
        return library.importScale(source);
    }

    @PostMapping("/{slug}/score")
    public List<ScoreResult> score(@PathVariable String slug, @Valid @RequestBody ScoreRequest request) {
        return library.score(slug, request.answers());
    }

    public record ScoreRequest(@NotEmpty Map<String, Integer> answers) {}
}
