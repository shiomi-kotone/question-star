package com.wenqu.core.privacy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文字里的个人信息：邮箱、手机号、长串号码（证件号、学号）。两处用它：
 * 发给模型前替换成占位符（AI-08，见 ModelGateway.ModelRequest），存为模板时打码提醒（MGT-14，见 TemplateSanitizer）。
 *
 * <p>只认这三种格式明确的信息。姓名、地址没有可靠的格式，不猜，免得误伤正常文字。
 * 号码前后不能紧挨数字或小数点，所以统计结果里的小数（33.333333333333336）、日期（2026-11-22）不会被当成号码。
 */
public final class PersonalInfo {

    public static final String EMAIL = "邮箱";
    public static final String PHONE = "手机号";
    public static final String LONG_NUMBER = "长串号码（可能是证件号或学号）";

    private static final Pattern EMAIL_PATTERN = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<![\\d.])1[3-9]\\d{9}(?![\\d.]\\d|\\d)");
    private static final Pattern LONG_NUMBER_PATTERN = Pattern.compile("(?<![\\d.])\\d{12,18}[\\dXx]?(?![\\d.]\\d|\\d)");

    /** 替换后的占位符。方括号里没有数字和 @，再处理一次不会变。 */
    private static final Map<String, String> PLACEHOLDERS = Map.of(EMAIL, "[邮箱]", PHONE, "[手机号]", LONG_NUMBER, "[长号码]");

    private PersonalInfo() {
    }

    /** kind 是三个常量之一；start、end 是在原文里的位置。 */
    public record Match(String kind, String value, int start, int end) {}

    /** text 是替换后的文字；counts 是每种信息替换了几处（没有的不列）。 */
    public record Redaction(String text, Map<String, Integer> counts) {

        public int total() {
            return counts.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    /** 按出现位置排序。手机号先认，长串号码不会再把同一段数字认一遍。 */
    public static List<Match> find(String text) {
        List<Match> matches = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return matches;
        }
        collect(EMAIL_PATTERN, EMAIL, text, matches);
        collect(PHONE_PATTERN, PHONE, text, matches);
        collect(LONG_NUMBER_PATTERN, LONG_NUMBER, text, matches);
        matches.sort((a, b) -> Integer.compare(a.start(), b.start()));
        return matches;
    }

    private static void collect(Pattern pattern, String kind, String text, List<Match> matches) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            int start = matcher.start();
            int end = matcher.end();
            boolean overlaps = matches.stream().anyMatch(match -> start < match.end() && match.start() < end);
            if (!overlaps) {
                matches.add(new Match(kind, matcher.group(), start, end));
            }
        }
    }

    public static Redaction redact(String text) {
        if (text == null) {
            return new Redaction(null, Map.of());
        }
        List<Match> matches = find(text);
        if (matches.isEmpty()) {
            return new Redaction(text, Map.of());
        }
        StringBuilder out = new StringBuilder();
        Map<String, Integer> counts = new LinkedHashMap<>();
        int position = 0;
        for (Match match : matches) {
            out.append(text, position, match.start()).append(PLACEHOLDERS.get(match.kind()));
            counts.merge(match.kind(), 1, Integer::sum);
            position = match.end();
        }
        out.append(text.substring(position));
        return new Redaction(out.toString(), counts);
    }

    /** 打码：邮箱留首字母和域名，号码留头尾。报告本身也可能被别人看到，不原样回显。 */
    public static String mask(Match match) {
        String value = match.value();
        if (EMAIL.equals(match.kind())) {
            int at = value.indexOf('@');
            return value.charAt(0) + "***" + value.substring(at);
        }
        if (value.length() <= 4) {
            return "****";
        }
        boolean phone = PHONE.equals(match.kind());
        int head = phone ? 3 : 2;
        int tail = phone ? 4 : 2;
        return value.substring(0, head) + "*".repeat(value.length() - head - tail) + value.substring(value.length() - tail);
    }
}
