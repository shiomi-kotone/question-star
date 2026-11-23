package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.runtime.InviteProgress.Status;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** DST-12、14 名单进度。 */
class InviteProgressTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 22, 15, 42, 7);

    @Test
    void statusOrder() {
        assertThat(InviteProgress.status(null, null, null, null)).isEqualTo(Status.PENDING);
        assertThat(InviteProgress.status(null, T, null, null)).isEqualTo(Status.OPENED);
        assertThat(InviteProgress.status(null, T, T, null)).isEqualTo(Status.STARTED);
        assertThat(InviteProgress.status(null, T, T, T)).isEqualTo(Status.FINISHED);
        assertThat(InviteProgress.status(T, T, T, null)).isEqualTo(Status.REVOKED);
        // 填完后再停用仍算完成。
        assertThat(InviteProgress.status(T, T, T, T)).isEqualTo(Status.FINISHED);
        assertThat(InviteProgress.remindable(Status.STARTED)).isTrue();
        assertThat(InviteProgress.remindable(Status.FINISHED)).isFalse();
        assertThat(InviteProgress.remindable(Status.REVOKED)).isFalse();
    }

    @Test
    void anonymousRosterKeepsOnlyTheDay() {
        assertThat(InviteProgress.stamp(true, T)).isEqualTo(LocalDateTime.of(2026, 11, 22, 0, 0));
        assertThat(InviteProgress.stamp(false, T)).isEqualTo(T);
        assertThat(InviteProgress.outcome(true, "screened")).isNull();
        assertThat(InviteProgress.outcome(false, "screened")).isEqualTo("screened");
    }

    @Test
    void access() {
        assertThat(InviteProgress.access(false, null, null)).isEqualTo(DistributionAccess.Invite.MISSING);
        assertThat(InviteProgress.access(true, T, null)).isEqualTo(DistributionAccess.Invite.MISSING);
        assertThat(InviteProgress.access(true, null, T)).isEqualTo(DistributionAccess.Invite.USED);
        assertThat(InviteProgress.access(true, null, null)).isEqualTo(DistributionAccess.Invite.VALID);
    }
}
