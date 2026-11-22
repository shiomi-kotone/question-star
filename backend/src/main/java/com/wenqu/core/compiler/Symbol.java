package com.wenqu.core.compiler;

import com.wenqu.core.expr.ExprType;
import com.wenqu.core.survey.QuestionType;
import java.util.Map;

/** 表达式能引用的一个名字。 */
record Symbol(
        String name,
        Kind kind,
        ExprType type,
        String itemId,
        QuestionType.Shape shape,
        Map<String, ExprType> rows,
        Map<String, Double> scores,
        Object defaultValue) {

    enum Kind {
        QUESTION("question"), HIDDEN("hidden"), VARIABLE("variable"), ASSIGNED("set");

        final String wire;

        Kind(String wire) {
            this.wire = wire;
        }
    }

    Symbol withType(ExprType newType) {
        return new Symbol(name, kind, newType, itemId, shape, rows, scores, defaultValue);
    }
}
