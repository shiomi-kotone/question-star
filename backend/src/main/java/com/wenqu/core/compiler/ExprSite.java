package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.expr.Expr;

/** 问卷里出现表达式的一个位置。 */
record ExprSite(String key, String source, Expr expression, Location location, String nodeId, Moment moment, boolean condition) {

    /** 表达式在节点的哪个时刻求值，决定用数据流的入口状态还是出口状态。 */
    enum Moment {
        /** 作答之前，比如显示条件。 */
        BEFORE,
        /** 作答之后，比如跳转和校验，可以引用本题的答案。 */
        AFTER,
        /** 不绑定流程位置，计算变量在哪里被引用就在哪里检查。 */
        NONE
    }
}
