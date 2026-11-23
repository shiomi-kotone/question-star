package com.wenqu.core.runtime;

import com.wenqu.core.survey.SurveyLifecycle;
import java.time.LocalDateTime;

/**
 * 投放的访问规则（DST-04～07）：一个填写链接此刻能不能用。
 *
 * <p>判断顺序：先看问卷本身（没发布、已结束、暂停），再看投放（暂停、还没开始、已截止、已满），
 * 然后是名单链接的个人码（DST-12），最后才要密码。
 * 密码放在最后，免得填写者输完密码才发现已经截止。
 *
 * <p>三种场合：
 * <ul>
 *   <li>{@link #entry}：打开链接、开始新的作答。全部规则都检查。</li>
 *   <li>{@link #continuing}：凭回执码换设备续答。只检查“收集是否还在进行”
 *       （问卷状态、投放暂停、起止时间），不检查回收上限和密码：开始作答时已经检查过，已经在填的人不能白填。</li>
 *   <li>{@link #submission}：提交已经开始的作答。只看投放是否关闭和起止时间；暂停（问卷或投放）、上限和密码都不拦已经在填的人。</li>
 * </ul>
 *
 * <p>时间都是数据库里的本地时间，“现在”由调用方传入，应取数据库的 NOW()，和起止时间用同一个时钟。
 * 开始时间是闭区间（正好到点就能填），截止时间是开区间（正好到点就截止）。
 */
public final class DistributionAccess {

    private DistributionAccess() {}

    public enum Status {
        OPEN("open"),
        NOT_PUBLISHED("not_published"),
        /** 问卷结束或归档、投放关闭、过了截止时间。 */
        ENDED("ended"),
        /** 问卷暂停或投放暂停。 */
        PAUSED("paused"),
        NOT_STARTED("not_started"),
        FULL("full"),
        /** 名单链接（DST-12）：没带个人码、个人码不对或已停用。 */
        INVITE_REQUIRED("invite_required"),
        /** 名单链接：这个个人码已经填完了，一人一次。 */
        INVITE_USED("invite_used"),
        PASSWORD_REQUIRED("password_required");

        private final String wire;

        Status(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    /**
     * @param published         问卷有发布版本
     * @param surveyState       问卷状态，见 {@link SurveyLifecycle.State}
     * @param distributionState open / paused / closed
     * @param maxResponses      回收上限，null 表示不限
     * @param collected         这个投放已收到的答卷数（已提交和可疑）
     * @param hasPassword       投放设了密码
     * @param passGranted       请求带着有效的通行令牌
     * @param invite            名单链接的个人码情况，公开链接是 NOT_REQUIRED
     */
    public record Situation(boolean published, String surveyState, String distributionState,
                            LocalDateTime opensAt, LocalDateTime closesAt, Integer maxResponses, long collected,
                            boolean hasPassword, boolean passGranted, Invite invite) {

        public Situation(boolean published, String surveyState, String distributionState, LocalDateTime opensAt, LocalDateTime closesAt,
                         Integer maxResponses, long collected, boolean hasPassword, boolean passGranted) {
            this(published, surveyState, distributionState, opensAt, closesAt, maxResponses, collected, hasPassword, passGranted, Invite.NOT_REQUIRED);
        }
    }

    /** 名单链接（DST-12）的个人码。 */
    public enum Invite {
        /** 公开链接，不看个人码。 */
        NOT_REQUIRED,
        /** 在名单里，还没填完。 */
        VALID,
        /** 没带、不认识或已停用。 */
        MISSING,
        /** 已经填完（提交、不同意参与或配额已满都算）。 */
        USED
    }

    /** 打开链接和开始新的作答。 */
    public static Status entry(Situation s, LocalDateTime now) {
        Status collecting = continuing(s, now);
        if (collecting != Status.OPEN) {
            return collecting;
        }
        if (s.maxResponses() != null && s.collected() >= s.maxResponses()) {
            return Status.FULL;
        }
        if (s.invite() == Invite.MISSING) {
            return Status.INVITE_REQUIRED;
        }
        if (s.invite() == Invite.USED) {
            return Status.INVITE_USED;
        }
        if (s.hasPassword() && !s.passGranted()) {
            return Status.PASSWORD_REQUIRED;
        }
        return Status.OPEN;
    }

    /** 已经在填的人：提交、换设备续答。 */
    public static Status continuing(Situation s, LocalDateTime now) {
        Status survey = surveyLevel(s.published(), s.surveyState(), s.distributionState());
        if (survey != Status.OPEN) {
            return survey;
        }
        if (s.opensAt() != null && now.isBefore(s.opensAt())) {
            return Status.NOT_STARTED;
        }
        if (s.closesAt() != null && !now.isBefore(s.closesAt())) {
            return Status.ENDED;
        }
        return Status.OPEN;
    }

    /**
     * 提交已经开始的作答：只看这个投放有没有关闭和起止时间。
     * “暂停”的意思是不再接受新的作答，已经在填的人可以填完：问卷整体暂停时这样
     * （SurveyFlowIntegrationTest.pausedSurveyKeepsStartedSessions），投放暂停也一样。
     * 投放关闭或过了截止时间才拒绝提交，截止时间是硬期限。
     */
    public static Status submission(Situation s, LocalDateTime now) {
        if ("closed".equals(s.distributionState())) {
            return Status.ENDED;
        }
        if (s.opensAt() != null && now.isBefore(s.opensAt())) {
            return Status.NOT_STARTED;
        }
        if (s.closesAt() != null && !now.isBefore(s.closesAt())) {
            return Status.ENDED;
        }
        return Status.OPEN;
    }

    /** 只看问卷状态和投放的开关，不看时间、上限和密码。 */
    public static Status surveyLevel(boolean published, String surveyState, String distributionState) {
        if (!published) {
            return Status.NOT_PUBLISHED;
        }
        if ("closed".equals(distributionState) || "ended".equals(surveyState) || "archived".equals(surveyState)) {
            return Status.ENDED;
        }
        boolean accepting = SurveyLifecycle.acceptsResponses(SurveyLifecycle.State.of(surveyState));
        return accepting && "open".equals(distributionState) ? Status.OPEN : Status.PAUSED;
    }
}
