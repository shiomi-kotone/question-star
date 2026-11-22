package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class AccessPasswordTest {

    @Test
    void derivationMatchesPublishedPbkdf2Sha256Vectors() {
        // RFC 7914 第 11 节：P="passwd"，S="salt"，c=1，dkLen=64。
        byte[] salt = "salt".getBytes();
        assertThat(HexFormat.of().formatHex(AccessPassword.derive("passwd", salt, 1, 64)))
                .isEqualTo("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc"
                        + "49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783");
        // 常用的公开向量：P="password"，S="salt"，dkLen=32，c=1 和 c=2。
        assertThat(HexFormat.of().formatHex(AccessPassword.derive("password", salt, 1, 32)))
                .isEqualTo("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b");
        assertThat(HexFormat.of().formatHex(AccessPassword.derive("password", salt, 2, 32)))
                .isEqualTo("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43");
    }

    @Test
    void hashThenMatch() {
        SecureRandom random = new SecureRandom();
        String stored = AccessPassword.hash("清如许2026", random);
        assertThat(stored).startsWith("pbkdf2-sha256$120000$");
        assertThat(stored).doesNotContain("清如许");
        assertThat(AccessPassword.matches("清如许2026", stored)).isTrue();
        assertThat(AccessPassword.matches("清如许2025", stored)).isFalse();
        assertThat(AccessPassword.matches("", stored)).isFalse();
        assertThat(AccessPassword.matches(null, stored)).isFalse();
        // 同一个密码每次加的盐不同。
        assertThat(AccessPassword.hash("清如许2026", random)).isNotEqualTo(stored);
    }

    @Test
    void malformedStoredValuesNeverMatch() {
        assertThat(AccessPassword.matches("abcd", null)).isFalse();
        assertThat(AccessPassword.matches("abcd", "abcd")).isFalse();
        assertThat(AccessPassword.matches("abcd", "bcrypt$1$aa$bb")).isFalse();
        assertThat(AccessPassword.matches("abcd", "pbkdf2-sha256$x$aa$bb")).isFalse();
        assertThat(AccessPassword.matches("abcd", "pbkdf2-sha256$0$c2FsdA==$AAAA")).isFalse();
        assertThat(AccessPassword.matches("abcd", "pbkdf2-sha256$1$!!$AAAA")).isFalse();
    }

    @Test
    void lengthCountsCharactersNotBytes() {
        assertThat(AccessPassword.acceptableLength("abc")).isFalse();
        assertThat(AccessPassword.acceptableLength("abcd")).isTrue();
        assertThat(AccessPassword.acceptableLength("问渠清如")).isTrue();
        assertThat(AccessPassword.acceptableLength("问渠清")).isFalse();
        assertThat(AccessPassword.acceptableLength("    ")).isFalse();
        assertThat(AccessPassword.acceptableLength("a".repeat(64))).isTrue();
        assertThat(AccessPassword.acceptableLength("a".repeat(65))).isFalse();
        assertThat(AccessPassword.acceptableLength(null)).isFalse();
    }
}
