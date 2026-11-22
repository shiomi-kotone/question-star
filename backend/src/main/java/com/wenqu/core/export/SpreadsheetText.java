package com.wenqu.core.export;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 单元格转文字和防公式注入（RPT-01）。
 *
 * <p>填写者写的文字以 = + - @ 或制表符、回车开头时，Excel、WPS 打开 CSV 会把它当公式执行（CSV 注入）。
 * 这类文字前面加一个单引号，表格软件就按文字显示。只处理文字单元格，数值类型的负数不受影响。
 */
public final class SpreadsheetText {

    public static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private SpreadsheetText() {
    }

    public static String guard(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        char first = text.charAt(0);
        boolean risky = first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r';
        return risky ? "'" + text : text;
    }

    /** CSV 里的文字形式：缺失是空串，数字不带多余的零，时间精确到秒，文字经过 {@link #guard}。 */
    public static String format(Object value) {
        return switch (value) {
            case null -> "";
            case Double number -> number.isNaN() || number.isInfinite() ? "" : BigDecimal.valueOf(number).stripTrailingZeros().toPlainString();
            case Number number -> number.toString();
            case LocalDateTime time -> time.format(TIME);
            default -> guard(String.valueOf(value));
        };
    }
}
