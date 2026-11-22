package com.wenqu.core.expr;

/** 表达式写法有误。message 直接给问卷作者看。 */
public class ExprSyntaxException extends RuntimeException {

    private final transient Expr.Span span;

    public ExprSyntaxException(String message, Expr.Span span) {
        super(message);
        this.span = span;
    }

    public Expr.Span span() {
        return span;
    }
}
