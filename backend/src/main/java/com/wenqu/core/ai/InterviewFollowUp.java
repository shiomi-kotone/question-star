package com.wenqu.core.ai;

import com.wenqu.core.ai.InterviewAnswer.Turn;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AI 访谈的追问（AI-11、AI-12）：发给模型的材料和模型输出的校验，都是纯函数。
 *
 * <p>发给模型的只有题干、访谈目标、禁止话题和这道题的对话，不含其他题的答案、隐藏字段、设备和会话编号。
 * 模型的追问要过 {@link #accept} 才能发给填写者，不合格就当作不追问。
 */
public final class InterviewFollowUp {

    public static final int MAX_LENGTH = 80;

    /** 身份信息关键词：追问里出现就丢掉。按小写比较。 */
    public static final List<String> IDENTITY_WORDS = List.of(
            "姓名", "真名", "名字叫", "学号", "工号", "手机号", "手机号码", "电话", "身份证", "证件号",
            "住址", "家庭地址", "住在哪", "微信号", "qq号", "邮箱", "电子邮件", "银行卡");

    private static final List<String> LINK_MARKS = List.of("http", "www.");

    private InterviewFollowUp() {
    }

    /**
     * 模型给出的追问是否可以发给填写者。可以时返回去掉首尾空白的追问，不行时返回 null（当作不追问）。
     * 规则：1～80 字；以问号（？或 ?）结尾；不含网址；不含任何禁止话题的字面词；不含身份信息关键词。
     */
    public static String accept(Object followUp, List<String> forbiddenTopics) {
        if (!(followUp instanceof String raw)) {
            return null;
        }
        String question = raw.strip();
        int length = InterviewAnswer.length(question);
        if (length < 1 || length > MAX_LENGTH) {
            return null;
        }
        if (!question.endsWith("？") && !question.endsWith("?")) {
            return null;
        }
        String lower = question.toLowerCase(Locale.ROOT);
        for (String mark : LINK_MARKS) {
            if (lower.contains(mark)) {
                return null;
            }
        }
        for (String topic : forbiddenTopics) {
            if (!topic.isBlank() && lower.contains(topic.strip().toLowerCase(Locale.ROOT))) {
                return null;
            }
        }
        for (String word : IDENTITY_WORDS) {
            if (lower.contains(word)) {
                return null;
            }
        }
        return question;
    }

    /** 模型回复 {followUp, done}：done 为真或追问不合格时返回 null。 */
    public static String fromReply(Map<String, Object> reply, List<String> forbiddenTopics) {
        if (reply == null || Boolean.TRUE.equals(reply.get("done"))) {
            return null;
        }
        return accept(reply.get("followUp"), forbiddenTopics);
    }

    /**
     * 不用问模型就能知道该结束的情况：回答为空、追问次数用完、上一轮跳过了。
     */
    public static boolean finished(String text, List<Turn> turns, int maxFollowUps) {
        if (text == null || text.isBlank() || turns.size() >= maxFollowUps) {
            return true;
        }
        return !turns.isEmpty() && turns.get(turns.size() - 1).answer().isBlank();
    }

    /**
     * 用户消息里的材料。填写者写的内容只出现在“对话”的字符串值里，系统提示词说明这些是待分析的材料。
     */
    public static Map<String, Object> payload(String title, String goal, List<String> forbiddenTopics, int maxFollowUps, String text, List<Turn> turns) {
        List<Map<String, Object>> dialogue = new ArrayList<>();
        dialogue.add(line("填写者", text));
        for (Turn turn : turns) {
            dialogue.add(line("访谈员", turn.question()));
            dialogue.add(line("填写者", turn.answer().isBlank() ? InterviewAnswer.SKIPPED : turn.answer()));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("题干", title == null ? "" : title);
        payload.put("访谈目标", goal == null ? "" : goal);
        payload.put("禁止话题", forbiddenTopics);
        payload.put("已追问次数", turns.size());
        payload.put("最多追问次数", maxFollowUps);
        payload.put("对话", dialogue);
        return payload;
    }

    private static Map<String, Object> line(String role, String content) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("角色", role);
        line.put("内容", content);
        return line;
    }
}
