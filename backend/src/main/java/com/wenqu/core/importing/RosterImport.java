package com.wenqu.core.importing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 导入名单（DST-11）：从 Excel 复制过来的表格（制表符分隔）、逗号分隔的文本，或 Excel 文件的行。
 *
 * <ul>
 *   <li>第一行是表头。第一列是名字（表头写什么都行，比如“姓名”“学号”），名单里不能重复。</li>
 *   <li>表头是“邮箱”“手机”“联系方式”之类的列是联系方式，只用来在作者自己的邮件程序里打开提醒。</li>
 *   <li>其他列是属性，问卷里声明为 invite 来源的同名隐藏字段从这里取值，比如“班级”。</li>
 *   <li>有任何一行不对就整批不导入，问题按行号列出。</li>
 * </ul>
 */
public final class RosterImport {

    public static final int MAX_ROWS = 2000;
    public static final int MAX_ATTRIBUTES = 10;
    public static final int LABEL_LIMIT = 100;
    public static final int VALUE_LIMIT = 200;
    public static final int HEADER_LIMIT = 32;
    private static final Set<String> CONTACT_HEADERS = Set.of("联系方式", "邮箱", "电子邮箱", "电子邮件", "邮件", "email", "e-mail", "mail",
            "手机", "手机号", "手机号码", "电话");

    private RosterImport() {}

    public record Row(int line, String label, String contact, Map<String, String> attributes) {}

    public record Problem(int line, String message) {}

    /** @param labelHeader 第一列的表头；contactHeader 没有联系方式列时为 null */
    public record Result(String labelHeader, String contactHeader, List<String> attributes, List<Row> rows, List<Problem> problems) {
        public boolean ok() {
            return problems.isEmpty();
        }
    }

    public static Result parseText(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<Integer> lines = new ArrayList<>();
        String[] raw = (text == null ? "" : text).replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        Character delimiter = null;
        for (int i = 0; i < raw.length; i++) {
            String line = raw[i];
            if (line.isBlank()) {
                continue;
            }
            if (delimiter == null) {
                // 看表头：有制表符就是从表格复制的，否则按逗号（中文逗号也算）。
                delimiter = line.indexOf('\t') >= 0 ? '\t' : ',';
            }
            // 中文逗号只在引号外当分隔符，引号里的原样保留（外审第 21 条）。
            rows.add(delimiter == '\t' ? List.of(line.split("\t", -1)) : csv(line));
            lines.add(i + 1);
        }
        return fromRows(rows, lines);
    }

    /** Excel 的行，行号从 1 开始连续编号（空行已由调用方去掉时传入真实行号）。 */
    public static Result fromRows(List<List<String>> rows, List<Integer> lineNumbers) {
        List<Problem> problems = new ArrayList<>();
        if (rows.isEmpty()) {
            problems.add(new Problem(0, "没有内容。第一行写表头，第一列是名字或学号"));
            return new Result(null, null, List.of(), List.of(), problems);
        }
        List<String> header = rows.get(0).stream().map(cell -> cell == null ? "" : cell.strip()).toList();
        int headerLine = lineNumbers.get(0);
        String labelHeader = header.isEmpty() ? "" : header.get(0);
        if (labelHeader.isEmpty()) {
            problems.add(new Problem(headerLine, "第一行是表头，第一列要写明是什么，比如“姓名”或“学号”"));
        }
        int contactColumn = -1;
        List<Integer> attributeColumns = new ArrayList<>();
        List<String> attributes = new ArrayList<>();
        Map<String, Integer> seenHeaders = new HashMap<>();
        for (int column = 0; column < header.size(); column++) {
            String name = header.get(column);
            if (column == 0) {
                seenHeaders.put(name, column);
                continue;
            }
            if (name.isEmpty()) {
                continue;
            }
            if (seenHeaders.containsKey(name)) {
                problems.add(new Problem(headerLine, "表头“" + name + "”出现了两次"));
                continue;
            }
            seenHeaders.put(name, column);
            if (contactColumn < 0 && CONTACT_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                contactColumn = column;
                continue;
            }
            if (name.codePointCount(0, name.length()) > HEADER_LIMIT) {
                problems.add(new Problem(headerLine, "表头“" + name + "”太长，不能超过 " + HEADER_LIMIT + " 个字"));
                continue;
            }
            attributeColumns.add(column);
            attributes.add(name);
        }
        if (attributes.size() > MAX_ATTRIBUTES) {
            problems.add(new Problem(headerLine, "除了名字和联系方式，最多再带 " + MAX_ATTRIBUTES + " 列"));
        }
        if (rows.size() - 1 > MAX_ROWS) {
            problems.add(new Problem(0, "一次最多导入 " + MAX_ROWS + " 人，这次有 " + (rows.size() - 1) + " 人"));
            return new Result(labelHeader, null, attributes, List.of(), problems);
        }
        if (rows.size() == 1) {
            problems.add(new Problem(headerLine, "只有表头，没有名单"));
        }

        List<Row> parsed = new ArrayList<>();
        Map<String, Integer> labels = new HashMap<>();
        for (int index = 1; index < rows.size(); index++) {
            List<String> cells = rows.get(index);
            int line = lineNumbers.get(index);
            String label = cell(cells, 0);
            if (label.isEmpty()) {
                problems.add(new Problem(line, "第一列（" + (labelHeader.isEmpty() ? "名字" : labelHeader) + "）不能空着"));
                continue;
            }
            if (label.codePointCount(0, label.length()) > LABEL_LIMIT) {
                problems.add(new Problem(line, "“" + label.substring(0, 10) + "…”太长，不能超过 " + LABEL_LIMIT + " 个字"));
                continue;
            }
            Integer duplicate = labels.putIfAbsent(label, line);
            if (duplicate != null) {
                problems.add(new Problem(line, "“" + label + "”和第 " + duplicate + " 行重复，名单里的名字要能分清是谁，可以加上学号"));
                continue;
            }
            String contact = contactColumn < 0 ? "" : cell(cells, contactColumn);
            if (contact.codePointCount(0, contact.length()) > VALUE_LIMIT) {
                problems.add(new Problem(line, "联系方式太长，不能超过 " + VALUE_LIMIT + " 个字"));
                continue;
            }
            Map<String, String> values = new LinkedHashMap<>();
            boolean tooLong = false;
            for (int i = 0; i < attributeColumns.size(); i++) {
                String value = cell(cells, attributeColumns.get(i));
                if (value.codePointCount(0, value.length()) > VALUE_LIMIT) {
                    problems.add(new Problem(line, "“" + attributes.get(i) + "”太长，不能超过 " + VALUE_LIMIT + " 个字"));
                    tooLong = true;
                    break;
                }
                if (!value.isEmpty()) {
                    values.put(attributes.get(i), value);
                }
            }
            if (!tooLong) {
                parsed.add(new Row(line, label, contact.isEmpty() ? null : contact, values));
            }
        }
        return new Result(labelHeader, contactColumn < 0 ? null : header.get(contactColumn), List.copyOf(attributes), parsed, problems);
    }

    private static String cell(List<String> cells, int column) {
        if (column >= cells.size() || cells.get(column) == null) {
            return "";
        }
        return cells.get(column).strip();
    }

    /** 逗号（半角或全角）分隔的一行，支持双引号包起来的格子，格子里的两个双引号表示一个，引号里的逗号原样保留。 */
    static List<String> csv(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    current.append(c);
                }
            } else if (c == '"' && current.toString().isBlank()) {
                current.setLength(0);
                quoted = true;
            } else if (c == ',' || c == '，') {
                cells.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        cells.add(current.toString());
        return cells;
    }
}
