package com.wenqu.core.expr;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 把表达式文本切成记号。中文输入法打出的标点单独提示，这是问卷作者最常见的错误。 */
final class Lexer {

    enum Kind { NUMBER, STRING, VARIABLE, IDENTIFIER, OPERATOR, END }

    record Token(Kind kind, String text, Object value, int start, int end) {
        Expr.Span span() {
            return new Expr.Span(start, end);
        }

        boolean isOperator(String operator) {
            return kind == Kind.OPERATOR && text.equals(operator);
        }

        boolean isWord(String word) {
            return kind == Kind.IDENTIFIER && text.equals(word);
        }
    }

    private static final Map<Character, String> FULL_WIDTH = Map.ofEntries(
            Map.entry('（', "("), Map.entry('）', ")"), Map.entry('，', ","),
            Map.entry('“', "\""), Map.entry('”', "\""), Map.entry('‘', "'"), Map.entry('’', "'"),
            Map.entry('＝', "="), Map.entry('＞', ">"), Map.entry('＜', "<"), Map.entry('！', "!"),
            Map.entry('【', "["), Map.entry('】', "]"), Map.entry('｛', "{"), Map.entry('｝', "}"));

    private final String source;
    private int position;

    private Lexer(String source) {
        this.source = source;
    }

    static List<Token> tokenize(String source) {
        return new Lexer(source).run();
    }

    private List<Token> run() {
        List<Token> tokens = new ArrayList<>();
        while (true) {
            skipSpaces();
            if (position >= source.length()) {
                tokens.add(new Token(Kind.END, "", null, position, position));
                return tokens;
            }
            tokens.add(next());
        }
    }

    private void skipSpaces() {
        while (position < source.length() && Character.isWhitespace(source.charAt(position))) {
            position++;
        }
    }

    private Token next() {
        char current = source.charAt(position);
        if (FULL_WIDTH.containsKey(current)) {
            throw error("这里用了中文标点“" + current + "”，请改成英文的 " + FULL_WIDTH.get(current), position, position + 1);
        }
        if (isAsciiDigit(current)) {
            return number();
        }
        if (Character.isDigit(current)) {
            throw error("这里用了全角数字“" + current + "”，请改成半角数字", position, position + 1);
        }
        if (current == '"' || current == '\'') {
            return string(current);
        }
        if (current == '{') {
            return variable();
        }
        if (isAsciiLetter(current) || current == '_') {
            return identifier();
        }
        if (Character.isLetter(current)) {
            int end = position;
            while (end < source.length() && Character.isLetterOrDigit(source.charAt(end))) {
                end++;
            }
            String word = source.substring(position, end);
            throw error("变量要写在花括号里，例如 {" + word + "}", position, end);
        }
        return operator(current);
    }

    private Token number() {
        int start = position;
        while (position < source.length() && isAsciiDigit(source.charAt(position))) {
            position++;
        }
        if (position + 1 < source.length() && source.charAt(position) == '.' && isAsciiDigit(source.charAt(position + 1))) {
            position++;
            while (position < source.length() && isAsciiDigit(source.charAt(position))) {
                position++;
            }
        }
        String text = source.substring(start, position);
        return new Token(Kind.NUMBER, text, Double.valueOf(text), start, position);
    }

    private Token string(char quote) {
        int start = position++;
        StringBuilder value = new StringBuilder();
        while (position < source.length()) {
            char current = source.charAt(position++);
            if (current == quote) {
                return new Token(Kind.STRING, source.substring(start, position), value.toString(), start, position);
            }
            if (current != '\\') {
                value.append(current);
                continue;
            }
            if (position >= source.length()) {
                break;
            }
            char escaped = source.charAt(position++);
            switch (escaped) {
                case 'n' -> value.append('\n');
                case 't' -> value.append('\t');
                case '\\', '"', '\'' -> value.append(escaped);
                default -> throw error("不认识的转义字符 \\" + escaped, position - 2, position);
            }
        }
        throw error("文本缺少结尾的引号", start, source.length());
    }

    private Token variable() {
        int start = position++;
        int close = source.indexOf('}', position);
        if (close < 0) {
            throw error("变量缺少结尾的 }", start, source.length());
        }
        String body = source.substring(position, close);
        int dot = body.indexOf('.');
        String name = dot < 0 ? body : body.substring(0, dot);
        String path = dot < 0 ? null : body.substring(dot + 1);
        if (!isName(name) || (path != null && !isName(path))) {
            throw error("变量名“" + body + "”不合法，只能包含文字、数字和下划线", start, close + 1);
        }
        position = close + 1;
        return new Token(Kind.VARIABLE, source.substring(start, position), new String[] {name, path}, start, position);
    }

    private static boolean isName(String name) {
        if (name.isEmpty() || !(Character.isLetter(name.charAt(0)) || name.charAt(0) == '_')) {
            return false;
        }
        return name.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '_');
    }

    private Token identifier() {
        int start = position;
        while (position < source.length()) {
            char current = source.charAt(position);
            if (!isAsciiLetter(current) && !isAsciiDigit(current) && current != '_') {
                break;
            }
            position++;
        }
        return new Token(Kind.IDENTIFIER, source.substring(start, position), null, start, position);
    }

    private static boolean isAsciiDigit(char value) {
        return value >= '0' && value <= '9';
    }

    private static boolean isAsciiLetter(char value) {
        return (value >= 'a' && value <= 'z') || (value >= 'A' && value <= 'Z');
    }

    private Token operator(char current) {
        int start = position;
        String pair = position + 1 < source.length() ? source.substring(position, position + 2) : "";
        switch (pair) {
            case ">=", "<=", "!=" -> {
                position += 2;
                return new Token(Kind.OPERATOR, pair, null, start, position);
            }
            case "==" -> throw error("相等只写一个等号 =", start, start + 2);
            case "&&" -> throw error("“并且”请写 and", start, start + 2);
            case "||" -> throw error("“或者”请写 or", start, start + 2);
            default -> {
            }
        }
        if ("=><+-*/%()[],".indexOf(current) < 0) {
            throw error("不认识的符号“" + current + "”", start, start + 1);
        }
        position++;
        return new Token(Kind.OPERATOR, String.valueOf(current), null, start, position);
    }

    private static ExprSyntaxException error(String message, int start, int end) {
        return new ExprSyntaxException(message, new Expr.Span(start, end));
    }
}
