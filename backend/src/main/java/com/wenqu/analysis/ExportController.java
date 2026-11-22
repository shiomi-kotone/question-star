package com.wenqu.analysis;

import com.wenqu.analysis.ExportService.ExportFile;
import com.wenqu.core.stats.ResponseTrend;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 导出答卷（RPT-01）和回收趋势（ANA-01）。 */
@RestController
@RequestMapping("/api/v1")
public class ExportController {

    private final ExportService exports;
    private final TrendService trend;

    public ExportController(ExportService exports, TrendService trend) {
        this.exports = exports;
        this.trend = trend;
    }

    /**
     * 同步返回文件。文件名含中文，Content-Disposition 同时给 ASCII 的 filename 和 RFC 5987 编码的 filename*。
     *
     * @param states 逗号分隔，可选 submitted、flagged、invalid、in_progress，缺省 submitted,flagged
     */
    @GetMapping("/surveys/{id}/exports")
    public ResponseEntity<byte[]> export(
            @PathVariable Long id,
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(defaultValue = "false") boolean labels,
            @RequestParam(required = false) Long versionId,
            @RequestParam(required = false) String states) {
        ExportFile file = exports.export(id, format, labels, versionId, states);
        ContentDisposition disposition = ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType(file.contentType()))
                .body(file.content());
    }

    @GetMapping("/surveys/{id}/analysis/trend")
    public List<ResponseTrend.Day> trend(@PathVariable Long id, @RequestParam(defaultValue = "30") int days) {
        return trend.trend(id, days);
    }
}
