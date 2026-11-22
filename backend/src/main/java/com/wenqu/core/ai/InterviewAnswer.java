package com.wenqu.core.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 访谈题的答案（AI-11、AI-13）：{@code {text, turns: [{question, answer, model, promptVersion, sig}]}}。
 * 旧数据是纯字符串，按只有 text、没有追问处理。
 *
 * <p>answer 为空串（或只有空白）表示这一轮跳过（或者没回复就提交了）。sig 是服务端发出追问时的签名（见 {@link InterviewSigner}），
 * 提交时核对，保存时去掉。
 */
public final class InterviewAnswer {

    public static final int MAX_TEXT = 2000;
    public static final int MAX_TURN_ANSWER = 1000;
    /** 追问本身由服务端生成并签名，这里只防异常大的数据。 */
    public static final int MAX_QUESTION = 200;
    public static final int MAX_FOLLOW_UPS = 3;
    public static final int DEFAULT_FOLLOW_UPS = 2;
    public static final String SKIPPED = "（跳过）";

    public record Turn(String question, String answer, String model, String promptVersion, String sig) {
        public boolean skipped() {
            return answer.isBlank();
        }
    }

    public record Parsed(String text, List<Turn> turns) {
        public boolean blank() {
            return text.isEmpty() && turns.isEmpty();
        }
    }

    private InterviewAnswer() {
    }

    /** props.maxFollowUps，缺省 2，限制在 0～3。 */
    public static int maxFollowUps(Map<String, Object> props) {
        if (props != null && props.get("maxFollowUps") instanceof Number number) {
            return Math.max(0, Math.min(MAX_FOLLOW_UPS, number.intValue()));
        }
        return DEFAULT_FOLLOW_UPS;
    }

    /** 禁止话题，去掉空白项。 */
    public static List<String> forbiddenTopics(Map<String, Object> props) {
        List<String> topics = new ArrayList<>();
        if (props != null && props.get("forbiddenTopics") instanceof List<?> list) {
            for (Object topic : list) {
                if (topic instanceof String text && !text.isBlank()) {
                    topics.add(text.trim());
                }
            }
        }
        return topics;
    }

    /** 格式不对时返回 null，不检查长度和轮数。 */
    public static Parsed parse(Object answer) {
        if (answer instanceof String text) {
            return new Parsed(text, List.of());
        }
        if (!(answer instanceof Map<?, ?> map) || !(map.get("text") instanceof String text)) {
            return null;
        }
        Object rawTurns = map.get("turns");
        if (rawTurns == null) {
            return new Parsed(text, List.of());
        }
        if (!(rawTurns instanceof List<?> list)) {
            return null;
        }
        List<Turn> turns = new ArrayList<>();
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> turn)
                    || !(turn.get("question") instanceof String question)
                    || !(turn.get("answer") instanceof String reply)
                    || !(turn.get("model") instanceof String model)
                    || !(turn.get("promptVersion") instanceof String version)) {
                return null;
            }
            Object sig = turn.get("sig");
            if (sig != null && !(sig instanceof String)) {
                return null;
            }
            turns.add(new Turn(question, reply, model, version, (String) sig));
        }
        return new Parsed(text, turns);
    }

    /** 校验一个答案，通过时返回 null。 */
    public static String check(Object answer, Map<String, Object> props) {
        Parsed parsed = parse(answer);
        if (parsed == null) {
            return "答案格式不正确";
        }
        if (length(parsed.text()) > MAX_TEXT) {
            return "回答不能超过 " + MAX_TEXT + " 字";
        }
        if (parsed.turns().size() > maxFollowUps(props)) {
            return "追问轮数超过了上限";
        }
        if (!parsed.turns().isEmpty() && parsed.text().isBlank()) {
            return "答案格式不正确";
        }
        for (Turn turn : parsed.turns()) {
            if (turn.question().isBlank() || length(turn.question()) > MAX_QUESTION) {
                return "答案格式不正确";
            }
            if (length(turn.answer()) > MAX_TURN_ANSWER) {
                return "每次回复不能超过 " + MAX_TURN_ANSWER + " 字";
            }
        }
        return null;
    }

    /** 没写回答也没有追问时算没答。 */
    public static boolean blank(Object answer) {
        Parsed parsed = parse(answer);
        return parsed != null && parsed.blank();
    }

    /** 保存用的形状：去掉签名，统一成对象。格式不对时原样返回。 */
    public static Object stored(Object answer) {
        Parsed parsed = parse(answer);
        if (parsed == null) {
            return answer;
        }
        List<Map<String, Object>> turns = new ArrayList<>();
        for (Turn turn : parsed.turns()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("question", turn.question());
            entry.put("answer", turn.answer());
            entry.put("model", turn.model());
            entry.put("promptVersion", turn.promptVersion());
            turns.add(entry);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("text", parsed.text());
        result.put("turns", turns);
        return result;
    }

    /** 回答正文，导出的“变量名”列。格式不对时返回 null。 */
    public static String text(Object answer) {
        Parsed parsed = parse(answer);
        return parsed == null ? null : parsed.text();
    }

    /** 追问记录，导出的“变量名_追问”列：每轮“问：…”“答：…”各一行，跳过写“答：（跳过）”。没有追问时返回 null。 */
    public static String transcript(Object answer) {
        Parsed parsed = parse(answer);
        if (parsed == null || parsed.turns().isEmpty()) {
            return null;
        }
        List<String> lines = new ArrayList<>();
        for (Turn turn : parsed.turns()) {
            lines.add("问：" + turn.question());
            lines.add("答：" + (turn.skipped() ? SKIPPED : turn.answer()));
        }
        return String.join("\n", lines);
    }

    /** 按字符（码点）计数，一个汉字或表情算一个字。 */
    public static int length(String text) {
        return text.codePointCount(0, text.length());
    }
}
