package com.wenqu.core.runtime;

import com.wenqu.core.expr.Evaluator;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 服务端重放校验（FIL-07）：必填、题型约束和跨题校验都按发布快照再做一遍，前端的校验只用于提示。（对应功能：LOG-12 动态必填和禁用、LOG-13 跨题校验） */
public final class AnswerValidator {

    public record Problem(String itemId, String message) {
    }

    /** cleaned 只保留实际走到、可见且可作答的题的答案。 */
    public record Result(List<Problem> problems, Map<String, Object> cleaned) {
        public boolean valid() {
            return problems.isEmpty();
        }
    }

    private final QuestionTypes types;

    public AnswerValidator(QuestionTypes types) {
        this.types = types;
    }

    @SuppressWarnings("unchecked")
    public Result validate(SurveyDefinition survey, Map<String, Object> compiled, SurveyWalker.Result walk, Map<String, Object> answers) {
        Map<String, Item> items = new HashMap<>();
        survey.blocks().forEach(block -> block.items().forEach(item -> items.put(item.id(), item)));
        Map<String, Map<String, Object>> itemInfo = (Map<String, Map<String, Object>>) compiled.get("items");

        List<Problem> problems = new ArrayList<>();
        Map<String, Object> cleaned = new LinkedHashMap<>();
        for (SurveyWalker.VisibleItem visible : walk.items()) {
            Item item = items.get(visible.id());
            boolean answerable = types.find(item.type()).map(QuestionType::answerable).orElse(false);
            if (item.code() == null || !visible.enabled() || !answerable) {
                continue;
            }
            Object answer = answers.get(item.code());
            if (isBlank(answer) || types.find(item.type()).map(type -> type.blankAnswer(answer)).orElse(false)) {
                if (visible.required()) {
                    problems.add(new Problem(item.id(), "这道题必须回答"));
                }
                continue;
            }
            String problem = types.find(item.type()).map(type -> type.checkAnswer(answer, item.props())).orElse(null);
            if (problem == null) {
                problem = matrixCompleteness(item, answer, visible.required());
            }
            if (problem == null) {
                problem = customValidation(itemInfo.get(item.id()), walk.values());
            }
            if (problem != null) {
                problems.add(new Problem(item.id(), problem));
            } else {
                cleaned.put(item.code(), answer);
            }
        }
        return new Result(problems, cleaned);
    }

    private static boolean isBlank(Object answer) {
        return answer == null
                || (answer instanceof String text && text.isEmpty())
                || (answer instanceof Collection<?> list && list.isEmpty())
                || (answer instanceof Map<?, ?> map && map.isEmpty());
    }

    /** 必答的矩阵题每一行都要答（矩阵多选每行至少选一项），必答的多项填空每一空都要填。 */
    private static String matrixCompleteness(Item item, Object answer, boolean required) {
        boolean matrix = "matrix_single".equals(item.type()) || "matrix_multiple".equals(item.type());
        boolean blanks = "multi_blank".equals(item.type());
        if (!required || !(matrix || blanks) || !(answer instanceof Map<?, ?> cells)) {
            return null;
        }
        if (item.props().get("rows") instanceof List<?> rows) {
            for (Object row : rows) {
                Object value = row instanceof Map<?, ?> map ? map.get("value") : null;
                if (isBlank(cells.get(String.valueOf(value))) || (cells.get(String.valueOf(value)) instanceof String text && text.isBlank())) {
                    return blanks ? "每一个空都必须填写" : "每一行都必须回答";
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static String customValidation(Map<String, Object> info, Map<String, Object> values) {
        Object validations = info.get("validations");
        if (validations == null) {
            return null;
        }
        for (Map<String, Object> validation : (List<Map<String, Object>>) validations) {
            if (!Evaluator.isTrue(Evaluator.evaluate(validation.get("expr"), values))) {
                return (String) validation.get("message");
            }
        }
        return null;
    }
}
