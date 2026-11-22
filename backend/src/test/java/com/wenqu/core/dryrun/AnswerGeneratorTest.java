package com.wenqu.core.dryrun;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyReader;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 模拟答案要能通过服务端的题型校验（QuestionTypes.checkAnswer），每种题型各抽 300 次。 */
class AnswerGeneratorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final QuestionTypes TYPES = QuestionTypes.builtIn();
    private static final int DRAWS = 300;

    @SuppressWarnings("unchecked")
    private static Item item(String type, String props) {
        SurveyDefinition survey = SurveyReader.read((Map<String, Object>) JSON.readValue("""
                {"meta": {"title": "t"}, "settings": {}, "blocks": [{"id": "b", "title": "b", "items": [
                  {"id": "i", "code": "q", "type": "%s", "title": "题", "required": true, "props": %s}]}]}""".formatted(type, props), Map.class));
        return survey.blocks().get(0).items().get(0);
    }

    private static Set<Object> drawValid(Item item) {
        AnswerGenerator generator = new AnswerGenerator(new Random(1));
        Set<Object> seen = new HashSet<>();
        for (int i = 0; i < DRAWS; i++) {
            Object answer = generator.answer(item, Map.of(), Map.of(), null, i);
            assertThat(TYPES.find(item.type()).orElseThrow().checkAnswer(answer, item.props())).as("%s 的答案 %s", item.type(), answer).isNull();
            seen.add(answer);
        }
        return seen;
    }

    @Test
    void choiceAnswersUseExistingOptionsAndFillOtherText() {
        Set<Object> seen = drawValid(item("single_choice", """
                {"choices": [{"value": "a", "label": "甲"}, {"value": "o", "label": "其他", "allowText": true}]}"""));
        assertThat(seen).contains("a", Map.of("value", "o", "text", "模拟回答"));
        drawValid(item("dropdown", "{\"choices\": [{\"value\": \"x\", \"label\": \"X\"}]}"));
    }

    @Test
    void multipleChoiceRespectsLimitsAndExclusiveOptions() {
        Set<Object> seen = drawValid(item("multiple_choice", """
                {"minSelected": 2, "maxSelected": 3, "choices": [{"value": "a", "label": "a"}, {"value": "b", "label": "b"},
                  {"value": "c", "label": "c"}, {"value": "d", "label": "d"}, {"value": "n", "label": "都没有", "exclusive": true}]}"""));
        // 至少选 2 项时不能单选互斥项
        assertThat(seen).noneMatch(answer -> ((List<?>) answer).contains("n"));
        Set<Object> loose = drawValid(item("multiple_choice", """
                {"choices": [{"value": "a", "label": "a"}, {"value": "b", "label": "b"}, {"value": "n", "label": "都没有", "exclusive": true}]}"""));
        assertThat(loose).contains(List.of("n"));
    }

    @Test
    void textMeetsFormatAndLength() {
        Set<Object> phones = drawValid(item("short_text", "{\"format\": \"phone\"}"));
        assertThat(phones).allMatch(phone -> String.valueOf(phone).startsWith("100"));
        Set<Object> mails = drawValid(item("short_text", "{\"format\": \"email\"}"));
        assertThat(mails).allMatch(mail -> String.valueOf(mail).endsWith("@example.com"));
        drawValid(item("short_text", "{\"format\": \"number\"}"));
        drawValid(item("multi_line_text", "{\"minLength\": 30, \"maxLength\": 35}"));
        drawValid(item("short_text", "{\"maxLength\": 3}"));
    }

    @Test
    void numbersStayInRangeWithAllowedDecimals() {
        Set<Object> integers = drawValid(item("number", "{\"min\": 0.35, \"max\": 3.2, \"decimals\": 0}"));
        assertThat(integers).containsOnly(1L, 2L, 3L);
        drawValid(item("number", "{\"min\": -5, \"max\": 5, \"decimals\": 2}"));
        drawValid(item("number", "{\"max\": -10}"));
        drawValid(item("number", "{}"));
    }

    @Test
    void datesAndTimesStayInRange() {
        drawValid(item("date", "{\"min\": \"2024-02-27\", \"max\": \"2024-03-02\"}"));
        drawValid(item("date", "{\"max\": \"1990-01-01\"}"));
        drawValid(item("date", "{\"mode\": \"time\", \"min\": \"09:30\", \"max\": \"10:00\"}"));
        drawValid(item("date", "{\"mode\": \"datetime\", \"min\": \"2024-05-01T08:00\", \"max\": \"2024-05-01T09:00\"}"));
    }

    @Test
    void scalesAndMatrixCoverEveryLevel() {
        assertThat(drawValid(item("likert", "{\"levels\": 7}"))).hasSize(7);
        assertThat(drawValid(item("rating", "{\"max\": 3}"))).containsOnly(1, 2, 3);
        assertThat(drawValid(item("nps", "{}"))).hasSize(11);
        Set<Object> cells = drawValid(item("matrix_single", """
                {"rows": [{"value": "r1", "label": "一"}, {"value": "r2", "label": "二"}],
                 "columns": [{"value": "1", "label": "低"}, {"value": "2", "label": "高"}]}"""));
        assertThat(cells).allMatch(answer -> ((Map<?, ?>) answer).keySet().equals(Set.of("r1", "r2")));
    }

    @Test
    void straightLinerPicksTheSameLevelEverywhere() {
        AnswerGenerator generator = new AnswerGenerator(new Random(2));
        Item likert = item("likert", "{\"levels\": 5}");
        Item matrix = item("matrix_single", """
                {"rows": [{"value": "r1", "label": "一"}, {"value": "r2", "label": "二"}],
                 "columns": [{"value": "1", "label": "1"}, {"value": "2", "label": "2"}, {"value": "3", "label": "3"}, {"value": "4", "label": "4"}, {"value": "5", "label": "5"}]}""");
        assertThat(generator.answer(likert, Map.of(), Map.of(), 0.65, 1)).isEqualTo(4);
        assertThat(generator.answer(matrix, Map.of(), Map.of(), 0.65, 1)).isEqualTo(Map.of("r1", "4", "r2", "4"));
    }

    @Test
    void interviewAnswersHaveNoFollowUps() {
        Set<Object> answers = drawValid(item("ai.interview", "{\"goal\": \"了解原因\"}"));
        assertThat(answers).allMatch(answer -> ((Map<?, ?>) answer).get("turns").equals(List.of()));
    }
}
