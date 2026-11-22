package com.wenqu.core.expr;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ExprFolderTest {

    private static Optional<Boolean> fold(String source) {
        return ExprFolder.constantCondition(ExprParser.parse(source));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "1 = 1",
        "true or {a} = 1",
        "{a} = 1 or true",
        "not false",
        "not not true",
        "1 + 1 = 2",
        "2 in [1, 2]",
        "isEmpty(null)",
        "len(\"ab\") = 2",
    })
    void alwaysTrue(String source) {
        assertThat(fold(source)).contains(true);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "1 = 2",
        "false and {a} = 1",
        "{a} = 1 and false",
        "not true",
        "null = 1",
        "{a} = 1 and {a} = 2",
        "{a} = \"x\" and {a} = \"y\"",
        "{a} = 1 and {b} = 2 and {a} = 3",
        "{m.r} = 1 and {m.r} = 2",
    })
    void alwaysFalse(String source) {
        assertThat(fold(source)).contains(false);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{a} = 1",
        "{a}",
        "not {a}",
        "true and {a} = 1",
        "false or {a} = 1",
        "{a} = 1 and {a} = 1",
        "{a} = 1 and {b} = 2",
        "{a} = 1 or {a} = 2",
        "{m.r} = 1 and {m.s} = 2",
        "{a} in [1, 2]",
    })
    void unknownWhenItDependsOnAnswers(String source) {
        assertThat(fold(source)).isEmpty();
    }
}
