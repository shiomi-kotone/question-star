package com.wenqu.core.survey;

import com.wenqu.core.expr.ExprRange;
import com.wenqu.core.expr.ExprType;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 题型扩展点（EXT-02）。新增题型只要实现这个接口并注册，编译器和答案校验的主流程不用改。 */
public interface QuestionType {

    /** 答案在表达式里的形状。 */
    enum Shape { SCALAR, LIST, MAP }

    String id();

    default boolean answerable() {
        return true;
    }

    default Shape shape() {
        return Shape.SCALAR;
    }

    /** 表达式里引用这道题时的类型。不作答的题型不会被调用。 */
    ExprType valueType(Map<String, Object> props);

    /** 矩阵的行，键是行的 value，值是这一行在表达式里的类型。 */
    default Map<String, ExprType> rows(Map<String, Object> props) {
        return Map.of();
    }

    /** 选项值到分值的映射。表达式里取分值而不是选项值，全部选项都带分值才生效。 */
    default Map<String, Double> scores(Map<String, Object> props) {
        return Map.of();
    }

    /**
     * 表达式里这道题可能取到的数值范围（矩阵是每一格的范围），算不出时为空。
     * 编译器用它推出计算变量的范围：结果页画“总分 3～15”，CHK-10 找出永远不成立的分档条件。
     */
    default Optional<ExprRange.Interval> valueRange(Map<String, Object> props) {
        return Optional.empty();
    }

    /** 检查 props，返回发现的问题。 */
    default List<String> checkProps(Map<String, Object> props) {
        return List.of();
    }

    /** 不含阅读题干的作答耗时估算，单位是秒。 */
    double answerSeconds(Map<String, Object> props, TimingModel timing);

    /** 结构上非空、但按这个题型算没答的答案，例如访谈题的 {text: ""}。null、空串、空列表和空对象已经按没答处理。 */
    default boolean blankAnswer(Object answer) {
        return false;
    }

    /** 校验一个非空答案，通过时返回 null。 */
    default String checkAnswer(Object answer, Map<String, Object> props) {
        return null;
    }
}
