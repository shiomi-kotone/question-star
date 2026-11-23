package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** 人机验证的工作量证明（SEC-02）。用低难度让测试跑得快。 */
class ProofOfWorkTest {

    private static final byte[] KEY = "test-key-test-key-test-key".getBytes(StandardCharsets.UTF_8);
    private static final Instant NOW = Instant.parse("2026-11-23T08:00:00Z");

    private static String solve(String challenge, int difficulty) {
        for (int nonce = 0; ; nonce++) {
            if (ProofOfWork.solved(challenge, Integer.toString(nonce), difficulty)) {
                return Integer.toString(nonce);
            }
        }
    }

    @Test
    void solvedChallengePassesOnlyForItsSessionAndBeforeExpiry() {
        String challenge = ProofOfWork.issue(KEY, "session-a", NOW, 8, new SecureRandom());
        assertThat(challenge).startsWith("v1." + (NOW.getEpochSecond() + ProofOfWork.LIFETIME_SECONDS) + ".8.");
        String nonce = solve(challenge, 8);
        assertThat(ProofOfWork.verify(KEY, "session-a", challenge, nonce, NOW)).isEqualTo(ProofOfWork.Verdict.OK);
        // 换一个会话、换一把密钥：签名不对
        assertThat(ProofOfWork.verify(KEY, "session-b", challenge, nonce, NOW)).isEqualTo(ProofOfWork.Verdict.BAD_SIGNATURE);
        assertThat(ProofOfWork.verify("other-key-other-key-other".getBytes(StandardCharsets.UTF_8), "session-a", challenge, nonce, NOW))
                .isEqualTo(ProofOfWork.Verdict.BAD_SIGNATURE);
        // 过期
        assertThat(ProofOfWork.verify(KEY, "session-a", challenge, nonce, NOW.plusSeconds(ProofOfWork.LIFETIME_SECONDS + 1)))
                .isEqualTo(ProofOfWork.Verdict.EXPIRED);
    }

    @Test
    void tamperedOrUnsolvedChallengesFail() {
        String challenge = ProofOfWork.issue(KEY, "s", NOW, 12, new SecureRandom());
        // 把难度改低：签名对不上
        String easier = challenge.replace(".12.", ".1.");
        assertThat(ProofOfWork.verify(KEY, "s", easier, solve(easier, 1), NOW)).isEqualTo(ProofOfWork.Verdict.BAD_SIGNATURE);
        // 随便给个 nonce：大概率算不对（找一个确实不满足的）
        String wrong = "x";
        for (int i = 0; ProofOfWork.solved(challenge, wrong, 12); i++) {
            wrong = "x" + i;
        }
        assertThat(ProofOfWork.verify(KEY, "s", challenge, wrong, NOW)).isEqualTo(ProofOfWork.Verdict.UNSOLVED);
        assertThat(ProofOfWork.verify(KEY, "s", "garbage", "1", NOW)).isEqualTo(ProofOfWork.Verdict.MALFORMED);
        assertThat(ProofOfWork.verify(KEY, "s", null, "1", NOW)).isEqualTo(ProofOfWork.Verdict.MALFORMED);
    }

    /** 前导零位数的判断：已知 SHA-256("abc:...") 的值手算太麻烦，这里用难度 0 恒成立、难度 256 恒不成立两个边界。 */
    @Test
    void difficultyBoundaries() {
        assertThat(ProofOfWork.solved("anything", "0", 0)).isTrue();
        assertThat(ProofOfWork.solved("anything", "0", 256)).isFalse();
    }
}
