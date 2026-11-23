package com.wenqu.core.importing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 批量建题（EDT-12 粘贴文本、EDT-13 Excel 导入）：把题目文字或表格的行变成问卷题目，只是建议，研究者确认后才加进问卷。
 *
 * <pre>
 * 文本   题目行以编号开头（1. 1、 1) Q1. （1）），选项行以字母或符号开头（A. A、 (A) ○ □ - •）；
 *        一行里也可以写多个选项（A.大一 B.大二）。没有编号时，空行后面的第一行算新题
 * 题型   题目里的标注：（单选）（多选）（下拉）（填空）（简答）（数字）（日期）（打分）（量表）（NPS）（是否）；
 *        没标注时有选项算单选，没选项算单行文本
 * 必答   默认必答（和编辑器新建题一致）；标（选答）（选填）（非必答）的不必答
 * 其他   “其他（请注明）”“其他____”这类选项允许填写文字
 * 表格   第一行是表头，必须有“题目”，可选“题型”“选项”“必答”“变量名”“说明”；选项用换行、| 或分号隔开
 * </pre>
 * 导入的题都是研究者自编的题：不带量表来源。成熟量表要从量表库插入，才能核对原文（SCL-05）。
 */
public final class QuestionImport {

    public static final int MAX_ITEMS = 200;
    public static final int MAX_TITLE = 500;
    public static final int MAX_OPTION = 200;

    private static final Pattern QUESTION = Pattern.compile("^(?:[Qq]?\\d{1,3}\\s*[.．、:：)）]|[（(]\\s*\\d{1,3}\\s*[)）])\\s*(.+)$");
    private static final Pattern OPTION = Pattern.compile("^(?:[A-Za-z]\\s*[.．、:：)）]|[（(]\\s*[A-Za-z]\\s*[)）]|[○□☐◯●■•·\\-])\\s*(.+)$");
    /** 行首，或空格、问号、冒号、句号、逗号后面的字母加标点；英文单词里的字母（如 AI.）不算。 */
    private static final Pattern INLINE_OPTION = Pattern.compile("(?:^|(?<=[\\s？?：:。，,]))\\s*([A-Ha-h])\\s*[.．、)）]\\s*");
    private static final Pattern TAG = Pattern.compile("[（(【\\[]\\s*([^（）()【】\\[\\]]{1,8}?)\\s*[)）】\\]]");
    private static final Pattern CODE = Pattern.compile("^[\\p{L}_][\\p{L}\\p{N}_]{0,63}$");
    private static final Pattern OTHER = Pattern.compile("^(其他|其它|other)\\s*(?:[（(]\\s*请注明\\s*[)）]|[：:]?\\s*_{2,}|[（(]\\s*请填写\\s*[)）])?\\s*_*$", Pattern.CASE_INSENSITIVE);

    private static final Map<String, String> TYPE_WORDS = new LinkedHashMap<>();

    static {
        TYPE_WORDS.put("单选", "single_choice");
        TYPE_WORDS.put("多选", "multiple_choice");
        TYPE_WORDS.put("下拉", "dropdown");
        TYPE_WORDS.put("填空", "short_text");
        TYPE_WORDS.put("单行", "short_text");
        TYPE_WORDS.put("单行文本", "short_text");
        TYPE_WORDS.put("简答", "multi_line_text");
        TYPE_WORDS.put("问答", "multi_line_text");
        TYPE_WORDS.put("多行", "multi_line_text");
        TYPE_WORDS.put("多行文本", "multi_line_text");
        TYPE_WORDS.put("数字", "number");
        TYPE_WORDS.put("日期", "date");
        TYPE_WORDS.put("打分", "rating");
        TYPE_WORDS.put("评分", "rating");
        TYPE_WORDS.put("星级", "rating");
        TYPE_WORDS.put("量表", "likert");
        TYPE_WORDS.put("李克特", "likert");
        TYPE_WORDS.put("nps", "nps");
        TYPE_WORDS.put("推荐", "nps");
        TYPE_WORDS.put("是否", "yes_no");
        TYPE_WORDS.put("判断", "yes_no");
    }

