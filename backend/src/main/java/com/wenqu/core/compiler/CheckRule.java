package com.wenqu.core.compiler;

/** 检查规则扩展点（EXT-03）。每条规则只读编译结果并报告诊断，互相独立。 */
interface CheckRule {
    void check(CompileContext context);
}
