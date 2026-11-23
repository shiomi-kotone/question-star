package com.wenqu.core.pairing;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 前后测配对（PKG-05）：用填写者自己编的匿名码，把同一个人两次测量的答卷对上。不记录姓名学号，也能做前后对比。
 *
 * <pre>
 * 规整   全角转半角（NFKC），去掉空白和常见分隔符（- _ . · , ， 、 / |），字母转大写
 * 无效   没填，或规整后少于 MIN_LENGTH 个字符：太短容易撞码，不参与配对
 * 重复   同一次测量里两份以上答卷是同一个码：分不清哪份是谁，这几份都不参与
 * 配对   两次测量各恰好有一份答卷是这个码
 * 近似   没配上的码里，两边只差一个字符（换了、多了或少了一个），而且双方都只有这一个候选，列为“可能是同一人”。
 *        默认不算配对；研究者勾选“采纳近似配对”后才算，结果里单独计数
 * </pre>
 * 码只用来配对，不进统计，也不会发给模型。
 */
public final class WavePairing {

    /** 题目标签：这道单行文本题是配对码。 */
    public static final String TAG = "pair-code";
    public static final int MIN_LENGTH = 4;
    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\-_.·,，、/|]+");

    private WavePairing() {
    }

    /** 一份答卷和它填的码（原样）。 */
    public record Entry(long responseId, String code) {}

    /** 配上的一对；near 表示是采纳的近似配对。 */
    public record Pair(long preId, long postId, String preCode, String postCode, boolean near) {}

    /** 同一次测量里重复的码，count 是有几份答卷。 */
    public record Duplicate(String code, int count) {}

    /**
     * pairs 是参与比较的配对（精确的在前，按前测答卷顺序；采纳的近似配对在后）。
     * nearCandidates 不论是否采纳都列出；unmatched 是最终没配上的码，已排序。
     */
    public record Result(List<Pair> pairs, int exact, int nearAccepted, List<Pair> nearCandidates, List<String> unmatchedPre, List<String> unmatchedPost,
                         List<Duplicate> duplicatePre, List<Duplicate> duplicatePost, int invalidPre, int invalidPost) {}

    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return SEPARATORS.matcher(Normalizer.normalize(raw, Normalizer.Form.NFKC)).replaceAll("").toUpperCase(Locale.ROOT);
    }

    public static Result match(List<Entry> pre, List<Entry> post, boolean acceptNear) {
        Wave before = wave(pre);
        Wave after = wave(post);
        List<Pair> pairs = new ArrayList<>();
        Map<String, Entry> restPre = new LinkedHashMap<>(before.unique());
        Map<String, Entry> restPost = new LinkedHashMap<>(after.unique());
        for (Map.Entry<String, Entry> entry : before.unique().entrySet()) {
            Entry partner = after.unique().get(entry.getKey());
            if (partner != null) {
                pairs.add(new Pair(entry.getValue().responseId(), partner.responseId(), entry.getKey(), entry.getKey(), false));
                restPre.remove(entry.getKey());
                restPost.remove(entry.getKey());
            }
        }
        int exact = pairs.size();

        // 近似：双方都只有一个只差一个字符的候选
        Map<String, List<String>> candidatesOfPre = new HashMap<>();
        Map<String, List<String>> candidatesOfPost = new HashMap<>();
        for (String a : restPre.keySet()) {
            for (String b : restPost.keySet()) {
                if (withinOneEdit(a, b)) {
                    candidatesOfPre.computeIfAbsent(a, key -> new ArrayList<>()).add(b);
                    candidatesOfPost.computeIfAbsent(b, key -> new ArrayList<>()).add(a);
                }
            }
        }
        List<Pair> near = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : candidatesOfPre.entrySet()) {
            String b = entry.getValue().get(0);
            if (entry.getValue().size() == 1 && candidatesOfPost.get(b).size() == 1) {
                near.add(new Pair(restPre.get(entry.getKey()).responseId(), restPost.get(b).responseId(), entry.getKey(), b, true));
            }
        }
        near.sort(Comparator.comparingLong(Pair::preId));
        if (acceptNear) {
            for (Pair pair : near) {
                pairs.add(pair);
                restPre.remove(pair.preCode());
                restPost.remove(pair.postCode());
            }
        }
        return new Result(pairs, exact, acceptNear ? near.size() : 0, near, restPre.keySet().stream().sorted().toList(),
                restPost.keySet().stream().sorted().toList(), before.duplicates(), after.duplicates(), before.invalid(), after.invalid());
    }

    private record Wave(Map<String, Entry> unique, List<Duplicate> duplicates, int invalid) {}

    private static Wave wave(List<Entry> entries) {
        Map<String, List<Entry>> byCode = new LinkedHashMap<>();
        int invalid = 0;
        for (Entry entry : entries) {
            String code = normalize(entry.code());
            if (code.length() < MIN_LENGTH) {
                invalid++;
            } else {
                byCode.computeIfAbsent(code, key -> new ArrayList<>()).add(entry);
            }
        }
        Map<String, Entry> unique = new LinkedHashMap<>();
        List<Duplicate> duplicates = new ArrayList<>();
        byCode.forEach((code, list) -> {
            if (list.size() == 1) {
                unique.put(code, list.get(0));
            } else {
                duplicates.add(new Duplicate(code, list.size()));
            }
        });
        duplicates.sort(Comparator.comparing(Duplicate::code));
        return new Wave(unique, duplicates, invalid);
    }

    /** 编辑距离恰好为 1：换了一个字符，或者多了、少了一个字符。 */
    static boolean withinOneEdit(String a, String b) {
        if (a.equals(b) || Math.abs(a.length() - b.length()) > 1) {
            return false;
        }
        if (a.length() == b.length()) {
            int differences = 0;
            for (int i = 0; i < a.length() && differences < 2; i++) {
                if (a.charAt(i) != b.charAt(i)) {
                    differences++;
                }
            }
            return differences == 1;
        }
        String longer = a.length() > b.length() ? a : b;
        String shorter = a.length() > b.length() ? b : a;
        int i = 0;
        while (i < shorter.length() && shorter.charAt(i) == longer.charAt(i)) {
            i++;
        }
        return shorter.substring(i).equals(longer.substring(i + 1));
    }
}
