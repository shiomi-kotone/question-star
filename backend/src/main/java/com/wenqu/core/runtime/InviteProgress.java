package com.wenqu.core.runtime;

import java.time.LocalDateTime;

/**
 * 名单的填写进度（DST-12、14）：未打开、打开过、填写中、已完成、已停用。
 *
 * <p>匿名问卷的名单只回答“这个人填完没有”：打开、开始、完成的时间都只记到天，不记结局（提交、不同意、配额已满），
 * 提交后答卷和名单断开。否则作者拿名单上的时间去对答卷的提交时间，就能认出是谁的答卷。
 */
public final class InviteProgress {

    private InviteProgress() {}

    public enum Status {
        PENDING("pending"), OPENED("opened"), STARTED("started"), FINISHED("finished"), REVOKED("revoked");

        private final String wire;

        Status(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    public static Status status(LocalDateTime revokedAt, LocalDateTime openedAt, LocalDateTime startedAt, LocalDateTime finishedAt) {
        if (finishedAt != null) {
            // 填完以后再停用，仍然算完成：名单统计的是谁填了。
            return Status.FINISHED;
        }
        if (revokedAt != null) {
            return Status.REVOKED;
        }
        if (startedAt != null) {
            return Status.STARTED;
        }
        return openedAt != null ? Status.OPENED : Status.PENDING;
    }

    /** 还能提醒的人：没停用、没填完。 */
    public static boolean remindable(Status status) {
        return status == Status.PENDING || status == Status.OPENED || status == Status.STARTED;
    }

    /** 名单上记下的时间：匿名问卷只记到当天零点。 */
    public static LocalDateTime stamp(boolean anonymous, LocalDateTime now) {
        return anonymous ? now.toLocalDate().atStartOfDay() : now;
    }

    /** 名单上记下的结局：匿名问卷不记。 */
    public static String outcome(boolean anonymous, String outcome) {
        return anonymous ? null : outcome;
    }

    /** 名单链接上，一个个人码此刻能不能进来。 */
    public static DistributionAccess.Invite access(boolean found, LocalDateTime revokedAt, LocalDateTime finishedAt) {
        if (!found) {
            return DistributionAccess.Invite.MISSING;
        }
        if (finishedAt != null) {
            return DistributionAccess.Invite.USED;
        }
        return revokedAt != null ? DistributionAccess.Invite.MISSING : DistributionAccess.Invite.VALID;
    }
}
