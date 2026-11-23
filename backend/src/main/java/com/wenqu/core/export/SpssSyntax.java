package com.wenqu.core.export;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 导出 SPSS（RPT-02）：生成一份 SPSS 语法（.sps），读取同时导出的原始值 CSV，设置变量名、变量标签和取值标签。
 * 不写二进制 .sav：语法文件是纯文本，研究者能看懂每一步，也能在 PSPP 里运行。
 *
 * <pre>
 * 变量名   用导出列名；不符合 SPSS 规则的字符换成下划线，不以字母开头时加 V，最长 64 字节，保留字和重名加序号
 * 类型     一列全是数字时是数值（整数 F 格式不带小数，否则保留最多 4 位小数），否则是字符串 A，宽度取最长值的字节数
 * 标签     变量标签是题干；取值标签来自列说明里的“值=文字”，数值变量只用能转成数字的值
 * 文字     单引号写成两个；变量标签最多 250 字节，取值标签最多 120 字节，超出截断
 * </pre>
 */
public final class SpssSyntax {

    public static final int MAX_NAME_BYTES = 64;
    public static final int MAX_VARIABLE_LABEL = 250;
    public static final int MAX_VALUE_LABEL = 120;
    private static final Set<String> RESERVED = Set.of("ALL", "AND", "BY", "EQ", "GE", "GT", "LE", "LT", "NE", "NOT", "OR", "TO", "WITH");

    private SpssSyntax() {
    }

    /** syntax 是 .sps 的内容；names 是导出列名 → SPSS 变量名（顺序同列）。 */
    public record Result(String syntax, Map<String, String> names) {}

    public static Result write(ResponseTable.Table table, String dataFile, String title) {
        List<ResponseTable.Column> columns = table.columns();
        // 按列的位置记变量名：题目的变量名可能和系统列同名（比如“状态”），按列名记会把两列合成一个（外审第 18 条）。
        List<String> variables = new ArrayList<>();
        Map<String, String> names = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>();
        for (ResponseTable.Column column : columns) {
            String variable = unique(name(column.name()), taken);
            variables.add(variable);
            names.putIfAbsent(column.name(), variable);
        }
        StringBuilder out = new StringBuilder();
        out.append("* Encoding: UTF-8.\n");
        // 注释到行尾的英文句点才结束，所以每行注释都以 . 结尾，注释里的句点换成全角
        out.append("* 问渠导出：").append(comment(title)).append(" .\n");
        out.append("* 数据文件是同时导出的 ").append(comment(dataFile)).append("，把这个语法文件和数据文件放在同一个文件夹，或者把下面 /FILE 改成数据文件的完整路径 .\n");
        out.append("SET UNICODE=ON.\n");
        out.append("GET DATA\n  /TYPE=TXT\n  /FILE='").append(quote(dataFile)).append("'\n  /ENCODING='UTF8'\n  /DELCASE=LINE\n  /DELIMITERS=\",\"\n")
                .append("  /QUALIFIER='\"'\n  /ARRANGEMENT=DELIMITED\n  /FIRSTCASE=2\n  /VARIABLES=\n");
        List<Boolean> numeric = new ArrayList<>();
        for (int c = 0; c < columns.size(); c++) {
            boolean isNumber = true;
            boolean seen = false;
            int decimals = 0;
            int width = 1;
            for (List<Object> row : table.rows()) {
                Object value = c < row.size() ? row.get(c) : null;
                if (value == null) {
                    continue;
                }
                seen = true;
                if (value instanceof Number number) {
                    decimals = Math.max(decimals, Math.min(4, Math.max(0, new BigDecimal(number.toString()).stripTrailingZeros().scale())));
                } else {
                    isNumber = false;
                }
                width = Math.max(width, text(value).getBytes(StandardCharsets.UTF_8).length);
            }
            boolean asNumber = isNumber && seen;
            numeric.add(asNumber);
            String format = asNumber ? "F" + Math.max(8, 8 + decimals) + "." + decimals : "A" + Math.min(32767, width);
            out.append("    ").append(variables.get(c)).append(' ').append(format).append('\n');
        }
        out.append("CACHE.\nEXECUTE.\n");
        out.append("VARIABLE LABELS\n");
        for (int c = 0; c < columns.size(); c++) {
            ResponseTable.Column column = columns.get(c);
            String label = column.title() == null || column.title().isBlank() ? column.name() : column.title();
            out.append(c == 0 ? "  " : "  /").append(variables.get(c)).append(" '").append(quote(truncate(label, MAX_VARIABLE_LABEL))).append("'\n");
        }
        out.append(".\n");
        List<String> valueLabels = new ArrayList<>();
        for (int c = 0; c < columns.size(); c++) {
            // 优先用结构化的取值标签；只有说明文字的列才去解析“值=文字；值=文字”。
            Map<String, String> labels = columns.get(c).labels().isEmpty() ? values(columns.get(c).values()) : columns.get(c).labels();
            StringBuilder line = new StringBuilder();
            for (Map.Entry<String, String> entry : labels.entrySet()) {
                String key;
                if (numeric.get(c)) {
                    try {
                        key = new BigDecimal(entry.getKey()).stripTrailingZeros().toPlainString();
                    } catch (NumberFormatException e) {
                        continue;
                    }
                } else {
                    key = "'" + quote(entry.getKey()) + "'";
                }
                line.append(' ').append(key).append(" '").append(quote(truncate(entry.getValue(), MAX_VALUE_LABEL))).append('\'');
            }
            if (!line.isEmpty()) {
                valueLabels.add(variables.get(c) + line);
            }
        }
        if (!valueLabels.isEmpty()) {
            out.append("VALUE LABELS\n");
            for (int i = 0; i < valueLabels.size(); i++) {
                out.append(i == 0 ? "  " : "  /").append(valueLabels.get(i)).append('\n');
            }
            out.append(".\n");
        }
        out.append("EXECUTE.\n");
        return new Result(out.toString(), names);
    }

