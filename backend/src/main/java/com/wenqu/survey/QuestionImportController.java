package com.wenqu.survey;

import com.wenqu.common.BusinessException;
import com.wenqu.core.importing.QuestionImport;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 批量建题（EDT-12、EDT-13）：只解析、返回建议的题目，不改问卷；研究者在编辑器里预览后再加进去。
 * Excel 只读第一张表，最多 {@link #MAX_ROWS} 行，文件不超过 1 MB。
 */
@RestController
@RequestMapping("/api/v1/surveys/{id}/import-questions")
public class QuestionImportController {

    static final int MAX_ROWS = 1000;
    static final int MAX_TEXT = 100_000;
    static final long MAX_BYTES = 1024 * 1024;

    private final SurveyAccess access;

    public QuestionImportController(SurveyAccess access) {
        this.access = access;
    }

    public record TextRequest(String text) {}

    @PostMapping("/text")
    public QuestionImport.Result text(@PathVariable Long id, @RequestBody TextRequest request) {
        access.active(id);
        String text = request.text() == null ? "" : request.text();
        if (text.isBlank() || text.length() > MAX_TEXT) {
            throw invalid("粘贴 1～" + MAX_TEXT + " 个字的题目文字");
        }
        return QuestionImport.parseText(text);
    }

    @PostMapping("/excel")
    public QuestionImport.Result excel(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        access.active(id);
        if (file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw invalid("上传不超过 1 MB 的 Excel 文件");
        }
        List<List<String>> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (InputStream in = file.getInputStream(); Workbook book = WorkbookFactory.create(in)) {
            Sheet sheet = book.getSheetAt(0);
            for (Row row : sheet) {
                if (rows.size() >= MAX_ROWS) {
                    break;
                }
                List<String> cells = new ArrayList<>();
                for (int c = 0; c < Math.max(row.getLastCellNum(), 0); c++) {
                    Cell cell = row.getCell(c);
                    cells.add(cell == null ? "" : formatter.formatCellValue(cell));
                }
                rows.add(cells);
            }
        } catch (IOException | RuntimeException e) {
            throw invalid("读不了这个文件，请上传 .xlsx 或 .xls 格式的 Excel");
        }
        return QuestionImport.fromRows(rows);
    }

    /** 带表头和两行示例的模板。 */
    @GetMapping("/template")
    public ResponseEntity<byte[]> template(@PathVariable Long id) {
        access.active(id);
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("题目");
            String[][] rows = {
                    {"题目", "题型", "选项", "必答", "变量名", "说明"},
                    {"你目前的年级是？", "单选", "大一|大二|大三|大四", "是", "grade", ""},
                    {"你主要在哪些场景使用 AI？", "多选", "写作|编程|复习|其他（请注明）", "是", "", "可以多选"},
                    {"你对课程还有什么建议？", "简答", "", "否", "", ""},
            };
            for (int r = 0; r < rows.length; r++) {
                Row row = sheet.createRow(r);
                for (int c = 0; c < rows[r].length; c++) {
                    row.createCell(c).setCellValue(rows[r][c]);
                }
            }
            for (int c = 0; c < rows[0].length; c++) {
                sheet.setColumnWidth(c, (c == 0 || c == 2 ? 32 : 10) * 256);
            }
            book.write(out);
            ContentDisposition disposition = ContentDisposition.attachment().filename("批量建题模板.xlsx", StandardCharsets.UTF_8).build();
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "IMPORT_INVALID", message);
    }
}
