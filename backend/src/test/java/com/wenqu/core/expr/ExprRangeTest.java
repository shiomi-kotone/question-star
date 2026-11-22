package com.wenqu.core.expr;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.expr.ExprRange.Bounds;
import com.wenqu.core.expr.ExprRange.Cells;
import com.wenqu.core.expr.ExprRange.Interval;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** 区间分析：期望值都按手算写出。q1～q3 是 1～5 的五级量表，nps 是 0～10，m 是三行、每格 0～4 分的矩阵。 */
class ExprRangeTest {

    private static final Map<String, Interval> NAMES = Map.of(
            "q1", new Interval(1, 5), "q2", new Interval(1, 5), "q3", new Interval(1, 5),
            "nps", new Interval(0, 10), "温度", new Interval(-10, 30));

    private static final ExprRange.Resolver RESOLVER = new ExprRange.Resolver() {
        @Override
        public Optional<Bounds> range(String name, String path) {
            if (name.equals("m")) {
                return path == null ? Optional.empty() : Optional.of(Bounds.exact(new Interval(0, 4)));
            }
            return Optional.ofNullable(NAMES.get(name)).filter(ignored -> path == null).map(Bounds::exact);
        }

        @Override
        public Optional<Cells> cells(String name) {
            return name.equals("m") ? Optional.of(new Cells(Bounds.exact(new Interval(0, 4)), 3)) : Optional.empty();
        }
    };

    private static Optional<Bounds> range(String source) {
        return ExprRange.of(ExprParser.parse(source), RESOLVER);
    }

    private static Interval full(String source) {
        return range(source).orElseThrow().full();
    }

    private static Interval loose(String source) {
        return range(source).orElseThrow().loose();
    }

    @Test
    void arithmeticFollowsIntervalRules() {
        // 1+1+1 = 3，5+5+5 = 15
        assertThat(full("{q1} + {q2} + {q3}")).isEqualTo(new Interval(3, 15));
        // 1-5 = -4，5-1 = 4
        assertThat(full("{q1} - {q2}")).isEqualTo(new Interval(-4, 4));
        // 乘法取四个端点乘积的最小和最大：-10×0、-10×10、30×0、30×10
        assertThat(full("{温度} * {nps}")).isEqualTo(new Interval(-100, 300));
        // (3～15) / 3 = 1～5
        assertThat(full("({q1} + {q2} + {q3}) / 3")).isEqualTo(new Interval(1, 5));
        // 负号：-(1～5) = -5～-1；加上 6 得 1～5
        assertThat(full("6 - {q1}")).isEqualTo(new Interval(1, 5));
        assertThat(full("-{q1}")).isEqualTo(new Interval(-5, -1));
    }

    @Test
    void unknownNamesAndRiskyOperationsGiveNoRange() {
        assertThat(range("{q1} + {性别}")).isEmpty();
        // 除数可能为 0，求值时得到空值，不推断
        assertThat(range("{q1} / {nps}")).isEmpty();
        assertThat(range("{q1} % 2")).isEmpty();
        assertThat(range("\"文字\"")).isEmpty();
        assertThat(range("count({q1}, {q2})")).isEmpty();
        // 矩阵整题不是一个数
        assertThat(range("{m} + 1")).isEmpty();
    }

    @Test
    void aggregatesUseAllAnswersForFullAndAnySubsetForLoose() {
        // 全部作答：sum 3～15，avg 1～5
        assertThat(full("sum({q1}, {q2}, {q3})")).isEqualTo(new Interval(3, 15));
        assertThat(full("avg({q1}, {q2}, {q3})")).isEqualTo(new Interval(1, 5));
        // 只答一题时 sum 可以低到 1：loose 的下限是最小那一项
        assertThat(loose("sum({q1}, {q2}, {q3})")).isEqualTo(new Interval(1, 15));
        // 有正有负：负的部分 -10，正的部分 30 + 10
        assertThat(loose("sum({温度}, {nps})")).isEqualTo(new Interval(-10, 40));
        assertThat(full("sum({温度}, {nps})")).isEqualTo(new Interval(-10, 40));
        // min：最小值的范围是 [各下限的最小, 各上限的最小]
        assertThat(full("min({q1}, {nps})")).isEqualTo(new Interval(0, 5));
        assertThat(full("max({q1}, {nps})")).isEqualTo(new Interval(1, 10));
        // 列表参数展开
        assertThat(full("sum([{q1}, {q2}])")).isEqualTo(new Interval(2, 10));
    }

    @Test
    void matrixRowsAndWholeMatrix() {
        assertThat(full("{m.a} + {m.b}")).isEqualTo(new Interval(0, 8));
        // 三行，每格 0～4
        assertThat(full("sum({m})")).isEqualTo(new Interval(0, 12));
        assertThat(full("avg({m})")).isEqualTo(new Interval(0, 4));
    }

    @Test
    void roundIsAppliedToBothEnds() {
        // (3～15)/7 = 0.428…～2.142…，保留 1 位 → 0.4～2.1
        assertThat(full("round(({q1} + {q2} + {q3}) / 7, 1)")).isEqualTo(new Interval(0.4, 2.1));
        assertThat(full("round({q1} / 2)")).isEqualTo(new Interval(1, 3));
        assertThat(range("round({q1}, {q2})")).isEmpty();
    }

    @Test
    void impossibleComparisonsAreFound() {
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} + {q2} + {q3} >= 16"), RESOLVER)).isPresent();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} + {q2} + {q3} > 15"), RESOLVER)).isPresent();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} + {q2} + {q3} >= 15"), RESOLVER)).isEmpty();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} < 1"), RESOLVER)).isPresent();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} <= 1"), RESOLVER)).isEmpty();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{nps} = 11"), RESOLVER)).isPresent();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{nps} = 7"), RESOLVER)).isEmpty();
        // 两边都是变量：q1 最大 5，nps + 5 最小 5，“>”不可能、“>=”在 5 = 5 时成立
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} > {nps} + 5"), RESOLVER)).isPresent();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} >= {nps} + 5"), RESOLVER)).isEmpty();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} > {q2} + 5"), RESOLVER)).isPresent();
    }

    @Test
    void andNeedsOneImpossibleSideOrNeedsBoth() {
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} >= 3 and {q2} > 5"), RESOLVER)).isPresent();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} >= 3 or {q2} > 5"), RESOLVER)).isEmpty();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} > 5 or {q2} > 5"), RESOLVER)).isPresent();
        // not、!= 不推断
        assertThat(ExprRange.neverTrue(ExprParser.parse("not ({q1} >= 1)"), RESOLVER)).isEmpty();
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} != 9"), RESOLVER)).isEmpty();
    }

    @Test
    void sumWithMissingAnswersIsNotReportedAsImpossible() {
        // 全部作答时总和至少 3；但 sum 跳过没答的题，只答一题时可以是 1 或 2，所以“<= 2”可能成立
        assertThat(ExprRange.neverTrue(ExprParser.parse("sum({q1}, {q2}, {q3}) <= 2"), RESOLVER)).isEmpty();
        // 四则运算遇到空值整体为空，比较为假，所以按全部作答判断是安全的
        assertThat(ExprRange.neverTrue(ExprParser.parse("{q1} + {q2} + {q3} <= 2"), RESOLVER)).isPresent();
    }
}
