package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.runtime.DistributionAccess.Situation;
import com.wenqu.core.runtime.DistributionAccess.Status;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** DST-04～07 的状态判断。期望值按规则手写。 */
class DistributionAccessTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 17, 10, 0, 0);

    /** 已发布、收集中、没有任何限制的投放。 */
    private static Situation open() {
        return new Situation(true, "collecting", "open", null, null, null, 0, false, false);
    }

    private static Situation with(String surveyState, String distributionState) {
        return new Situation(true, surveyState, distributionState, null, null, null, 0, false, false);
    }

    private static Situation schedule(LocalDateTime opensAt, LocalDateTime closesAt) {
        return new Situation(true, "collecting", "open", opensAt, closesAt, null, 0, false, false);
    }

    private static Situation cap(Integer max, long collected) {
        return new Situation(true, "collecting", "open", null, null, max, collected, false, false);
    }

    private static Situation password(boolean granted) {
        return new Situation(true, "collecting", "open", null, null, null, 0, true, granted);
    }

    @Test
    void plainLinkIsOpen() {
        assertThat(DistributionAccess.entry(open(), NOW)).isEqualTo(Status.OPEN);
        assertThat(Status.OPEN.wire()).isEqualTo("open");
    }

    @Test
    void surveyStateComesFirst() {
        Situation unpublished = new Situation(false, "draft", "open", null, null, null, 0, false, false);
        assertThat(DistributionAccess.entry(unpublished, NOW)).isEqualTo(Status.NOT_PUBLISHED);
        assertThat(DistributionAccess.entry(with("ended", "open"), NOW)).isEqualTo(Status.ENDED);
        assertThat(DistributionAccess.entry(with("archived", "open"), NOW)).isEqualTo(Status.ENDED);
        assertThat(DistributionAccess.entry(with("paused", "open"), NOW)).isEqualTo(Status.PAUSED);
        assertThat(DistributionAccess.entry(with("collecting", "closed"), NOW)).isEqualTo(Status.ENDED);
        assertThat(DistributionAccess.entry(with("collecting", "paused"), NOW)).isEqualTo(Status.PAUSED);
    }

    @Test
    void surveyClosedWinsOverEverythingElse() {
        // 问卷已结束，同时没到开始时间、已满、要密码：只报“已结束”。
        Situation all = new Situation(true, "ended", "open", NOW.plusDays(1), null, 5, 5, true, false);
        assertThat(DistributionAccess.entry(all, NOW)).isEqualTo(Status.ENDED);
        // 问卷暂停，同时投放还没开始：报“暂停”。
        Situation paused = new Situation(true, "paused", "open", NOW.plusDays(1), null, null, 0, false, false);
        assertThat(DistributionAccess.entry(paused, NOW)).isEqualTo(Status.PAUSED);
        // 投放暂停，同时已满：报“暂停”。
        Situation pausedFull = new Situation(true, "collecting", "paused", null, null, 1, 3, false, false);
        assertThat(DistributionAccess.entry(pausedFull, NOW)).isEqualTo(Status.PAUSED);
    }

    @Test
    void opensAtIsInclusive() {
        assertThat(DistributionAccess.entry(schedule(NOW.plusNanos(1_000_000), null), NOW)).isEqualTo(Status.NOT_STARTED);
        assertThat(DistributionAccess.entry(schedule(NOW, null), NOW)).isEqualTo(Status.OPEN);
        assertThat(DistributionAccess.entry(schedule(NOW.minusMinutes(1), null), NOW)).isEqualTo(Status.OPEN);
    }

    @Test
    void closesAtIsExclusive() {
        assertThat(DistributionAccess.entry(schedule(null, NOW.plusNanos(1_000_000)), NOW)).isEqualTo(Status.OPEN);
        assertThat(DistributionAccess.entry(schedule(null, NOW), NOW)).isEqualTo(Status.ENDED);
        assertThat(DistributionAccess.entry(schedule(null, NOW.minusDays(1)), NOW)).isEqualTo(Status.ENDED);
        assertThat(DistributionAccess.entry(schedule(NOW.minusDays(2), NOW.plusDays(2)), NOW)).isEqualTo(Status.OPEN);
    }

    @Test
    void capReachedExactlyAtTheLimit() {
        assertThat(DistributionAccess.entry(cap(10, 9), NOW)).isEqualTo(Status.OPEN);
        assertThat(DistributionAccess.entry(cap(10, 10), NOW)).isEqualTo(Status.FULL);
        assertThat(DistributionAccess.entry(cap(10, 12), NOW)).isEqualTo(Status.FULL);
        assertThat(DistributionAccess.entry(cap(null, 1_000), NOW)).isEqualTo(Status.OPEN);
    }

    @Test
    void timeIsCheckedBeforeCap() {
        Situation endedAndFull = new Situation(true, "collecting", "open", null, NOW.minusHours(1), 1, 1, false, false);
        assertThat(DistributionAccess.entry(endedAndFull, NOW)).isEqualTo(Status.ENDED);
        Situation notStartedAndFull = new Situation(true, "collecting", "open", NOW.plusHours(1), null, 1, 1, false, false);
        assertThat(DistributionAccess.entry(notStartedAndFull, NOW)).isEqualTo(Status.NOT_STARTED);
    }

    @Test
    void passwordIsAskedLast() {
        assertThat(DistributionAccess.entry(password(false), NOW)).isEqualTo(Status.PASSWORD_REQUIRED);
        assertThat(DistributionAccess.entry(password(true), NOW)).isEqualTo(Status.OPEN);
        // 已满时先告诉对方已满，不让人白输密码。
        Situation fullWithPassword = new Situation(true, "collecting", "open", null, null, 2, 2, true, false);
        assertThat(DistributionAccess.entry(fullWithPassword, NOW)).isEqualTo(Status.FULL);
        Situation notStartedWithPassword = new Situation(true, "collecting", "open", NOW.plusDays(1), null, null, 0, true, false);
        assertThat(DistributionAccess.entry(notStartedWithPassword, NOW)).isEqualTo(Status.NOT_STARTED);
    }

    @Test
    void continuingIgnoresCapAndPassword() {
        Situation fullWithPassword = new Situation(true, "collecting", "open", null, null, 2, 5, true, false);
        assertThat(DistributionAccess.continuing(fullWithPassword, NOW)).isEqualTo(Status.OPEN);
        assertThat(DistributionAccess.continuing(with("collecting", "paused"), NOW)).isEqualTo(Status.PAUSED);
        assertThat(DistributionAccess.continuing(with("paused", "open"), NOW)).isEqualTo(Status.PAUSED);
        assertThat(DistributionAccess.continuing(schedule(null, NOW), NOW)).isEqualTo(Status.ENDED);
        assertThat(DistributionAccess.continuing(schedule(NOW.plusMinutes(5), null), NOW)).isEqualTo(Status.NOT_STARTED);
    }

    @Test
    void submissionLooksOnlyAtTheDistribution() {
        // 问卷整体暂停或结束：已经开始的作答仍能提交。
        assertThat(DistributionAccess.submission(with("paused", "open"), NOW)).isEqualTo(Status.OPEN);
        assertThat(DistributionAccess.submission(with("ended", "open"), NOW)).isEqualTo(Status.OPEN);
        // 已满、要密码都不影响提交。
        Situation fullWithPassword = new Situation(true, "collecting", "open", null, null, 2, 5, true, false);
        assertThat(DistributionAccess.submission(fullWithPassword, NOW)).isEqualTo(Status.OPEN);
        // 投放暂停和问卷暂停一样：不收新作答，已经在填的人能提交。
        assertThat(DistributionAccess.submission(with("collecting", "paused"), NOW)).isEqualTo(Status.OPEN);
        // 投放关闭、过了截止时间则不能提交。
        assertThat(DistributionAccess.submission(with("collecting", "closed"), NOW)).isEqualTo(Status.ENDED);
        assertThat(DistributionAccess.submission(schedule(null, NOW), NOW)).isEqualTo(Status.ENDED);
        assertThat(DistributionAccess.submission(schedule(null, NOW.plusSeconds(1)), NOW)).isEqualTo(Status.OPEN);
        assertThat(DistributionAccess.submission(schedule(NOW.plusSeconds(1), null), NOW)).isEqualTo(Status.NOT_STARTED);
    }

    /** DST-12：名单链接先看上限，再看个人码，最后才要密码。 */
    @Test
    void inviteComesAfterQuotaAndBeforePassword() {
        Situation missing = new Situation(true, "collecting", "open", null, null, null, 0, true, false, DistributionAccess.Invite.MISSING);
        assertThat(DistributionAccess.entry(missing, NOW)).isEqualTo(Status.INVITE_REQUIRED);
        Situation used = new Situation(true, "collecting", "open", null, null, null, 0, true, false, DistributionAccess.Invite.USED);
        assertThat(DistributionAccess.entry(used, NOW)).isEqualTo(Status.INVITE_USED);
        Situation fullAndMissing = new Situation(true, "collecting", "open", null, null, 3, 3, false, false, DistributionAccess.Invite.MISSING);
        assertThat(DistributionAccess.entry(fullAndMissing, NOW)).isEqualTo(Status.FULL);
        Situation valid = new Situation(true, "collecting", "open", null, null, null, 0, true, false, DistributionAccess.Invite.VALID);
        assertThat(DistributionAccess.entry(valid, NOW)).isEqualTo(Status.PASSWORD_REQUIRED);
        Situation validNoPassword = new Situation(true, "collecting", "open", null, null, null, 0, false, false, DistributionAccess.Invite.VALID);
        assertThat(DistributionAccess.entry(validNoPassword, NOW)).isEqualTo(Status.OPEN);
        // 已经在填的人提交时不再看个人码。
        assertThat(DistributionAccess.submission(used, NOW)).isEqualTo(Status.OPEN);
        assertThat(Status.INVITE_REQUIRED.wire()).isEqualTo("invite_required");
        assertThat(Status.INVITE_USED.wire()).isEqualTo("invite_used");
    }

    @Test
    void wireNames() {
        assertThat(Status.NOT_PUBLISHED.wire()).isEqualTo("not_published");
        assertThat(Status.NOT_STARTED.wire()).isEqualTo("not_started");
        assertThat(Status.FULL.wire()).isEqualTo("full");
        assertThat(Status.PASSWORD_REQUIRED.wire()).isEqualTo("password_required");
        assertThat(Status.ENDED.wire()).isEqualTo("ended");
        assertThat(Status.PAUSED.wire()).isEqualTo("paused");
    }
}
