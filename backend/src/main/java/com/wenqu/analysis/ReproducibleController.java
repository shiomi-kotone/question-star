package com.wenqu.analysis;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 可复现包（RPT-10）。范围和选择和分析页相同，不依赖 AI。 */
@RestController
@RequestMapping("/api/v1")
public class ReproducibleController {

    private final ReproducibleService packages;

    public ReproducibleController(ReproducibleService packages) {
        this.packages = packages;
    }

    @PostMapping("/surveys/{id}/analysis/package")
    public ResponseEntity<byte[]> build(@PathVariable Long id, @RequestBody AnalysisController.PackageRequest request) {
        List<AnalysisService.CrosstabRequest> crosstabs = request.crosstabs() == null ? List.of()
                : request.crosstabs().stream().map(pair -> new AnalysisService.CrosstabRequest(pair.row(), pair.column())).toList();
        ReproducibleService.PackageFile file = packages.build(id, request.versionId(), request.filter(), Boolean.TRUE.equals(request.excludeFlagged()),
                crosstabs, AnalysisController.comparisons(request.comparisons()), AnalysisController.correlation(request.correlation()));
        ContentDisposition disposition = ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(file.content());
    }
}
