package com.wenqu.core.expr;

import java.util.List;

/** 表达式语法树。语法见 docs/问卷协议.md 第五节。 */
public sealed interface Expr permits Expr.Lit, Expr.Var, Expr.ListOf, Expr.Op {

    Span span();

    /** 在原文中的位置，用于把错误定位到具体字符。 */
    record Span(int start, int end) {
        public int length() {
            return end - start;
        }
    }

    /** 字面量，值是 null、Boolean、Double 或 String。 */
    record Lit(Object value, Span span) implements Expr {
    }

    /** 变量引用，矩阵的某一行写作 {矩阵.行}，此时 path 不为空。 */
    record Var(String name, String path, Span span) implements Expr {
    }

    record ListOf(List<Expr> items, Span span) implements Expr {
    }

    /** 运算和函数调用，一元负号的 op 是 neg。 */
    record Op(String op, List<Expr> args, Span span) implements Expr {
    }
}
