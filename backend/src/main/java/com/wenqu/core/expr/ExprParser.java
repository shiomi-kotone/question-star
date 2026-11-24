package com.wenqu.core.expr;

import com.wenqu.core.expr.Lexer.Kind;
import com.wenqu.core.expr.Lexer.Token;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 递归下降解析器，每个方法对应 docs/问卷协议.md 里的一条语法规则。（对应功能：LOG-01 表达式语言） */
public final class ExprParser {

    private static final Set<String> COMPARE = Set.of("=", "!=", ">", ">=", "<", "<=");

    private final List<Token> tokens;
    private int index;

    private ExprParser(List<Token> tokens) {
        this.tokens = tokens;
    }

    public static Expr parse(String source) {
        ExprParser parser = new ExprParser(Lexer.tokenize(source));
        Expr result = parser.or();
        Token rest = parser.peek();
        if (rest.kind() != Kind.END) {
            throw new ExprSyntaxException("“" + rest.text() + "”前面缺少运算符，或者多写了内容", rest.span());
        }
        return result;
    }

    private Token peek() {
        return tokens.get(index);
    }

    private Token advance() {
        return tokens.get(index++);
    }

    private Expr or() {
        Expr left = and();
        while (peek().isWord("or")) {
            advance();
            left = binary("or", left, and());
        }
        return left;
    }

    private Expr and() {
        Expr left = not();
        while (peek().isWord("and")) {
            advance();
            left = binary("and", left, not());
        }
        return left;
    }

    private Expr not() {
        if (peek().isWord("not")) {
            Token keyword = advance();
            Expr operand = not();
            return new Expr.Op("not", List.of(operand), new Expr.Span(keyword.start(), operand.span().end()));
        }
        return compare();
    }

    private Expr compare() {
        Expr left = add();
        Token current = peek();
        boolean comparing = current.kind() == Kind.OPERATOR && COMPARE.contains(current.text());
        if (comparing || current.isWord("in")) {
            advance();
            return binary(current.text(), left, add());
        }
        return left;
    }

    private Expr add() {
        Expr left = multiply();
        while (peek().isOperator("+") || peek().isOperator("-")) {
            String operator = advance().text();
            left = binary(operator, left, multiply());
        }
        return left;
    }

    private Expr multiply() {
        Expr left = unary();
        while (peek().isOperator("*") || peek().isOperator("/") || peek().isOperator("%")) {
            String operator = advance().text();
            left = binary(operator, left, unary());
        }
        return left;
    }

    private Expr unary() {
        if (peek().isOperator("-")) {
            Token minus = advance();
            Expr operand = unary();
            return new Expr.Op("neg", List.of(operand), new Expr.Span(minus.start(), operand.span().end()));
        }
        return primary();
    }

    private Expr primary() {
        Token token = advance();
        switch (token.kind()) {
            case NUMBER, STRING -> {
                return new Expr.Lit(token.value(), token.span());
            }
            case VARIABLE -> {
                String[] parts = (String[]) token.value();
                return new Expr.Var(parts[0], parts[1], token.span());
            }
            case IDENTIFIER -> {
                return word(token);
            }
            case END -> throw new ExprSyntaxException("表达式没有写完", token.span());
            default -> {
                if (token.isOperator("(")) {
                    Expr inner = or();
                    expect(")", "缺少右括号 )");
                    return inner;
                }
                if (token.isOperator("[")) {
                    return list(token);
                }
                throw new ExprSyntaxException("这里不应该出现“" + token.text() + "”", token.span());
            }
        }
    }

    private Expr word(Token token) {
        switch (token.text()) {
            case "true" -> {
                return new Expr.Lit(Boolean.TRUE, token.span());
            }
            case "false" -> {
                return new Expr.Lit(Boolean.FALSE, token.span());
            }
            case "null" -> {
                return new Expr.Lit(null, token.span());
            }
            case "and", "or", "not", "in" -> throw new ExprSyntaxException("“" + token.text() + "”的前面或后面缺少内容", token.span());
            default -> {
            }
        }
        if (!peek().isOperator("(")) {
            throw new ExprSyntaxException("“" + token.text() + "”不是关键字。变量要写在花括号里，例如 {" + token.text() + "}", token.span());
        }
        advance();
        List<Expr> arguments = expressionsUntil(")");
        int end = tokens.get(index - 1).end();
        return new Expr.Op(token.text(), arguments, new Expr.Span(token.start(), end));
    }

    private Expr list(Token open) {
        List<Expr> items = expressionsUntil("]");
        int end = tokens.get(index - 1).end();
        return new Expr.ListOf(items, new Expr.Span(open.start(), end));
    }

    private List<Expr> expressionsUntil(String close) {
        List<Expr> items = new ArrayList<>();
        if (peek().isOperator(close)) {
            advance();
            return items;
        }
        items.add(or());
        while (peek().isOperator(",")) {
            advance();
            items.add(or());
        }
        expect(close, "缺少 " + close);
        return items;
    }

    private void expect(String operator, String message) {
        if (!peek().isOperator(operator)) {
            throw new ExprSyntaxException(message, peek().span());
        }
        advance();
    }

    private static Expr binary(String operator, Expr left, Expr right) {
        return new Expr.Op(operator, List.of(left, right), new Expr.Span(left.span().start(), right.span().end()));
    }
}
