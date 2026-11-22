package com.wenqu.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.export.ResponseTable.Column;
import com.wenqu.core.export.ResponseTable.Table;
import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** RPT-01 的 xlsx：写出后用 POI 读回检查，不需要数据库。 */
class XlsxWriterTest {

    @Test
    void writesTypedCellsAndGuardsFormulas() throws Exception {
        Table table = new Table(
                List.of(new Column("编号", "答卷编号", ""), new Column("建议", "你的建议", ""), new Column("得分", "量表得分", ""),
                        new Column("开始时间", "", ""), new Column("备注", "", "")),
                List.of(new ArrayList<>(Arrays.asList(7L, "=HYPERLINK(\"x\")", -2.5, LocalDateTime.of(2026, 11, 1, 9, 5, 7), null))));
        try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(XlsxWriter.write(table)))) {
            Sheet sheet = book.getSheet("答卷");
            assertThat(sheet.getPaneInformation().isFreezePane()).isTrue();
            assertThat(sheet.getPaneInformation().getHorizontalSplitPosition()).isEqualTo((short) 1);
            Row row = sheet.getRow(1);
            assertThat(row.getCell(0).getNumericCellValue()).isEqualTo(7.0);
            assertThat(row.getCell(1).getCellType()).isEqualTo(CellType.STRING);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("'=HYPERLINK(\"x\")");
            // 数值类型的负数保持数值，不加单引号。
            assertThat(row.getCell(2).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(row.getCell(2).getNumericCellValue()).isEqualTo(-2.5);
            assertThat(row.getCell(3).getLocalDateTimeCellValue()).isEqualTo(LocalDateTime.of(2026, 11, 1, 9, 5, 7));
            assertThat(row.getCell(4)).isNull();
            // 列宽在 8 到 48 个字符之间。
            assertThat(sheet.getColumnWidth(0)).isBetween(8 * 256, 48 * 256);

            Sheet codebook = book.getSheet("变量说明");
            assertThat(codebook.getRow(0).getCell(0).getStringCellValue()).isEqualTo("变量名");
            assertThat(codebook.getRow(2).getCell(0).getStringCellValue()).isEqualTo("建议");
            assertThat(codebook.getRow(2).getCell(1).getStringCellValue()).isEqualTo("你的建议");
        }
    }

    @Test
    void displayWidthCountsWideCharactersTwice() {
        assertThat(XlsxWriter.displayWidth("abc")).isEqualTo(3);
        assertThat(XlsxWriter.displayWidth("答卷")).isEqualTo(4);
        assertThat(XlsxWriter.displayWidth("一行\n很长很长的第二行")).isEqualTo(4);
        assertThat(XlsxWriter.displayWidth(null)).isZero();
    }
}
