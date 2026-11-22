package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class PassTokenTest {

    private static final Instant NOW = Instant.parse("2026-11-17T02:00:00Z");
    private static final Instant EXPIRES = Instant.parse("2026-11-17T04:00:00Z");

    private static byte[] key(int fill) {
        byte[] key = new byte[32];
        Arrays.fill(key, (byte) fill);
        return key;
    }

    @Test
    void validUntilExpiry() {
        PassToken tokens = new PassToken(key(1));
        String token = tokens.issue("abcd2345\nhash", EXPIRES);
        assertThat(token).startsWith(EXPIRES.getEpochSecond() + ".");
        assertThat(tokens.valid(token, "abcd2345\nhash", NOW)).isTrue();
        assertThat(tokens.valid(token, "abcd2345\nhash", EXPIRES.minusSeconds(1))).isTrue();
        // 正好到期就失效。
        assertThat(tokens.valid(token, "abcd2345\nhash", EXPIRES)).isFalse();
    }

    @Test
    void boundToScopeAndKey() {
        PassToken tokens = new PassToken(key(1));
        String token = tokens.issue("abcd2345\nhash", EXPIRES);
        assertThat(tokens.valid(token, "other234\nhash", NOW)).isFalse();
        // 改了密码（哈希变了）旧令牌失效。
        assertThat(tokens.valid(token, "abcd2345\nhash2", NOW)).isFalse();
        // 换了密钥（重启）旧令牌失效。
        assertThat(new PassToken(key(2)).valid(token, "abcd2345\nhash", NOW)).isFalse();
    }

    @Test
    void tamperedOrGarbageTokensFail() {
        PassToken tokens = new PassToken(key(1));
        String token = tokens.issue("s", EXPIRES);
        String signature = token.substring(token.indexOf('.') + 1);
        // 把过期时间往后改，签名就对不上了。
        assertThat(tokens.valid((EXPIRES.getEpochSecond() + 3600) + "." + signature, "s", NOW)).isFalse();
        assertThat(tokens.valid(null, "s", NOW)).isFalse();
        assertThat(tokens.valid("", "s", NOW)).isFalse();
        assertThat(tokens.valid(".", "s", NOW)).isFalse();
        assertThat(tokens.valid("123.", "s", NOW)).isFalse();
        assertThat(tokens.valid(".abc", "s", NOW)).isFalse();
        assertThat(tokens.valid("abc.def", "s", NOW)).isFalse();
        assertThat(tokens.valid(EXPIRES.getEpochSecond() + ".%%%", "s", NOW)).isFalse();
    }

    @Test
    void shortKeysAreRejected() {
        assertThatThrownBy(() -> new PassToken(new byte[8])).isInstanceOf(IllegalArgumentException.class);
    }
}
