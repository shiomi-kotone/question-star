package com.wenqu.core.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.ai.InsightVerifier.Claim;
import com.wenqu.core.ai.InsightVerifier.Verdict;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** AI-24、AI-25。期望值按 InsightVerifier 类注释和 docs/功能细化.md 第七节的规则手写。 */
class InsightVerifierTest {

    private static final InsightVerifier VERIFIER = new InsightVerifier();
    private static final String[] STRONG_WORDS = {"明显", "显著", "导致", "证明"};

    /** 显著且样本足够，所以措辞规则不干扰数字规则。 */
    private static Map<String, Object> strong() {
        return entry("n", 100, "significant", true, "pValue", 0.01);
    }

    private static Map<String, Object> entry(Object... pairs) {
        Map<String, Object> entry = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            entry.put((String) pairs[i], pairs[i + 1]);
        }
        return entry;
    }

    private static Map<String, Object> with(Map<String, Object> base, Object... pairs) {
        Map<String, Object> entry = new HashMap<>(base);
        entry.putAll(entry(pairs));
        return entry;
    }

    private static Verdict verify(String text, Map<String, Map<String, Object>> evidence, Set<String> randomized) {
        List<Verdict> verdicts = VERIFIER.verify(List.of(new Claim(text, List.copyOf(evidence.keySet()))), evidence, randomized);
        assertThat(verdicts).hasSize(1);
        return verdicts.get(0);
    }

    private static List<String> problems(String text, Map<String, Object> evidence) {
        return verify(text, Map.of("e", evidence), Set.of()).problems();
    }

    private static void assertPasses(String text, Map<String, Object> evidence) {
        assertThat(problems(text, evidence)).isEmpty();
    }

    private static void assertRejected(String text, Map<String, Object> evidence, String expected) {
        assertThat(problems(text, evidence)).anyMatch(problem -> problem.contains(expected));
    }

    // ---------- 证据编号 ----------

    @Test
    void claimWithoutEvidenceIsRejected() {
        Verdict verdict = VERIFIER.verify(List.of(new Claim("没有数字的结论", List.of())), Map.of("e", strong()), Set.of()).get(0);

        assertThat(verdict.passed()).isFalse();
        assertThat(verdict.problems()).containsExactly("这条结论没有引用证据");
    }

    @Test
    void unknownEvidenceIsRejected() {
        Verdict verdict = VERIFIER.verify(List.of(new Claim("没有数字的结论", List.of("e", "ghost", "phantom"))), Map.of("e", strong()), Set.of()).get(0);

        assertThat(verdict.problems()).containsExactly("证据编号不存在：ghost", "证据编号不存在：phantom");
    }

    @Test
    void verdictsKeepClaimOrder() {
        List<Verdict> verdicts = VERIFIER.verify(
                List.of(new Claim("甲", List.of("e")), new Claim("乙", List.of()), new Claim("丙", List.of("e"))),
                Map.of("e", strong()), Set.of());

        assertThat(verdicts).extracting(verdict -> verdict.claim().text()).containsExactly("甲", "乙", "丙");
        assertThat(verdicts).extracting(Verdict::passed).containsExactly(true, false, true);
    }

    // ---------- 数字 ----------

    @ParameterizedTest(name = "写 {0}，证据 {1}，通过 = {2}")
    @CsvSource({
        "41.2, 41.23, true",
        "41.3, 41.23, false",
        "41, 41.23, true",
        "42, 41.23, false",
        "41.23, 41.23, true",
        "41.230, 41.23, true",
        "41.24, 41.23, false",
        "41.3, 41.25, true",
        "41.2, 41.25, false",
        "3, 2.86, true",
        "2, 2.86, false",
        "2.9, 2.86, true",
        "0.1, 0.05, true",
        "7, 7.0, true",
        "7.0, 7, true",
        "6.8, 6.75, true",
        "6.7, 6.75, false"
    })
    void numbersMatchAfterRoundingToWrittenPrecision(String written, double evidence, boolean passes) {
        // n 取 1000，避免样本量碰巧和写出的数字相同。
        List<String> problems = problems("这一项的结果是 " + written + " 分。", entry("n", 1000, "mean", evidence));

        if (passes) {
            assertThat(problems).isEmpty();
        } else {
            assertThat(problems).containsExactly("数字 " + written + " 在所引证据里找不到");
        }
    }

    @ParameterizedTest(name = "{0}，证据 {1}，通过 = {2}")
    @CsvSource({
        "比例为 41.2%, 41.2, true",
        "比例为 41.3%, 41.2, false",
        "比例为 41.2％, 41.2, true",
        "比例为 41%, 41.2, true",
        "比例为 18%, 18.4, true",
        "比例为 19%, 18.4, false",
        "有 100.0% 的人选择, 100.0, true",
        // 证据是小数比例时不换算，41.2 在证据里找不到。
        "比例为 41.2%, 0.412, false"
    })
    void percentages(String text, double evidence, boolean passes) {
        assertThat(problems(text, entry("n", 1000, "percent", evidence)).isEmpty()).isEqualTo(passes);
    }

    @Test
    void numberAbsentFromEvidenceIsRejected() {
        assertThat(problems("共有 99 人填写。", entry("n", 1000))).containsExactly("数字 99 在所引证据里找不到");
    }

    @Test
    void everyMissingNumberIsReported() {
        assertThat(problems("甲 11，乙 22，丙 1000。", entry("n", 1000)))
                .containsExactly("数字 11 在所引证据里找不到", "数字 22 在所引证据里找不到");
    }

    @Test
    void textWithoutNumbersPasses() {
        assertPasses("多数同学倾向于选择第一项。", entry("n", 1000));
    }

    @Test
    void numbersFromUncitedEvidenceDoNotCount() {
        Map<String, Map<String, Object>> evidence = Map.of("a", entry("n", 1000, "mean", 5.0), "b", entry("n", 1000, "mean", 7.0));

        Verdict verdict = VERIFIER.verify(List.of(new Claim("均值是 7", List.of("a"))), evidence, Set.of()).get(0);

        assertThat(verdict.problems()).containsExactly("数字 7 在所引证据里找不到");
    }

    @Test
    void anyCitedEvidenceCanSupplyTheNumber() {
        Map<String, Map<String, Object>> evidence = Map.of("a", entry("n", 1000, "mean", 5.0), "b", entry("n", 1000, "mean", 7.0));

        assertThat(verify("均值分别是 5 和 7", evidence, Set.of()).problems()).isEmpty();
    }

    @Test
    void numbersInsideStringsAreNotEvidence() {
        assertRejected("大三有 3 人。", entry("n", 1000, "value", "3"), "数字 3");
    }

    @Test
    void nullValuesInEvidenceAreIgnored() {
        Map<String, Object> entry = entry("n", 1000);
        entry.put("sd", null);

        assertPasses("共 1000 人。", entry);
    }

    @Test
    void numbersInNestedCellsAreFound() {
        Map<String, Object> cell = new LinkedHashMap<>();
        cell.put("row", "大四");
        cell.put("count", 80L);
        cell.put("rowPercent", 41.2);
        Map<String, Object> entry = entry("n", 1000, "significant", true, "cells", List.of(Map.of("count", 7, "rowPercent", 18.4), cell));

        assertPasses("大四 80 人，比例 41.2%，高于大一的 18.4%。", entry);
        assertRejected("大四比例 41.9%。", entry, "数字 41.9");
    }

    @Test
    void numbersInNestedOptionsAndRowsAreFound() {
        Map<String, Object> entry = entry("n", 1000,
                "options", List.of(Map.of("label", "甲", "count", 12, "percent", 33.3)),
                "rows", List.of(Map.of("numeric", Map.of("mean", 3.75, "deep", List.of(Map.of("sd", 1.25))))));

        assertPasses("甲 12 人，占 33.3%，均值 3.75，标准差 1.25。", entry);
    }

    /** NPS 可以是负数。证据里是 -20，写 -20 必须能对上。 */
    @Test
    void negativeNumberFromEvidencePasses() {
        assertPasses("净推荐值为 -20。", entry("n", 1000, "score", -20.0));
    }

    /** 证据里是 20，写成 -20 是另一个数字。 */
    @Test
    void writingTheWrongSignIsRejected() {
        assertRejected("净推荐值为 -20。", entry("n", 1000, "score", 20.0), "-20");
    }

    // ---------- p 值 ----------

    @ParameterizedTest(name = "{0}，实际 p = {1}，通过 = {2}")
    @CsvSource(delimiter = '|', value = {
        "p < 0.05 | 0.01 | true",
        "p < 0.05 | 0.2 | false",
        "p<0.05 | 0.01 | true",
        "P < 0.05 | 0.01 | true",
        "p 值 < 0.05 | 0.01 | true",
        "p＜0.05 | 0.01 | true",
        "p ≤ 0.05 | 0.01 | true",
        "p < .05 | 0.01 | true",
        "p < .05 | 0.2 | false",
        "p < 0.05 | 0.05 | false",
        "p < 0.01 | 0.05 | false",
        "p > 0.05 | 0.2 | true",
        "p > 0.05 | 0.01 | false",
        "p ＞ 0.05 | 0.2 | true",
        "p ≥ 0.05 | 0.2 | true"
    })
    void thresholdsMustMatchActualPValue(String phrase, double p, boolean passes) {
        List<String> problems = problems("两组存在差异（" + phrase + "）。", entry("n", 1000, "pValue", p));

        if (passes) {
            assertThat(problems).isEmpty();
        } else {
            assertThat(problems).containsExactly("“" + phrase + "”和实际 p 值不符");
        }
    }

    @Test
    void thresholdIsNotSearchedInEvidence() {
        assertThat(problems("差异存在（p < 0.05）。", entry("n", 1000, "pValue", 0.01))).isEmpty();
    }

    @Test
    void thresholdWithoutAnyPValueIsRejected() {
        assertRejected("差异存在（p < 0.05）。", entry("n", 1000), "和实际 p 值不符");
    }

    @Test
    void thresholdMustHoldForEveryCitedPValue() {
        Map<String, Map<String, Object>> evidence = Map.of("a", entry("n", 1000, "pValue", 0.01), "b", entry("n", 1000, "pValue", 0.2));

        assertThat(verify("都有差异（p < 0.05）。", evidence, Set.of()).problems()).containsExactly("“p < 0.05”和实际 p 值不符");
    }

    @Test
    void exactPValueIsMatchedLikeOtherNumbers() {
        assertPasses("p = 0.01。", entry("n", 1000, "pValue", 0.0123));
        assertRejected("p = 0.02。", entry("n", 1000, "pValue", 0.0123), "数字 0.02");
    }

    @Test
    void otherNumbersNextToThresholdAreStillChecked() {
        assertThat(problems("差异存在（p < 0.05），均值 88。", entry("n", 1000, "pValue", 0.01))).containsExactly("数字 88 在所引证据里找不到");
    }

    // ---------- 强措辞 ----------

    @Test
    void strongWordsAreRejectedWhenNotSignificant() {
        for (String word : STRONG_WORDS) {
            assertRejected("两组差异" + word + "。", entry("n", 1000, "significant", false), "不能用“" + word + "”");
        }
    }

    @Test
    void strongWordsAreRejectedForSmallSamples() {
        for (String word : STRONG_WORDS) {
            assertRejected("两组差异" + word + "。", entry("n", 29, "significant", true), "不能用“" + word + "”");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"明显", "显著", "证明"})
    void strongWordsPassWhenSignificantAndLargeEnough(String word) {
        assertPasses("两组差异" + word + "。", entry("n", 30, "significant", true));
    }

    @Test
    void sampleBoundaryIsThirty() {
        assertPasses("差异显著。", entry("n", 30, "significant", true));
        assertRejected("差异显著。", entry("n", 29, "significant", true), "不能用“显著”");
    }

    @Test
    void answeredCountsAsSampleSizeWhenNIsAbsent() {
        assertRejected("结果明显偏高。", entry("answered", 20), "不能用“明显”");
        assertPasses("结果明显偏高。", entry("answered", 30));
    }

    @Test
    void descriptiveEvidenceWithLargeSampleIsNotWeak() {
        assertPasses("结果明显偏高。", entry("n", 100, "mean", 4.2));
    }

    /** 否定的说法是诚实的表述，不算强结论。 */
    @ParameterizedTest
    @ValueSource(strings = {"两组差异不显著。", "这一结果不能证明两者有关。", "两组没有明显差异。", "排除可疑答卷后差异不再显著。"})
    void negatedStrongWordIsAllowedOnWeakEvidence(String text) {
        assertPasses(text, entry("n", 1000, "significant", false));
    }

    @Test
    void negationHasToBeAdjacent() {
        assertRejected("两组差异不大但很显著。", entry("n", 1000, "significant", false), "不能用“显著”");
    }

    @Test
    void randomizedButNotSignificantCannotUseCausalWords() {
        Map<String, Object> evidence = entry("n", 1000, "significant", false);
        Verdict verdict = verify("这种表述提高了得分。", Map.of("e", evidence), Set.of("e"));
        assertThat(verdict.problems()).anyMatch(problem -> problem.contains("因果措辞"));
    }

    @Test
    void wordedThresholdIsCheckedAgainstActualP() {
        assertPasses("p 值小于 0.05。", entry("n", 1000, "significant", true, "pValue", 0.01));
        assertRejected("p 值小于 0.05。", entry("n", 1000, "significant", true, "pValue", 0.2), "和实际 p 值不符");
    }

    @Test
    void rangeIsNotReadAsNegativeNumber() {
        assertPasses("多数人选择 3-5 分。", entry("n", 1000, "a", 3, "b", 5));
    }

    @Test
    void oneWeakEvidenceMakesTheClaimWeak() {
        Map<String, Object> small = entry("n", 10, "significant", true);
        Map<String, Object> notSignificant = entry("n", 1000, "significant", false);

        for (Map<String, Object> weak : List.of(small, notSignificant)) {
            Map<String, Map<String, Object>> evidence = new LinkedHashMap<>();
            evidence.put("strong", strong());
            evidence.put("weak", weak);
            assertThat(verify("差异显著。", evidence, Set.of()).problems()).containsExactly("证据不显著或样本少于 30，不能用“显著”");

            Map<String, Map<String, Object>> reversed = new LinkedHashMap<>();
            reversed.put("weak", weak);
            reversed.put("strong", strong());
            assertThat(verify("差异显著。", reversed, Set.of()).problems()).containsExactly("证据不显著或样本少于 30，不能用“显著”");
        }
    }

    @Test
    void allStrongEvidenceAllowsTheWord() {
        Map<String, Map<String, Object>> evidence = new LinkedHashMap<>();
        evidence.put("a", strong());
        evidence.put("b", with(strong(), "n", 50));

        assertThat(verify("差异显著。", evidence, Set.of()).problems()).isEmpty();
    }

    // ---------- 因果措辞 ----------

    private static final String CAUSAL_WORDS = "导致,造成,引起,使得,提高了,降低了,因为,由于";

    private static List<String> causalWords() {
        return Arrays.asList(CAUSAL_WORDS.split(","));
    }

    @Test
    void causalWordsAreRejectedWithoutRandomization() {
        for (String word : causalWords()) {
            assertThat(verify("这个因素" + word + "结果变化。", Map.of("e", strong()), Set.of()).problems())
                    .as(word)
                    .containsExactly("这不是随机分组的比较，不能用因果措辞“" + word + "”");
        }
    }

    @Test
    void causalWordsPassForRandomizedSignificantEvidence() {
        for (String word : causalWords()) {
            assertThat(verify("这个因素" + word + "结果变化。", Map.of("e", strong()), Set.of("e")).problems())
                    .as(word)
                    .isEmpty();
        }
    }

    @Test
    void randomizedEvidenceStillNeedsToBeStrongForDaoZhi() {
        Map<String, Object> weak = entry("n", 1000, "significant", false);

        assertThat(verify("这个因素导致结果变化。", Map.of("e", weak), Set.of("e")).problems())
                .containsExactly("证据不显著或样本少于 30，不能用“导致”");
    }

    @Test
    void oneNonRandomizedEvidenceBlocksCausalWording() {
        Map<String, Map<String, Object>> evidence = new LinkedHashMap<>();
        evidence.put("random", strong());
        evidence.put("observed", strong());

        assertThat(verify("这个因素使得结果变化。", evidence, Set.of("random")).problems())
                .containsExactly("这不是随机分组的比较，不能用因果措辞“使得”");
    }

    @Test
    void weakObservationalDaoZhiViolatesBothRules() {
        assertThat(problems("这个因素导致结果变化。", entry("n", 10, "significant", false)))
                .containsExactly("证据不显著或样本少于 30，不能用“导致”", "这不是随机分组的比较，不能用因果措辞“导致”");
    }

    @Test
    void numberAndWordingProblemsAreReportedTogether() {
        assertThat(problems("差异显著，均值 88。", entry("n", 10, "significant", false)))
                .containsExactly("数字 88 在所引证据里找不到", "证据不显著或样本少于 30，不能用“显著”");
    }
}
