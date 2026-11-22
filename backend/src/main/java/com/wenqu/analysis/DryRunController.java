package com.wenqu.analysis;

import com.wenqu.analysis.ExportService.ExportFile;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 发布前空跑（CHK-18）。不依赖 AI，也不写数据库。 */
@RestController
@RequestMapping("/api/v1")
public class DryRunController {

    private final DryRunService dryRuns;

    public DryRunController(DryRunService dryRuns) {
        this.dryRuns = dryRuns;
    }

    @PostMapping("/surveys/{id}/dry-run")
    public Map<String, Object> run(@PathVariable Long id, @RequestBody(required = false) DryRunRequest request) {
        DryRunRequest body = request == null ? new DryRunRequest(null, null) : request;
        return dryRuns.report(id, body.count(), body.seed());
    }

    @GetMapping("/surveys/{id}/dry-run/export")
    public ResponseEntity<byte[]> export(
            @PathVariable Long id,
            @RequestParam(required = false) Integer count,
            @RequestParam(required = false) String seed,
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(defaultValue = "false") boolean labels) {
        ExportFile file = dryRuns.export(id, count, seed, format, labels);
        ContentDisposition disposition = ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType(file.contentType()))
                .body(file.content());
    }

    public record DryRunRequest(Integer count, String seed) {}
}
