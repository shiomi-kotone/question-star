package com.wenqu.core.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.export.ResponseTable.Column;
import com.wenqu.core.export.ResponseTable.Table;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RPT-01 的 CSV 格式和防公式注入。期望的文本逐字手写。 */
class CsvWriterTest {

    private static Table table(List<String> names, List<List<Object>> rows) {
        return new Table(names.stream().map(name -> new Column(name, "", "")).toList(), rows);
    }

    private static List<Object> cells(Object... values) {
        return new ArrayList<>(Arrays.asList(values));
    }

    @Test
    void startsWithBomAndQuotesPerRfc4180() {
        Table table = table(List.of("编号", "建议", "时间", "得分"), List.of(
                cells(1L, "好,很好", LocalDateTime.of(2026, 11, 1, 9, 5, 7), 4.0),
                cells(2L, "他说\"不错\"", null, 2.50),
                cells(3L, "第一行\n第二行", null, null)));
        byte[] bytes = CsvWriter.write(table);
        assertThat(Arrays.copyOf(bytes, 3)).containsExactly(0xEF, 0xBB, 0xBF);
        String text = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertThat(text).isEqualTo("编号,建议,时间,得分\r\n"
                + "1,\"好,很好\",2026-11-01 09:05:07,4\r\n"
                + "2,\"他说\"\"不错\"\"\",,2.5\r\n"
                + "3,\"第一行\n第二行\",,\r\n");
    }

    @Test
    void textThatLooksLikeAFormulaGetsAQuote() {
        Table table = table(List.of("a", "b", "c", "d", "e", "f", "g", "h"), List.of(
                cells("=SUM(A1)", "+1", "-5", "@cmd", "\tx", "\rx", -5L, -2.5)));
        String text = new String(CsvWriter.write(table), StandardCharsets.UTF_8).substring(1);
        // 文字一律加单引号；最后两列是数值类型的负数，原样输出。含 \r 的字段按 RFC 4180 加双引号。
        assertThat(text).isEqualTo("a,b,c,d,e,f,g,h\r\n"
                + "'=SUM(A1),'+1,'-5,'@cmd,'\tx,\"'\rx\",-5,-2.5\r\n");
    }

    @Test
    void guardLeavesOrdinaryTextAlone() {
        assertThat(SpreadsheetText.guard("正常文字")).isEqualTo("正常文字");
        assertThat(SpreadsheetText.guard("a=b")).isEqualTo("a=b");
        assertThat(SpreadsheetText.guard("")).isEmpty();
        assertThat(SpreadsheetText.guard(null)).isNull();
        assertThat(SpreadsheetText.guard("-")).isEqualTo("'-");
    }

    @Test
    void headerNamesAreGuardedToo() {
        Table table = table(List.of("=x"), List.of());
        assertThat(new String(CsvWriter.write(table), StandardCharsets.UTF_8).substring(1)).isEqualTo("'=x\r\n");
    }
}