    /** 列说明里的“值=文字；值=文字”。没有等号的一段属于前一个文字（文字本身带全角分号，如“满意；但偏贵”）。 */
    static Map<String, String> values(String description) {
        Map<String, String> labels = new LinkedHashMap<>();
        if (description == null || description.isBlank()) {
            return labels;
        }
        String lastKey = null;
        for (String part : description.split("；")) {
            int equals = part.indexOf('=');
            if (equals > 0 && equals < part.length() - 1) {
                lastKey = part.substring(0, equals).strip();
                labels.put(lastKey, part.substring(equals + 1).strip());
            } else if (lastKey != null) {
                labels.put(lastKey, labels.get(lastKey) + "；" + part.strip());
            }
        }
        return labels;
    }

    /** SPSS 变量名：字母开头，字母、数字、下划线、点，不以点或下划线结尾。中文算字母（Unicode 模式）。 */
    static String name(String raw) {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < raw.length(); ) {
            int codePoint = raw.codePointAt(i);
            boolean ok = Character.isLetterOrDigit(codePoint) || codePoint == '_' || codePoint == '.';
            name.appendCodePoint(ok ? codePoint : '_');
            i += Character.charCount(codePoint);
        }
        String clean = name.toString().replaceAll("_{2,}", "_");
        if (clean.isEmpty() || !Character.isLetter(clean.codePointAt(0))) {
            clean = "V" + clean;
        }
        while (clean.getBytes(StandardCharsets.UTF_8).length > MAX_NAME_BYTES) {
            clean = clean.substring(0, clean.offsetByCodePoints(0, clean.codePointCount(0, clean.length()) - 1));
        }
        while (clean.endsWith(".") || clean.endsWith("_")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean.isEmpty() ? "V" : clean;
    }

    private static String unique(String base, Set<String> taken) {
        String candidate = RESERVED.contains(base.toUpperCase(Locale.ROOT)) ? base + "_1" : base;
        int suffix = 2;
        while (!taken.add(candidate.toUpperCase(Locale.ROOT))) {
            String tail = "_" + suffix++;
            String head = base;
            while ((head + tail).getBytes(StandardCharsets.UTF_8).length > MAX_NAME_BYTES) {
                head = head.substring(0, head.length() - 1);
            }
            candidate = head + tail;
        }
        return candidate;
    }

    private static String text(Object value) {
        if (value instanceof TemporalAccessor) {
            return "yyyy-mm-dd hh:mm:ss";
        }
        return String.valueOf(value);
    }

    private static String quote(String text) {
        return text.replace("'", "''").replace("\r", " ").replace("\n", " ");
    }

    /** 注释里的换行和句点会提前结束注释，换掉。 */
    private static String comment(String text) {
        return text == null ? "" : text.replace("\r", " ").replace("\n", " ").replace(".", "．");
    }

    private static String truncate(String text, int maxBytes) {
        String result = text;
        while (result.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
            result = result.substring(0, result.offsetByCodePoints(0, result.codePointCount(0, result.length()) - 1));
        }
        return result;
    }
}
