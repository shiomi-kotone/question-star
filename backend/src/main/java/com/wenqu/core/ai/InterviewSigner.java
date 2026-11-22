package com.wenqu.core.ai;

import com.wenqu.core.ai.InterviewAnswer.Turn;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 追问签名（AI-13）：服务端每发出一条追问，就对“哪次作答、哪道题、第几轮、问了什么、谁问的、当时的上下文”签名，
 * 签名随这一轮存进答案。提交时逐轮核对，填写者既不能伪造“AI 追问”，也不能在追问之后改掉追问所依据的回答。
 *
 * <p>签名内容：会话编号、题目 id、轮次（从 0 开始）、追问、模型、提示词版本、回答正文、这一轮之前每轮的回复。
 * 这一轮自己的回复在追问之后才写，不在签名里。字段按“长度:内容”拼接，避免不同字段串在一起后撞车。
 * HMAC-SHA256，密钥由调用方给（启动时随机生成或从配置读），服务端不保存发出过的追问。
 */
public final class InterviewSigner {

    private static final String ALGORITHM = "HmacSHA256";
    private final byte[] key;

    public InterviewSigner(byte[] key) {
        if (key == null || key.length < 16) {
            throw new IllegalArgumentException("签名密钥至少 16 字节");
        }
        this.key = key.clone();
    }

    /**
     * @param earlier 这一轮之前的各轮，只用到它们的回复
     */
    public String sign(String sessionId, String itemId, int round, String question, String model, String promptVersion, String text, List<Turn> earlier) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac(sessionId, itemId, round, question, model, promptVersion, text, earlier));
    }

    /** 每一轮都要带签名且对得上。没有追问时总是通过。 */
    public boolean verify(String sessionId, String itemId, InterviewAnswer.Parsed answer) {
        List<Turn> turns = answer.turns();
        for (int round = 0; round < turns.size(); round++) {
            Turn turn = turns.get(round);
            if (!valid(turn.sig(), sessionId, itemId, round, turn, answer.text(), turns.subList(0, round))) {
                return false;
            }
        }
        return true;
    }

    private boolean valid(String sig, String sessionId, String itemId, int round, Turn turn, String text, List<Turn> earlier) {
        if (sig == null || sig.isEmpty()) {
            return false;
        }
        byte[] given;
        try {
            given = Base64.getUrlDecoder().decode(sig);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(given, mac(sessionId, itemId, round, turn.question(), turn.model(), turn.promptVersion(), text, earlier));
    }

    private byte[] mac(String sessionId, String itemId, int round, String question, String model, String promptVersion, String text, List<Turn> earlier) {
        StringBuilder message = new StringBuilder("interview-turn");
        append(message, sessionId);
        append(message, itemId);
        append(message, String.valueOf(round));
        append(message, question);
        append(message, model);
        append(message, promptVersion);
        append(message, text);
        for (Turn turn : earlier) {
            append(message, turn.answer());
        }
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac.doFinal(message.toString().getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("JDK 缺少 HmacSHA256", e);
        }
    }

    private static void append(StringBuilder message, String field) {
        String value = field == null ? "" : field;
        message.append('|').append(value.length()).append(':').append(value);
    }
}
