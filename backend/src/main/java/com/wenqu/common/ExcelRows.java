package com.wenqu.common;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

/** 读上传的 Excel 第一张表（导入名单用；规则和批量建题的读取相同）。格子按显示的样子转成文字，行号从 1 开始。 */
public final class ExcelRows {

    public static final long MAX_BYTES = 1024 * 1024;

    private ExcelRows() {}

    /** lines 是每一行在表格里的行号；完全空白的行不在里面。 */
    public record Sheet1(List<List<String>> rows, List<Integer> lines) {}

    public static Sheet1 read(MultipartFile file, int maxRows) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw invalid("上传不超过 1 MB 的 Excel 文件");
        }
        List<List<String>> rows = new ArrayList<>();
        List<Integer> lines = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (InputStream in = file.getInputStream(); Workbook book = WorkbookFactory.create(in)) {
            Sheet sheet = book.getSheetAt(0);
            for (Row row : sheet) {
                if (rows.size() >= maxRows) {
                    break;
                }
                List<String> cells = new ArrayList<>();
                boolean blank = true;
                for (int c = 0; c < Math.max(row.getLastCellNum(), 0); c++) {
                    Cell cell = row.getCell(c);
                    String text = cell == null ? "" : formatter.formatCellValue(cell);
                    blank &= text.isBlank();
                    cells.add(text);
                }
                if (!blank) {
                    rows.add(cells);
                    lines.add(row.getRowNum() + 1);
                }
            }
        } catch (IOException | RuntimeException e) {
            throw invalid("读不了这个文件，请上传 .xlsx 或 .xls 格式的 Excel");
        }
        return new Sheet1(rows, lines);
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "IMPORT_INVALID", message);
    }
}
