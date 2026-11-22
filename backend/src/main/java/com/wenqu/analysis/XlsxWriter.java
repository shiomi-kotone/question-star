package com.wenqu.analysis;

import com.wenqu.core.export.ResponseTable;
import com.wenqu.core.export.ResponseTable.Column;
import com.wenqu.core.export.SpreadsheetText;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * 把答卷表写成 xlsx（RPT-01）。第一张表是数据，第一行是变量名并冻结；第二张“变量说明”列出每列的题干和取值，
 * 数据表保持一行表头的长方形，统计软件能直接读。文字单元格同样防公式注入。
 */
final class XlsxWriter {

    /** Excel 单个单元格最多 32767 个字符。 */
    private static final int MAX_CELL = 32767;
    private static final int MIN_WIDTH = 8;
    private static final int MAX_WIDTH = 48;

    private XlsxWriter() {
    }

    static byte[] write(ResponseTable.Table table) {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle header = book.createCellStyle();
            Font bold = book.createFont();
            bold.setBold(true);
            header.setFont(bold);
            CellStyle time = book.createCellStyle();
            time.setDataFormat(book.getCreationHelper().createDataFormat().getFormat("yyyy-mm-dd hh:mm:ss"));

            Sheet data = book.createSheet("答卷");
            List<Column> columns = table.columns();
            int[] widths = new int[columns.size()];
            Row first = data.createRow(0);
            for (int c = 0; c < columns.size(); c++) {
                String name = SpreadsheetText.guard(columns.get(c).name());
                Cell cell = first.createCell(c);
                cell.setCellValue(name);
                cell.setCellStyle(header);
                widths[c] = displayWidth(name);
            }
            for (int r = 0; r < table.rows().size(); r++) {
                Row row = data.createRow(r + 1);
                List<Object> values = table.rows().get(r);
                for (int c = 0; c < values.size(); c++) {
                    Object value = values.get(c);
                    if (value == null) {
                        continue;
                    }
                    Cell cell = row.createCell(c);
                    switch (value) {
                        case Number number -> cell.setCellValue(number.doubleValue());
                        case LocalDateTime moment -> {
                            cell.setCellValue(moment);
                            cell.setCellStyle(time);
                        }
                        default -> cell.setCellValue(clip(SpreadsheetText.guard(String.valueOf(value))));
                    }
                    widths[c] = Math.max(widths[c], value instanceof LocalDateTime ? 19 : displayWidth(SpreadsheetText.format(value)));
                }
            }
            for (int c = 0; c < widths.length; c++) {
                data.setColumnWidth(c, Math.clamp(widths[c] + 2, MIN_WIDTH, MAX_WIDTH) * 256);
            }
            data.createFreezePane(0, 1);

            Sheet codebook = book.createSheet("变量说明");
            String[] titles = {"变量名", "说明", "取值"};
            Row top = codebook.createRow(0);
            for (int c = 0; c < titles.length; c++) {
                Cell cell = top.createCell(c);
                cell.setCellValue(titles[c]);
                cell.setCellStyle(header);
            }
            for (int i = 0; i < columns.size(); i++) {
                Column column = columns.get(i);
                Row row = codebook.createRow(i + 1);
                row.createCell(0).setCellValue(SpreadsheetText.guard(column.name()));
                row.createCell(1).setCellValue(clip(SpreadsheetText.guard(column.title())));
                row.createCell(2).setCellValue(clip(SpreadsheetText.guard(column.values())));
            }
            codebook.setColumnWidth(0, 24 * 256);
            codebook.setColumnWidth(1, 60 * 256);
            codebook.setColumnWidth(2, 60 * 256);
            codebook.createFreezePane(0, 1);

            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String clip(String text) {
        return text == null || text.length() <= MAX_CELL ? text : text.substring(0, MAX_CELL);
    }

    /** 大致的显示宽度：中文等全角字符算两个字符宽，只看第一行。 */
    static int displayWidth(String text) {
        if (text == null) {
            return 0;
        }
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\n' || ch == '\r') {
                break;
            }
            width += ch > 0x2E80 ? 2 : 1;
            if (width > MAX_WIDTH) {
                break;
            }
        }
        return width;
    }
}
