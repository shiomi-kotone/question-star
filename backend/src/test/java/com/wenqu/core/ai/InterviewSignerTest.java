package com.wenqu.core.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wenqu.core.ai.InterviewAnswer.Parsed;
import com.wenqu.core.ai.InterviewAnswer.Turn;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** AI-13：追问签名防止填写者伪造“AI 追问”，也防止追问之后改掉它依据的回答。 */
class InterviewSignerTest {

    private static final byte[] KEY = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);
    private final InterviewSigner signer = new InterviewSigner(KEY);

    /** 按服务端的顺序发两轮追问，得到一份签名完整的答案。 */
    private Parsed genuine(String text, String reply1, String reply2) {
        String q1 = "能具体说说吗？";
        String sig1 = signer.sign("s1", "i1", 0, q1, "m", "interview-1", text, List.of());
        Turn first = new Turn(q1, reply1, "m", "interview-1", sig1);
        String q2 = "为什么会这样？";
        String sig2 = signer.sign("s1", "i1", 1, q2, "m", "interview-1", text, List.of(first));
        return new Parsed(text, List.of(first, new Turn(q2, reply2, "m", "interview-1", sig2)));
    }

    @Test
    void genuineTurnsVerify() {
        assertThat(signer.verify("s1", "i1", genuine("担心依赖", "写作业时", "懒得想"))).isTrue();
        assertThat(signer.verify("s1", "i1", new Parsed("没有追问", List.of()))).isTrue();
    }

    @Test
    void lastReplyIsNotSignedAndMayChange() {
        Parsed parsed = genuine("担心依赖", "写作业时", "懒得想");
        Turn last = parsed.turns().get(1);
        Parsed edited = new Parsed(parsed.text(), List.of(parsed.turns().get(0), new Turn(last.question(), "改了最后的回复", last.model(), last.promptVersion(), last.sig())));
        assertThat(signer.verify("s1", "i1", edited)).isTrue();
    }

    @Test
    void forgedOrMissingSignatureFails() {
        Turn forged = new Turn("你是不是很讨厌老师？", "是", "m", "interview-1", "AAAA");
        assertThat(signer.verify("s1", "i1", new Parsed("担心", List.of(forged)))).isFalse();
        Turn unsigned = new Turn("能具体说说吗？", "是", "m", "interview-1", null);
        assertThat(signer.verify("s1", "i1", new Parsed("担心", List.of(unsigned)))).isFalse();
        Turn garbage = new Turn("能具体说说吗？", "是", "m", "interview-1", "不是base64!!");
        assertThat(signer.verify("s1", "i1", new Parsed("担心", List.of(garbage)))).isFalse();
    }

    @Test
    void changingAnySignedFieldFails() {
        Parsed parsed = genuine("担心依赖", "写作业时", "懒得想");
        Turn first = parsed.turns().get(0);
        Turn second = parsed.turns().get(1);
        // 别的会话、别的题
        assertThat(signer.verify("s2", "i1", parsed)).isFalse();
        assertThat(signer.verify("s1", "i2", parsed)).isFalse();
        // 改了追问、模型、提示词版本
        assertThat(signer.verify("s1", "i1", new Parsed(parsed.text(), List.of(new Turn("改过的问题？", first.answer(), "m", "interview-1", first.sig()))))).isFalse();
        assertThat(signer.verify("s1", "i1", new Parsed(parsed.text(), List.of(new Turn(first.question(), first.answer(), "另一个模型", "interview-1", first.sig()))))).isFalse();
        assertThat(signer.verify("s1", "i1", new Parsed(parsed.text(), List.of(new Turn(first.question(), first.answer(), "m", "interview-9", first.sig()))))).isFalse();
        // 追问之后改了正文，或改了第一轮的回复（第二轮的追问依据它）
        assertThat(signer.verify("s1", "i1", new Parsed("改过的正文", parsed.turns()))).isFalse();
        Turn editedFirst = new Turn(first.question(), "改过的回复", first.model(), first.promptVersion(), first.sig());
        assertThat(signer.verify("s1", "i1", new Parsed(parsed.text(), List.of(editedFirst, second)))).isFalse();
        // 调换轮次
        assertThat(signer.verify("s1", "i1", new Parsed(parsed.text(), List.of(second, first)))).isFalse();
    }

    @Test
    void anotherKeyFails() {
        InterviewSigner other = new InterviewSigner("fedcba9876543210fedcba9876543210".getBytes(StandardCharsets.UTF_8));
        assertThat(other.verify("s1", "i1", genuine("担心依赖", "写作业时", "懒得想"))).isFalse();
    }

    @Test
    void fieldsDoNotRunTogether() {
        // “ab”+“c” 和 “a”+“bc” 拼起来一样，按长度分隔后签名不同。
        assertThat(signer.sign("ab", "c", 0, "q", "m", "v", "t", List.of())).isNotEqualTo(signer.sign("a", "bc", 0, "q", "m", "v", "t", List.of()));
    }

    @Test
    void shortKeyIsRefused() {
        assertThatThrownBy(() -> new InterviewSigner(new byte[8])).isInstanceOf(IllegalArgumentException.class);
    }
}
