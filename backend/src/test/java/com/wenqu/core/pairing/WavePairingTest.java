package com.wenqu.core.pairing;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.pairing.WavePairing.Duplicate;
import com.wenqu.core.pairing.WavePairing.Entry;
import com.wenqu.core.pairing.WavePairing.Pair;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 前后测配对（PKG-05）的匿名码匹配。 */
class WavePairingTest {

    @Test
    void normalizeIgnoresCaseWidthAndSeparators() {
        assertThat(WavePairing.normalize(" l-08 y ")).isEqualTo("L08Y");
        assertThat(WavePairing.normalize("Ｌ０８Ｙ")).isEqualTo("L08Y");
        assertThat(WavePairing.normalize("l.0_8·y")).isEqualTo("L08Y");
        assertThat(WavePairing.normalize(null)).isEmpty();
    }

    @Test
    void editDistanceOfExactlyOne() {
        assertThat(WavePairing.withinOneEdit("L08Y", "L09Y")).isTrue();
        assertThat(WavePairing.withinOneEdit("L08Y", "L8Y")).isTrue();
        assertThat(WavePairing.withinOneEdit("L08Y", "L08YZ")).isTrue();
        assertThat(WavePairing.withinOneEdit("L08Y", "L08Y")).isFalse();
        assertThat(WavePairing.withinOneEdit("L08Y", "L90Y")).isFalse();
        assertThat(WavePairing.withinOneEdit("L08Y", "08YZ")).isFalse();
    }

    /**
     * 前测：L08Y、W12K、Z03Q（重复两份）、AB（太短）、空、M15T。
     * 后测：l-08-y（配上）、W12K（配上）、Z03Q、M15F（和 M15T 只差一个字符，唯一候选）、C21P（无对应）。
     */
    @Test
    void exactDuplicateInvalidAndNear() {
        List<Entry> pre = List.of(new Entry(1, "L08Y"), new Entry(2, "W12K"), new Entry(3, "Z03Q"), new Entry(4, "z03q"), new Entry(5, "AB"),
                new Entry(6, null), new Entry(7, "M15T"));
        List<Entry> post = List.of(new Entry(11, "l-08-y"), new Entry(12, "W12K"), new Entry(13, "Z03Q"), new Entry(14, "M15F"), new Entry(15, "C21P"));

        WavePairing.Result strict = WavePairing.match(pre, post, false);
        assertThat(strict.pairs()).containsExactly(new Pair(1, 11, "L08Y", "L08Y", false), new Pair(2, 12, "W12K", "W12K", false));
        assertThat(strict.exact()).isEqualTo(2);
        assertThat(strict.nearAccepted()).isZero();
        assertThat(strict.nearCandidates()).containsExactly(new Pair(7, 14, "M15T", "M15F", true));
        assertThat(strict.duplicatePre()).containsExactly(new Duplicate("Z03Q", 2));
        assertThat(strict.duplicatePost()).isEmpty();
        assertThat(strict.invalidPre()).isEqualTo(2);
        // 重复的码作废后，后测的 Z03Q 没人可配
        assertThat(strict.unmatchedPre()).containsExactly("M15T");
        assertThat(strict.unmatchedPost()).containsExactly("C21P", "M15F", "Z03Q");

        WavePairing.Result loose = WavePairing.match(pre, post, true);
        assertThat(loose.pairs()).hasSize(3).last().isEqualTo(new Pair(7, 14, "M15T", "M15F", true));
        assertThat(loose.nearAccepted()).isEqualTo(1);
        assertThat(loose.unmatchedPre()).isEmpty();
        assertThat(loose.unmatchedPost()).containsExactly("C21P", "Z03Q");
    }

    /** 一个前测码有两个只差一个字符的后测码：分不清，不列为近似。 */
    @Test
    void ambiguousNearMatchIsNotSuggested() {
        WavePairing.Result result = WavePairing.match(List.of(new Entry(1, "K22A")), List.of(new Entry(2, "K22B"), new Entry(3, "K23A")), true);
        assertThat(result.nearCandidates()).isEmpty();
        assertThat(result.pairs()).isEmpty();
    }
}
