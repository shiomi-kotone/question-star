package com.wenqu.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.auth.PasswordPolicy.Check;
import org.junit.jupiter.api.Test;

/** ACC-01 密码强度。分数按类注释里的规则手算：长度 ≥ 8 得 1 分、≥ 12 再 1 分，字符种类 ≥ 2 得 1 分、≥ 3 再 1 分。 */
class PasswordPolicyTest {

    @Test
    void blockingProblemsScoreZero() {
        assertThat(PasswordPolicy.check("Ab1!", "alice")).isEqualTo(new Check(0, "weak", java.util.List.of("至少 8 个字符")));
        assertThat(PasswordPolicy.check("x".repeat(65), "alice").problems()).containsExactly("最多 64 个字符");
        assertThat(PasswordPolicy.check("zzzzzzzzzzzz", "alice").problems()).containsExactly("不能全是同一个字符");
        assertThat(PasswordPolicy.check("Password123", "alice").problems()).containsExactly("这是很常见的密码，容易被猜到");
        assertThat(PasswordPolicy.check(null, null).score()).isZero();
    }

    @Test
    void lengthAndCharacterClassesAddPoints() {
        // 8 位、只有小写：1 分
        Check lower = PasswordPolicy.check("riverbed", "alice");
        assertThat(lower.score()).isEqualTo(1);
        assertThat(lower.acceptable()).isFalse();
        assertThat(lower.problems()).containsExactly("再加上数字、大写字母或符号，或者加长到 12 个字符以上");
        // 8 位、小写 + 数字：2 分，“中”，可以用
        assertThat(PasswordPolicy.check("river42x", "alice")).isEqualTo(new Check(2, "medium", java.util.List.of()));
        // 16 位只有小写的口令短语：2 分
        assertThat(PasswordPolicy.check("quietriverstones", "alice").score()).isEqualTo(2);
        // 8 位、三类：3 分
        assertThat(PasswordPolicy.check("River42x", "alice").level()).isEqualTo("strong");
        // 12 位、四类：4 分（上限）
        assertThat(PasswordPolicy.check("River-42-Stone", "alice")).isEqualTo(new Check(4, "very_strong", java.util.List.of()));
        // 中文算“其他”一类
        assertThat(PasswordPolicy.classes("问渠river")).isEqualTo(2);
    }

    @Test
    void containingTheUsernameCapsTheScore() {
        Check check = PasswordPolicy.check("Alice-2026-Spring", "alice");
        assertThat(check.score()).isEqualTo(1);
        assertThat(check.problems()).containsExactly("不要包含用户名");
        // 用户名太短时不检查
        assertThat(PasswordPolicy.check("Ab-2026-Spring", "ab").score()).isEqualTo(4);
    }
}
