package com.wenqu.core.auth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 账号密码强度（ACC-01）。前端 frontend/src/auth/password.ts 用同样的规则给提示，以这里为准。
 *
 * <pre>
 * 直接判 0 分  少于 8 个字符、超过 64 个字符、全是同一个字符、常见密码（不分大小写）
 * 其余计分    长度 ≥ 8 得 1 分，≥ 12 再得 1 分；字符种类（小写、大写、数字、其他）≥ 2 得 1 分，≥ 3 再得 1 分
 * 包含用户名  最多 1 分（用户名不少于 3 个字符时才检查，不分大小写）
 * 等级        0～1 弱，2 中，3 强，4 很强；至少要“中”才能使用
 * </pre>
 *
 * 不要求“必须有大写字母和符号”：长的口令短语（16 个小写字母）也能达到“中”。
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 64;
    public static final int MIN_SCORE = 2;
    private static final int LONG = 12;

    /** 常见密码，取自公开泄露统计里排名靠前、长度不少于 8 的几项，再加上本项目名。 */
    static final Set<String> COMMON = Set.of(
            "password", "password1", "password123", "12345678", "123456789", "1234567890", "87654321", "987654321",
            "11111111", "00000000", "88888888", "66666666", "11223344", "12341234", "147258369", "qwertyui",
            "qwerty123", "1qaz2wsx", "asdfghjk", "abcd1234", "abc12345", "a1234567", "aa123456", "iloveyou",
            "woaini1314", "admin123", "administrator", "wenqu123", "wenqu2026");

    public record Check(int score, String level, List<String> problems) {
        public boolean acceptable() {
            return score >= MIN_SCORE;
        }
    }

    private PasswordPolicy() {
    }

    public static Check check(String password, String username) {
        String text = password == null ? "" : password;
        List<String> problems = new ArrayList<>();
        int length = text.codePointCount(0, text.length());
        if (length < MIN_LENGTH) {
            problems.add("至少 " + MIN_LENGTH + " 个字符");
        } else if (length > MAX_LENGTH) {
            problems.add("最多 " + MAX_LENGTH + " 个字符");
        } else if (text.codePoints().distinct().count() == 1) {
            problems.add("不能全是同一个字符");
        } else if (COMMON.contains(text.toLowerCase(Locale.ROOT))) {
            problems.add("这是很常见的密码，容易被猜到");
        }
        if (!problems.isEmpty()) {
            return new Check(0, level(0), problems);
        }
        int classes = classes(text);
        int score = 1 + (length >= LONG ? 1 : 0) + (classes >= 2 ? 1 : 0) + (classes >= 3 ? 1 : 0);
        if (username != null && username.length() >= 3 && text.toLowerCase(Locale.ROOT).contains(username.toLowerCase(Locale.ROOT))) {
            score = Math.min(score, 1);
            problems.add("不要包含用户名");
        }
        if (score < MIN_SCORE && problems.isEmpty()) {
            problems.add("再加上数字、大写字母或符号，或者加长到 " + LONG + " 个字符以上");
        }
        return new Check(score, level(score), problems);
    }

    /** 小写、大写、数字、其他（符号、中文等）四类里出现了几类。 */
    static int classes(String text) {
        boolean lower = false;
        boolean upper = false;
        boolean digit = false;
        boolean other = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 'a' && c <= 'z') {
                lower = true;
            } else if (c >= 'A' && c <= 'Z') {
                upper = true;
            } else if (c >= '0' && c <= '9') {
                digit = true;
            } else {
                other = true;
            }
        }
        return (lower ? 1 : 0) + (upper ? 1 : 0) + (digit ? 1 : 0) + (other ? 1 : 0);
    }

    private static String level(int score) {
        return switch (score) {
            case 0, 1 -> "weak";
            case 2 -> "medium";
            case 3 -> "strong";
            default -> "very_strong";
        };
    }
}
