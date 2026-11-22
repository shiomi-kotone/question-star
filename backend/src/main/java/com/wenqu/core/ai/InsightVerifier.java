package com.wenqu.core.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 解读校验（AI-24、AI-25）：模型写的每句话都要能对上统计层的结果。这一层只有确定的规则，不调用模型。
 *
 * <pre>
 * AI-24  提到的证据编号必须存在；文字里的每个数字都要能在所引证据里找到，允许四舍五入到文字写出的精度
 * AI-25  证据不显著或样本少于 30 时，不能出现“明显、显著、导致、证明”和因果措辞，“差异不显著”这样的否定说法不算
 * AI-25  不是随机分组的比较，不能出现因果措辞
 * </pre>
 */
public final class InsightVerifier {

    private static final int SMALL_SAMPLE = 30;
    /** 负号必须紧贴数字且前面不是数字或字母，这样“3-5”不会被读成 3 和 -5。 */
    private static final Pattern NUMBER = Pattern.compile("(?:(?<![\\d.\\w])-)?(?<![\\d.])\\d+(?:\\.\\d+)?");
    /** “p < 0.05”里的阈值不是统计结果，单独核对它和实际 p 值是否相符。 */
    private static final Pattern P_THRESHOLD = Pattern.compile("[pP]\\s*值?\\s*([<＜≤>＞≥]|小于|低于|大于|高于|不超过)\\s*(0?\\.\\d+)");
    private static final String BELOW = "<＜≤小于低于不超过";
    /** “差异不显著”“不能证明”“排除可疑答卷后不再显著”（ANA-19 体检的说法）是诚实的表述，不算强结论。 */
    private static final String NOT_NEGATED = "(?<!不|无|未|非|没|没有|不能|未能|无法|难以|不再)";
    private static final Pattern STRONG = Pattern.compile(NOT_NEGATED + "(?:明显|显著|导致|证明)");
    private static final Pattern CAUSAL = Pattern.compile(NOT_NEGATED + "(?:导致|造成|引起|使得|促使|提高了|降低了|因为|由于)");
    private static final Set<String> P_KEYS = Set.of("pValue");

    public record Claim(String text, List<String> evidence) {
    }

    /** problems 为空表示通过。 */
    public record Verdict(Claim claim, List<String> problems) {
        public boolean passed() {
            return problems.isEmpty();
        }
    }

    /**
     * @param evidence 证据编号到统计结果的映射
     * @param randomized 其中来自随机分组比较的证据编号
     */
    public List<Verdict> verify(List<Claim> claims, Map<String, Map<String, Object>> evidence, Set<String> randomized) {
        List<Verdict> verdicts = new ArrayList<>();
        for (Claim claim : claims) {
            verdicts.add(new Verdict(claim, check(claim, evidence, randomized)));
        }
        return verdicts;
    }

    private static List<String> check(Claim claim, Map<String, Map<String, Object>> evidence, Set<String> randomized) {
        List<String> problems = new ArrayList<>();
        if (claim.evidence().isEmpty()) {
            problems.add("这条结论没有引用证据");
            return problems;
        }
        List<Map<String, Object>> cited = new ArrayList<>();
        for (String id : claim.evidence()) {
            Map<String, Object> entry = evidence.get(id);
            if (entry == null) {
                problems.add("证据编号不存在：" + id);
            } else {
                cited.add(entry);
            }
        }
        if (!problems.isEmpty()) {
            return problems;
        }
        checkNumbers(claim.text(), cited, problems);
        checkWording(claim, cited, randomized, problems);
        return problems;
    }

    private static void checkNumbers(String text, List<Map<String, Object>> cited, List<String> problems) {
        List<Double> numbers = new ArrayList<>();
        List<Double> pValues = new ArrayList<>();
        cited.forEach(entry -> collect(entry, null, numbers, pValues));
        String remaining = checkThresholds(text.replace('−', '-').replace('－', '-'), pValues, problems);
        Matcher matcher = NUMBER.matcher(remaining);
        while (matcher.find()) {
            String token = matcher.group();
            if (!matches(token, numbers) && !matches(token, pValues)) {
                problems.add("数字 " + token + " 在所引证据里找不到");
            }
        }
    }

    /** 核对 p 阈值的写法，并把它从文字里去掉，避免阈值本身被当成统计结果检查。 */
    private static String checkThresholds(String text, List<Double> pValues, List<String> problems) {
        Matcher matcher = P_THRESHOLD.matcher(text);
        StringBuilder rest = new StringBuilder();
        while (matcher.find()) {
            double threshold = Double.parseDouble(matcher.group(2));
            boolean below = BELOW.contains(matcher.group(1));
            boolean holds = !pValues.isEmpty() && pValues.stream().allMatch(p -> below ? p < threshold : p > threshold);
            if (!holds) {
                problems.add("“" + matcher.group() + "”和实际 p 值不符");
            }
            matcher.appendReplacement(rest, " ");
        }
        matcher.appendTail(rest);
        return rest.toString();
    }

    @SuppressWarnings("unchecked")
    private static void collect(Object node, String key, List<Double> numbers, List<Double> pValues) {
        if (node instanceof Number number) {
            (key != null && P_KEYS.contains(key) ? pValues : numbers).add(number.doubleValue());
        } else if (node instanceof Map<?, ?> map) {
            ((Map<String, Object>) map).forEach((childKey, value) -> collect(value, childKey, numbers, pValues));
        } else if (node instanceof Collection<?> list) {
            list.forEach(value -> collect(value, key, numbers, pValues));
        }
    }

    private static boolean matches(String token, List<Double> numbers) {
        BigDecimal written = new BigDecimal(token);
        int scale = Math.max(written.scale(), 0);
        for (double number : numbers) {
            if (BigDecimal.valueOf(number).setScale(scale, RoundingMode.HALF_UP).compareTo(written) == 0) {
                return true;
            }
        }
        return false;
    }

    private static void checkWording(Claim claim, List<Map<String, Object>> cited, Set<String> randomized, List<String> problems) {
        boolean weak = cited.stream().anyMatch(InsightVerifier::isWeak);
        Matcher strong = STRONG.matcher(claim.text());
        boolean strongWord = strong.find();
        if (weak && strongWord) {
            problems.add("证据不显著或样本少于 " + SMALL_SAMPLE + "，不能用“" + strong.group() + "”");
        }
        boolean allRandomized = randomized.containsAll(claim.evidence());
        Matcher causal = CAUSAL.matcher(claim.text());
        if (causal.find()) {
            if (!allRandomized) {
                problems.add("这不是随机分组的比较，不能用因果措辞“" + causal.group() + "”");
            } else if (weak && !strongWord) {
                problems.add("证据不显著或样本少于 " + SMALL_SAMPLE + "，不能用因果措辞“" + causal.group() + "”");
            }
        }
    }

    /** 带检验的证据要显著，所有证据的样本都不能太小。 */
    private static boolean isWeak(Map<String, Object> entry) {
        if (entry.containsKey("significant") && !Boolean.TRUE.equals(entry.get("significant"))) {
            return true;
        }
        Object n = entry.containsKey("n") ? entry.get("n") : entry.get("answered");
        return n instanceof Number number && number.intValue() < SMALL_SAMPLE;
    }
}