    private static final Set<String> OPTIONAL_WORDS = Set.of("选答", "选填", "非必答", "非必填", "可选");
    private static final Set<String> REQUIRED_WORDS = Set.of("必答", "必填");

    private QuestionImport() {
    }

    /** items 是题目（协议格式，没有 id）；warnings 是没能照原样导入的地方，写明第几题或第几行。 */
    public record Result(List<Map<String, Object>> items, List<String> warnings) {}

    /** 解析中的一道题。 */
    private static final class Draft {
        String title;
        String type;
        Boolean required;
        String code;
        String description;
        final List<String> options = new ArrayList<>();
        final int line;

        Draft(String title, int line) {
            this.title = title;
            this.line = line;
        }
    }

    public static Result parseText(String text) {
        List<Draft> drafts = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Draft current = null;
        boolean blank = true;
        String[] lines = text == null ? new String[0] : text.replace("\r", "").split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip().replace('　', ' ');
            if (line.isEmpty()) {
                blank = true;
                continue;
            }
            Matcher question = QUESTION.matcher(line);
            Matcher option = OPTION.matcher(line);
            if (question.matches()) {
                current = new Draft(question.group(1).strip(), i + 1);
                drafts.add(current);
                inlineOptions(current);
            } else if (option.matches()) {
                if (current == null) {
                    warnings.add("第 " + (i + 1) + " 行是选项，但前面没有题目，已跳过");
                } else {
                    splitOptions(line).forEach(current.options::add);
                }
            } else if (current == null || blank || !current.options.isEmpty()) {
                current = new Draft(line, i + 1);
                drafts.add(current);
                inlineOptions(current);
            } else {
                current.title = current.title + " " + line;
            }
            blank = false;
        }
        return build(drafts, warnings, "第 %d 行的题");
    }

    /** rows 的第一行是表头。 */
    public static Result fromRows(List<List<String>> rows) {
        List<String> warnings = new ArrayList<>();
        if (rows == null || rows.isEmpty()) {
            return new Result(List.of(), List.of("表格是空的"));
        }
        List<String> header = rows.get(0).stream().map(cell -> cell == null ? "" : cell.strip()).toList();
        int title = column(header, "题目", "题干", "问题");
        if (title < 0) {
            return new Result(List.of(), List.of("第一行要有“题目”这一列（可选列：题型、选项、必答、变量名、说明）"));
        }
        int type = column(header, "题型", "类型");
        int options = column(header, "选项");
        int required = column(header, "必答", "必填");
        int code = column(header, "变量名", "编码");
        int description = column(header, "说明", "描述");
        List<Draft> drafts = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            String text = cell(row, title);
            if (text.isEmpty()) {
                continue;
            }
            Draft draft = new Draft(text, r + 1);
            String typeText = cell(row, type);
            if (!typeText.isEmpty()) {
                draft.type = typeOf(typeText);
                if (draft.type == null) {
                    warnings.add("第 " + (r + 1) + " 行的题型“" + typeText + "”不认识，按有无选项判断");
                }
            }
            for (String option : cell(row, options).split("\\n|\\||；|;")) {
                if (!option.isBlank()) {
                    draft.options.add(option.strip());
                }
            }
            String requiredText = cell(row, required).toLowerCase(Locale.ROOT);
            if (!requiredText.isEmpty()) {
                draft.required = !Set.of("否", "n", "no", "0", "false", "不", "选答").contains(requiredText);
            }
            String codeText = cell(row, code);
            if (!codeText.isEmpty()) {
                if (CODE.matcher(codeText).matches()) {
                    draft.code = codeText;
                } else {
                    warnings.add("第 " + (r + 1) + " 行的变量名“" + codeText + "”只能用字母、数字和下划线（可以有中文），不能以数字开头，已改为自动生成");
                }
            }
            String descriptionText = cell(row, description);
            draft.description = descriptionText.isEmpty() ? null : descriptionText;
            drafts.add(draft);
        }
        return build(drafts, warnings, "第 %d 行的题");
    }

    private static Result build(List<Draft> drafts, List<String> warnings, String where) {
        if (drafts.size() > MAX_ITEMS) {
            warnings.add("一次最多导入 " + MAX_ITEMS + " 题，后面的 " + (drafts.size() - MAX_ITEMS) + " 题没有导入");
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (Draft draft : drafts.subList(0, Math.min(drafts.size(), MAX_ITEMS))) {
            String place = String.format(where, draft.line);
            readTags(draft);
            if (draft.title.isBlank()) {
                warnings.add(place + "没有题干，已跳过");
                continue;
            }
            if (draft.title.length() > MAX_TITLE) {
                warnings.add(place + "题干超过 " + MAX_TITLE + " 字，已截断");
                draft.title = draft.title.substring(0, MAX_TITLE);
            }
            items.add(item(draft, place, warnings));
        }
        return new Result(items, warnings);
    }

    private static Map<String, Object> item(Draft draft, String place, List<String> warnings) {
        List<String> options = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String option : draft.options) {
            String label = option.length() > MAX_OPTION ? option.substring(0, MAX_OPTION) : option;
            if (!seen.add(label)) {
                warnings.add(place + "的选项“" + label + "”重复，只保留一个");
                continue;
            }
            options.add(label);
        }
        String type = draft.type != null ? draft.type : options.isEmpty() ? "short_text" : "single_choice";
        boolean choice = Set.of("single_choice", "multiple_choice", "dropdown").contains(type);
        if (choice && options.size() < 2) {
            warnings.add(place + "是选择题但选项少于 2 个，改成单行文本，可以在编辑器里补选项");
            type = "short_text";
            choice = false;
        }
        if (!choice && !options.isEmpty() && !Set.of("likert", "yes_no").contains(type)) {
            warnings.add(place + "的题型不用选项，" + options.size() + " 个选项没有导入");
        }
        Map<String, Object> props = new LinkedHashMap<>();
        if (choice) {
            List<Map<String, Object>> choices = new ArrayList<>();
            for (int i = 0; i < options.size(); i++) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("value", String.valueOf(i + 1));
                String label = options.get(i).replaceAll("_{2,}", "").strip();
                entry.put("label", label.isEmpty() ? options.get(i) : label);
                if (OTHER.matcher(options.get(i)).matches()) {
                    entry.put("allowText", true);
                }
                choices.add(entry);
            }
            props.put("choices", choices);
        } else if ("likert".equals(type)) {
            int levels = options.size() >= 3 && options.size() <= 7 ? options.size() : 5;
            props.put("levels", levels);
            props.put("minLabel", options.size() >= 2 ? options.get(0) : "完全不同意");
            props.put("maxLabel", options.size() >= 2 ? options.get(options.size() - 1) : "完全同意");
            if (!options.isEmpty() && (options.size() < 3 || options.size() > 7)) {
                warnings.add(place + "是量表题，只支持 3～7 级，改成 5 级");
            } else if (options.size() > 2) {
                warnings.add(place + "是量表题，只保留两端的文字（" + options.get(0) + "、" + options.get(options.size() - 1) + "）");
            }
        } else if ("yes_no".equals(type)) {
            props.put("yesLabel", options.size() >= 2 ? options.get(0) : "是");
            props.put("noLabel", options.size() >= 2 ? options.get(1) : "否");
        } else if ("rating".equals(type)) {
            props.put("max", 5);
        } else if ("nps".equals(type)) {
            props.put("minLabel", "完全不可能");
            props.put("maxLabel", "非常可能");
        } else if ("date".equals(type)) {
            props.put("mode", "date");
        }
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", type);
        item.put("title", draft.title);
        item.put("required", draft.required == null || draft.required);
        item.put("props", props);
        if (draft.code != null) {
            item.put("code", draft.code);
        }
        if (draft.description != null) {
            item.put("description", draft.description);
        }
        return item;
    }

    /** 从题干里取出（多选）（选答）这类标注，并从题干里去掉；结尾的 * 表示必答。 */
    private static void readTags(Draft draft) {
        String title = draft.title.strip();
        if (title.endsWith("*")) {
            draft.required = true;
            title = title.substring(0, title.length() - 1).strip();
        }
        Matcher matcher = TAG.matcher(title);
        StringBuilder rest = new StringBuilder();
        while (matcher.find()) {
            String word = matcher.group(1).strip().toLowerCase(Locale.ROOT);
            String type = typeOf(word);
            if (type != null && draft.type == null) {
                draft.type = type;
                matcher.appendReplacement(rest, "");
            } else if (OPTIONAL_WORDS.contains(word)) {
                draft.required = false;
                matcher.appendReplacement(rest, "");
            } else if (REQUIRED_WORDS.contains(word)) {
                draft.required = true;
                matcher.appendReplacement(rest, "");
            } else {
                matcher.appendReplacement(rest, Matcher.quoteReplacement(matcher.group()));
            }
        }
        matcher.appendTail(rest);
        draft.title = rest.toString().replaceAll("\\s{2,}", " ").strip();
    }

    private static String typeOf(String word) {
        String clean = word.strip().toLowerCase(Locale.ROOT).replace("题", "");
        for (Map.Entry<String, String> entry : TYPE_WORDS.entrySet()) {
            if (clean.equals(entry.getKey()) || clean.equals(entry.getKey() + "选择")) {
                return entry.getValue();
            }
        }
        return switch (clean) {
            case "single_choice", "multiple_choice", "dropdown", "short_text", "multi_line_text", "number", "date", "rating", "likert", "yes_no" -> clean;
            default -> null;
        };
    }

    /** 题目行里带着选项（“你的年级？A.大一 B.大二”）：拆出来。 */
    private static void inlineOptions(Draft draft) {
        Matcher matcher = INLINE_OPTION.matcher(draft.title);
        List<Integer> starts = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        while (matcher.find()) {
            starts.add(matcher.start());
            ends.add(matcher.end());
        }
        if (starts.size() < 2 || starts.get(0) == 0) {
            return;
        }
        String head = draft.title.substring(0, starts.get(0)).strip();
        for (int i = 0; i < starts.size(); i++) {
            int end = i + 1 < starts.size() ? starts.get(i + 1) : draft.title.length();
            String option = draft.title.substring(ends.get(i), end).strip();
            if (!option.isEmpty()) {
                draft.options.add(option);
            }
        }
        draft.title = head;
    }

    /** 选项行：“A.大一”或“A.大一 B.大二 C.大三”。 */
    private static List<String> splitOptions(String line) {
        Matcher matcher = INLINE_OPTION.matcher(line);
        List<Integer> starts = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        while (matcher.find()) {
            starts.add(matcher.start());
            ends.add(matcher.end());
        }
        List<String> options = new ArrayList<>();
        if (starts.size() >= 2 && starts.get(0) == 0) {
            for (int i = 0; i < starts.size(); i++) {
                int end = i + 1 < starts.size() ? starts.get(i + 1) : line.length();
                String option = line.substring(ends.get(i), end).strip();
                if (!option.isEmpty()) {
                    options.add(option);
                }
            }
            return options;
        }
        Matcher single = OPTION.matcher(line);
        if (single.matches()) {
            options.add(single.group(1).strip());
        }
        return options;
    }

    private static int column(List<String> header, String... names) {
        for (int i = 0; i < header.size(); i++) {
            for (String name : names) {
                if (header.get(i).equals(name)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static String cell(List<String> row, int index) {
        if (index < 0 || index >= row.size() || row.get(index) == null) {
            return "";
        }
        return row.get(index).strip();
    }
}
