package com.wenqu.core.expr;

/** 表达式的静态类型。element 只对列表有意义，表示元素类型。 */
public record ExprType(Kind kind, Kind element) {

    public enum Kind {
        NUMBER("数字"), STRING("文本"), BOOLEAN("真假值"), LIST("列表"), MAP("矩阵"), NULL("空值"), ANY("任意值");

        private final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public static final ExprType NUMBER = new ExprType(Kind.NUMBER, null);
    public static final ExprType STRING = new ExprType(Kind.STRING, null);
    public static final ExprType BOOLEAN = new ExprType(Kind.BOOLEAN, null);
    public static final ExprType MAP = new ExprType(Kind.MAP, null);
    public static final ExprType NULL = new ExprType(Kind.NULL, null);
    public static final ExprType ANY = new ExprType(Kind.ANY, null);

    public static ExprType listOf(Kind element) {
        return new ExprType(Kind.LIST, element);
    }

    public boolean is(Kind expected) {
        return kind == expected;
    }

    /** 空值和未知类型可以和任何类型搭配，已经报过错的表达式不再连带报错。 */
    public boolean isFlexible() {
        return kind == Kind.NULL || kind == Kind.ANY;
    }

    public boolean accepts(Kind expected) {
        return isFlexible() || kind == expected;
    }

    public String label() {
        return kind == Kind.LIST && element != null && element != Kind.ANY ? element.label + "列表" : kind.label;
    }
}
