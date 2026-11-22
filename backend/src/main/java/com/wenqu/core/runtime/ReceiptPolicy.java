package com.wenqu.core.runtime;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

/**
 * 回执码的规则（FIL-14、FIL-15）：发布版本里的 settings.receipt 决定是否发码、能否撤回、撤回期限。
 * 规则按答卷绑定的版本判断，填写时看到的承诺就是撤回时执行的规则。
 */
public record ReceiptPolicy(boolean enabled, boolean allowWithdraw, int withdrawDays) {

    public static final int DEFAULT_WITHDRAW_DAYS = 7;
    public static final ReceiptPolicy DISABLED = new ReceiptPolicy(false, false, 0);

    /** 已经交到研究者手里的状态。对填写者一律显示“已收到”，不透露是否被标记可疑或作废。 */
    private static final Set<String> RECEIVED = Set.of("submitted", "flagged", "invalid");

    /** settings.receipt 存在且 enabled 不为 false 时启用；allowWithdraw 缺省为真，withdrawDays 缺省 7 天。 */
    public static ReceiptPolicy of(Map<String, Object> definition) {
        if (!(definition.get("settings") instanceof Map<?, ?> settings) || !(settings.get("receipt") instanceof Map<?, ?> receipt)) {
            return DISABLED;
        }
        if (Boolean.FALSE.equals(receipt.get("enabled"))) {
            return DISABLED;
        }
        boolean allowWithdraw = !Boolean.FALSE.equals(receipt.get("allowWithdraw"));
        int days = receipt.get("withdrawDays") instanceof Number number ? Math.max(0, number.intValue()) : DEFAULT_WITHDRAW_DAYS;
        return new ReceiptPolicy(true, allowWithdraw, days);
    }

    /** 撤回截止时刻；不允许撤回或还没提交时为空。 */
    public LocalDateTime deadline(LocalDateTime submittedAt) {
        return allowWithdraw && submittedAt != null ? submittedAt.plusDays(withdrawDays) : null;
    }

    public enum WithdrawCheck {
        OK, NOT_SUBMITTED, ALREADY_WITHDRAWN, NOT_ALLOWED, EXPIRED
    }

    /** 当前时间不晚于截止时刻才能撤回。 */
    public WithdrawCheck check(String state, LocalDateTime submittedAt, LocalDateTime now) {
        if ("withdrawn".equals(state)) {
            return WithdrawCheck.ALREADY_WITHDRAWN;
        }
        if (!RECEIVED.contains(state) || submittedAt == null) {
            return WithdrawCheck.NOT_SUBMITTED;
        }
        if (!enabled || !allowWithdraw) {
            return WithdrawCheck.NOT_ALLOWED;
        }
        return now.isAfter(deadline(submittedAt)) ? WithdrawCheck.EXPIRED : WithdrawCheck.OK;
    }

    /** 答卷状态到填写者可见状态的映射。 */
    public static String publicStatus(String state) {
        if (RECEIVED.contains(state)) {
            return "received";
        }
        return switch (state) {
            case "in_progress" -> "in_progress";
            case "withdrawn" -> "withdrawn";
            default -> "closed";
        };
    }
}
