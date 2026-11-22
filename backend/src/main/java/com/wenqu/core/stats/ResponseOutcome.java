package com.wenqu.core.stats;

import java.time.LocalDateTime;

/**
 * 一份答卷的去向。水流图（ANA-18）和回收概览（MGT-09）共用这一套规则，两页的数字才对得上。
 *
 * <pre>
 * 完成            submitted、flagged
 * 拒绝知情同意    abandoned 且有结束页（不同意时直接进入结束页）
 * 填写中          in_progress 且最近 30 分钟内保存过，可能还在填，不算流失
 * 流失            其余 in_progress，以及没有结束页的 abandoned
 * 不参与          invalid、withdrawn 等其他状态返回 null，由调用方单独列出
 * </pre>
 *
 * “现在”由调用方传入。updated_at 是数据库按会话时区写的，调用方应取数据库的 NOW()，和 JVM 时钟无关。
 */
public enum ResponseOutcome {
    COMPLETED, DECLINED, DROPPED, ACTIVE;

    public static final int ACTIVE_WINDOW_MINUTES = 30;

    public static ResponseOutcome classify(String state, String ending, LocalDateTime updatedAt, LocalDateTime now) {
        if ("submitted".equals(state) || "flagged".equals(state)) {
            return COMPLETED;
        }
        if ("abandoned".equals(state)) {
            return ending != null && !ending.isEmpty() ? DECLINED : DROPPED;
        }
        if ("in_progress".equals(state)) {
            return updatedAt != null && updatedAt.isAfter(now.minusMinutes(ACTIVE_WINDOW_MINUTES)) ? ACTIVE : DROPPED;
        }
        return null;
    }
}
