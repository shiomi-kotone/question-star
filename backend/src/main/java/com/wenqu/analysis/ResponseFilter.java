package com.wenqu.analysis;

import com.wenqu.common.BusinessException;
import com.wenqu.core.expr.Evaluator;
import com.wenqu.core.expr.ExprParser;
import com.wenqu.core.expr.ExprSyntaxException;
import com.wenqu.core.expr.ExprTree;
import com.wenqu.core.runtime.ResponseScope;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** 筛选条件（ANA-07）：表达式文本只解析一次，再对每份答卷求值。没有条件时全部通过。 */
final class ResponseFilter {

    private final Map<String, Object> tree;

    private ResponseFilter(Map<String, Object> tree) {
        this.tree = tree;
    }

    static ResponseFilter parse(String source) {
        if (source == null || source.isBlank()) {
            return new ResponseFilter(null);
        }
        try {
            return new ResponseFilter(ExprTree.toTree(ExprParser.parse(source)));
        } catch (ExprSyntaxException e) {
            throw invalid(e.getMessage());
        }
    }

    boolean isEmpty() {
        return tree == null;
    }

    boolean matches(Map<String, Object> compiled, Map<String, Object> answers, Map<String, Object> computed, Map<String, Object> hidden) {
        if (tree == null) {
            return true;
        }
        try {
            return Evaluator.isTrue(Evaluator.evaluate(tree, ResponseScope.of(compiled, answers, computed, hidden)));
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            // 解析器不检查函数名和参数个数，这类写法要到求值时才发现。
            throw invalid("筛选条件用了不认识的函数，或者参数个数不对");
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "FILTER_INVALID", message);
    }
}
