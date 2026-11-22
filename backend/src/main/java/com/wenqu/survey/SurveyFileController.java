package com.wenqu.survey;

import com.wenqu.survey.SurveyFileService.ExportedFile;
import com.wenqu.survey.SurveyFileService.ImportCheck;
import com.wenqu.survey.SurveyService.SurveyDetail;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** 问卷文件的导出和导入（MGT-15）。 */
@RestController
@RequestMapping("/api/v1/surveys")
public class SurveyFileController {

    private final SurveyFileService files;

    public SurveyFileController(SurveyFileService files) {
        this.files = files;
    }

    /** version 是 draft（缺省）、published 或版本号。 */
    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> export(@PathVariable Long id, @RequestParam(required = false) String version) {
        ExportedFile file = files.export(id, version);
        ContentDisposition disposition = ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.APPLICATION_JSON)
                .body(file.content());
    }

    @PostMapping("/import/check")
    public ImportCheck check(@RequestBody ImportRequest request) {
        return files.check(request.file());
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.CREATED)
    public SurveyDetail importFile(@RequestBody ImportRequest request) {
        return files.importFile(request.file(), request.title());
    }

    /** file 是文件里的 JSON 原样；title 只在导入时用，缺省取文件里的标题。 */
    public record ImportRequest(JsonNode file, String title) {}
}
