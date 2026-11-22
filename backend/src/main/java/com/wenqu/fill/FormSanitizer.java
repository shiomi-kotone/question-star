package com.wenqu.fill;

import java.util.List;
import java.util.Map;

/** 填写者只能看到作答需要的内容：研究问题、题目来源、注意力题的答案和访谈题的访谈目标都不下发。 */
final class FormSanitizer {

    private static final List<String> SURVEY_FIELDS = List.of("researchQuestions", "extensions");
    private static final List<String> ITEM_FIELDS = List.of("origin", "classification", "rq", "tags");

    private FormSanitizer() {
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> forRespondent(Map<String, Object> definition) {
        SURVEY_FIELDS.forEach(definition::remove);
        for (Object block : (List<Object>) definition.get("blocks")) {
            for (Object element : (List<Object>) ((Map<String, Object>) block).get("items")) {
                Map<String, Object> item = (Map<String, Object>) element;
                ITEM_FIELDS.forEach(item::remove);
                if (item.get("props") instanceof Map<?, ?> props) {
                    props.remove("expected");
                    // AI 访谈题的访谈目标和禁止话题是给模型的，填写者看到会影响回答，追问由服务端按发布版本生成。
                    if ("ai.interview".equals(item.get("type"))) {
                        props.remove("goal");
                        props.remove("forbiddenTopics");
                    }
                }
            }
        }
        return definition;
    }
}
