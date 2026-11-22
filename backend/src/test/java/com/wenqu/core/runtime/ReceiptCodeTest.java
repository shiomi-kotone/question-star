package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReceiptCodeTest {

    @Test
    void wordListHas128DistinctTwoCharacterWords() {
        assertThat(ReceiptCode.WORDS).hasSize(128);
        assertThat(new HashSet<>(ReceiptCode.WORDS)).hasSize(128);
        for (String word : ReceiptCode.WORDS) {
            assertThat(word).hasSize(2);
            assertThat(word.codePoints().allMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN))
                    .as("%s 必须是两个汉字", word).isTrue();
        }
    }

    @Test
    void generatedCodesHaveTheCanonicalShape() {
        Random random = new Random(42);
        for (int i = 0; i < 500; i++) {
            String code = ReceiptCode.generate(random);
            assertThat(code).matches("\\p{IsHan}{2}-\\p{IsHan}{2}-\\p{IsHan}{2}-\\d{2}");
            String[] parts = code.split("-");
            assertThat(ReceiptCode.WORDS).contains(parts[0], parts[1], parts[2]);
            assertThat(ReceiptCode.normalize(code)).contains(code);
        }
    }

    @Test
    void smallNumbersArePaddedToTwoDigits() {
        // nextInt 依次返回 0、1、2、5：词表第 0、1、2 个词，数字 05。
        Random fixed = new Random() {
            private final int[] values = {0, 1, 2, 5};
            private int next;

            @Override
            public int nextInt(int bound) {
                return values[next++];
            }
        };
        assertThat(ReceiptCode.generate(fixed)).isEqualTo("清泉-远山-明月-05");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "清泉-远山-明月-37", "  清泉-远山-明月-37  ", "清泉远山明月37", "清泉 远山 明月 37", "清泉－远山－明月－37",
        "清泉—远山—明月—37", "清泉–远山–明月–37", "清泉·远山·明月·37", "清泉-远山-明月-３７", "清泉 - 远山\t明月　３7"
    })
    void acceptsCommonWritings(String input) {
        assertThat(ReceiptCode.normalize(input)).contains("清泉-远山-明月-37");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "", "清泉-远山-明月", "清泉-远山-明月-7", "清泉-远山-明月-370", "清泉-远山-黑夜-37", "清泉-远山-明月-ab",
        "清泉_远山_明月_37", "清泉-远山-明月-37-37", "37-清泉-远山-明月"
    })
    void rejectsUnknownWordsAndWrongDigits(String input) {
        assertThat(ReceiptCode.normalize(input)).isEmpty();
    }

    @Test
    void nullIsRejected() {
        assertThat(ReceiptCode.normalize(null)).isEmpty();
    }

    @Test
    void hashIsStableAndDistinct() {
        // 期望值用 PowerShell 和 Python 的 hashlib 独立算出：SHA-256("wenqu-receipt:v1:清泉-远山-明月-37")，UTF-8 编码。
        assertThat(ReceiptCode.hash("清泉-远山-明月-37")).isEqualTo(EXPECTED_HASH);
        assertThat(ReceiptCode.hash("清泉-远山-明月-37")).hasSize(64).matches("[0-9a-f]{64}");
        Set<String> hashes = new HashSet<>();
        Random random = new Random(7);
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String code = ReceiptCode.generate(random);
            if (codes.add(code)) {
                hashes.add(ReceiptCode.hash(code));
            }
        }
        assertThat(hashes).hasSameSizeAs(codes);
    }

    private static final String EXPECTED_HASH = "efae75ed49ea45f880d1b985207db7c2283f8c197b3181f148d4d9914004d353";
}
