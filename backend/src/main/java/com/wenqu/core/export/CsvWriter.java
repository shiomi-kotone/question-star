package com.wenqu.core.export;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 把答卷表写成 CSV（RPT-01）：UTF-8 带 BOM，Excel 直接双击打开中文不乱码；逗号分隔，行尾 CRLF；
 * 按 RFC 4180，含逗号、双引号、换行的字段用双引号括起，字段里的双引号写两次。只有一行表头（变量名）。
 */
public final class CsvWriter {

    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private CsvWriter() {
    }

    public static byte[] write(ResponseTable.Table table) {
        StringBuilder text = new StringBuilder();
        line(text, table.columns().stream().map(column -> SpreadsheetText.guard(column.name())).toList());
        for (List<Object> row : table.rows()) {
            line(text, row.stream().map(SpreadsheetText::format).toList());
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(BOM);
        out.writeBytes(text.toString().getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private static void line(StringBuilder text, List<String> fields) {
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                text.append(',');
            }
            text.append(quote(fields.get(i)));
        }
        text.append("\r\n");
    }

    static String quote(String field) {
        boolean needs = field.indexOf(',') >= 0 || field.indexOf('"') >= 0 || field.indexOf('\n') >= 0 || field.indexOf('\r') >= 0;
        return needs ? '"' + field.replace("\"", "\"\"") + '"' : field;
    }
}
