package com.wenqu.core.expr;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 把语法树转成发布时存储的 JSON 结构，前端只解释这个结构，不解析文本。 */
public final class ExprTree {

    private ExprTree() {
    }

    public static Map<String, Object> toTree(Expr expression) {
        Map<String, Object> node = new LinkedHashMap<>();
        switch (expression) {
            case Expr.Lit literal -> node.put("lit", literal.value());
            case Expr.Var variable -> {
                node.put("var", variable.name());
                if (variable.path() != null) {
                    node.put("path", variable.path());
                }
            }
            case Expr.ListOf list -> node.put("list", trees(list.items()));
            case Expr.Op operation -> {
                node.put("op", operation.op());
                node.put("args", trees(operation.args()));
            }
        }
        return node;
    }

    private static List<Map<String, Object>> trees(List<Expr> expressions) {
        return expressions.stream().map(ExprTree::toTree).toList();
    }
}
