package com.wenqu.core.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.QuestionTypes;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AI-11、AI-13：访谈题答案的格式、长度、轮数，旧数据的纯字符串，导出的追问文字。 */
class InterviewAnswerTest {

    private static final Map<String, Object> TWO = Map.of("goal", "了解原因", "maxFollowUps", 2);

    private static Map<String, Object> turn(String question, String answer) {
        Map<String, Object> turn = new HashMap<>();
        turn.put("question", question);
        turn.put("answer", answer);
        turn.put("model", "m1");
        turn.put("promptVersion", "interview-1");
        turn.put("sig", "abc");
        return turn;
    }

    private static Map<String, Object> answer(String text, Object... turns) {
        Map<String, Object> answer = new HashMap<>();
        answer.put("text", text);
        answer.put("turns", List.of(turns));
        return answer;
    }

    @Test
    void plainStringFromOldDataIsAccepted() {
        assertThat(InterviewAnswer.check("担心依赖", TWO)).isNull();
        InterviewAnswer.Parsed parsed = InterviewAnswer.parse("担心依赖");
        assertThat(parsed.text()).isEqualTo("担心依赖");
        assertThat(parsed.turns()).isEmpty();
    }

    @Test
    void objectWithTurnsIsAccepted() {
        assertThat(InterviewAnswer.check(answer("担心依赖", turn("能具体说说吗？", "写作业时")), TWO)).isNull();
        assertThat(InterviewAnswer.check(Map.of("text", "只有正文"), TWO)).isNull();
    }

    @Test
    void wrongShapesAreRejected() {
        assertThat(InterviewAnswer.check(42, TWO)).isEqualTo("答案格式不正确");
        assertThat(InterviewAnswer.check(Map.of("turns", List.of()), TWO)).isEqualTo("答案格式不正确");
        assertThat(InterviewAnswer.check(Map.of("text", "x", "turns", "不是列表"), TWO)).isEqualTo("答案格式不正确");
        Map<String, Object> noModel = turn("问？", "答");
        noModel.remove("model");
        assertThat(InterviewAnswer.check(answer("x", noModel), TWO)).isEqualTo("答案格式不正确");
        Map<String, Object> numericSig = turn("问？", "答");
        numericSig.put("sig", 3);
        assertThat(InterviewAnswer.check(answer("x", numericSig), TWO)).isEqualTo("答案格式不正确");
        // 有追问却没有正文：追问不可能凭空产生。
        assertThat(InterviewAnswer.check(answer("  ", turn("问？", "答")), TWO)).isEqualTo("答案格式不正确");
        assertThat(InterviewAnswer.check(answer("x", turn(" ", "答")), TWO)).isEqualTo("答案格式不正确");
    }

    @Test
    void textLimitIs2000CharactersCountedByCodePoint() {
        assertThat(InterviewAnswer.check("字".repeat(2000), TWO)).isNull();
        assertThat(InterviewAnswer.check("字".repeat(2001), TWO)).isEqualTo("回答不能超过 2000 字");
        // 表情占两个 UTF-16 单元，按一个字算。
        assertThat(InterviewAnswer.check("😀".repeat(2000), TWO)).isNull();
    }

    @Test
    void turnAnswerLimitIs1000AndEmptyMeansSkipped() {
        assertThat(InterviewAnswer.check(answer("x", turn("问？", "答".repeat(1000))), TWO)).isNull();
        assertThat(InterviewAnswer.check(answer("x", turn("问？", "答".repeat(1001))), TWO)).isEqualTo("每次回复不能超过 1000 字");
        assertThat(InterviewAnswer.check(answer("x", turn("问？", "")), TWO)).isNull();
        assertThat(InterviewAnswer.parse(answer("x", turn("问？", ""))).turns().get(0).skipped()).isTrue();
    }

    @Test
    void turnsMayNotExceedMaxFollowUps() {
        assertThat(InterviewAnswer.check(answer("x", turn("一？", "a"), turn("二？", "b")), TWO)).isNull();
        assertThat(InterviewAnswer.check(answer("x", turn("一？", "a"), turn("二？", "b"), turn("三？", "c")), TWO)).isEqualTo("追问轮数超过了上限");
        assertThat(InterviewAnswer.check(answer("x", turn("一？", "a")), Map.of("maxFollowUps", 0))).isEqualTo("追问轮数超过了上限");
    }

    @Test
    void maxFollowUpsDefaultsToTwoAndIsClampedToZeroThroughThree() {
        assertThat(InterviewAnswer.maxFollowUps(Map.of())).isEqualTo(2);
        assertThat(InterviewAnswer.maxFollowUps(null)).isEqualTo(2);
        assertThat(InterviewAnswer.maxFollowUps(Map.of("maxFollowUps", 5))).isEqualTo(3);
        assertThat(InterviewAnswer.maxFollowUps(Map.of("maxFollowUps", -1))).isEqualTo(0);
        assertThat(InterviewAnswer.maxFollowUps(Map.of("maxFollowUps", 1))).isEqualTo(1);
    }

    @Test
    void forbiddenTopicsDropBlankEntries() {
        assertThat(InterviewAnswer.forbiddenTopics(Map.of("forbiddenTopics", List.of(" 成绩 ", "", "家庭")))).containsExactly("成绩", "家庭");
        assertThat(InterviewAnswer.forbiddenTopics(Map.of())).isEmpty();
    }

    @Test
    void blankMeansNoTextAndNoTurns() {
        assertThat(InterviewAnswer.blank(Map.of("text", ""))).isTrue();
        assertThat(InterviewAnswer.blank(answer(""))).isTrue();
        assertThat(InterviewAnswer.blank(Map.of("text", "有"))).isFalse();
        assertThat(InterviewAnswer.blank("有")).isFalse();
        assertThat(InterviewAnswer.blank(42)).isFalse();
    }

    @Test
    void questionTypeUsesTheseRules() {
        QuestionType type = QuestionTypes.builtIn().find("ai.interview").orElseThrow();
        assertThat(type.checkAnswer("旧答案", TWO)).isNull();
        assertThat(type.checkAnswer(answer("x", turn("一？", "a"), turn("二？", "b"), turn("三？", "c")), TWO)).isEqualTo("追问轮数超过了上限");
        assertThat(type.blankAnswer(Map.of("text", ""))).isTrue();
        assertThat(type.blankAnswer(Map.of("text", "有"))).isFalse();
    }

    @Test
    void storedDropsSignaturesAndNormalizesOldStrings() {
        assertThat(InterviewAnswer.stored(answer("担心", turn("为什么？", "因为")))).isEqualTo(Map.of(
                "text", "担心",
                "turns", List.of(Map.of("question", "为什么？", "answer", "因为", "model", "m1", "promptVersion", "interview-1"))));
        assertThat(InterviewAnswer.stored("旧答案")).isEqualTo(Map.of("text", "旧答案", "turns", List.of()));
    }

    @Test
    void transcriptWritesOneLinePerQuestionAndAnswer() {
        assertThat(InterviewAnswer.transcript(answer("担心", turn("为什么？", "因为懒"), turn("还有吗？", ""))))
                .isEqualTo("问：为什么？\n答：因为懒\n问：还有吗？\n答：（跳过）");
        assertThat(InterviewAnswer.transcript("旧答案")).isNull();
        assertThat(InterviewAnswer.transcript(answer("没有追问"))).isNull();
        assertThat(InterviewAnswer.text(answer("正文"))).isEqualTo("正文");
    }
}
