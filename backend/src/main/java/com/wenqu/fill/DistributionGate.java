package com.wenqu.fill;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.core.runtime.DistributionAccess;
import com.wenqu.core.runtime.DistributionAccess.Situation;
import com.wenqu.core.runtime.DistributionAccess.Status;
import com.wenqu.core.runtime.PassToken;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 把投放的访问规则（core.runtime.DistributionAccess）接到数据库上：现在时刻取数据库的 NOW()，
 * 和起止时间、水流图、概览用同一个时钟；已回收数按这个投放的已提交和可疑答卷算，不含测试答卷。
 *
 * <p>访问密码通过后发通行令牌（DST-07）。签名密钥启动时随机生成，只在内存里，重启后需要重新输入密码。
 */
@Component
public class DistributionGate {

    private static final List<String> COLLECTED = List.of("submitted", "flagged");

    private final ResponseMapper responses;
    private final JdbcTemplate jdbc;
    private final PassToken tokens;
    private final Duration passTtl;

    public DistributionGate(ResponseMapper responses, JdbcTemplate jdbc, @Value("${wenqu.public.pass-ttl:2h}") Duration passTtl) {
        this.responses = responses;
        this.jdbc = jdbc;
        this.passTtl = passTtl;
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        this.tokens = new PassToken(key);
    }

    public LocalDateTime now() {
        return jdbc.queryForObject("SELECT NOW(3)", LocalDateTime.class);
    }

    public long collected(Long distributionId) {
        return responses.selectCount(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getDistributionId, distributionId)
                .eq(ResponseRow::getIsTest, false)
                .in(ResponseRow::getState, COLLECTED));
    }

    /** 打开链接、开始新的作答：全部规则。 */
    public Status entry(DistributionRow distribution, SurveyRow survey, String passToken) {
        return entry(distribution, survey, passToken, DistributionAccess.Invite.NOT_REQUIRED);
    }

    /** invite：名单链接的个人码情况（DST-12），公开链接传 NOT_REQUIRED。 */
    public Status entry(DistributionRow distribution, SurveyRow survey, String passToken, DistributionAccess.Invite invite) {
        LocalDateTime now = now();
        // 没设上限时不必数答卷。
        long collected = distribution.getMaxResponses() == null ? 0 : collected(distribution.getId());
        Situation s = situation(distribution, survey, collected, passGranted(distribution, passToken));
        return DistributionAccess.entry(new Situation(s.published(), s.surveyState(), s.distributionState(), s.opensAt(), s.closesAt(),
                s.maxResponses(), s.collected(), s.hasPassword(), s.passGranted(), invite), now);
    }

    /** 凭回执码换设备续答：只看收集是否还在进行，不看上限和密码。 */
    public Status continuing(DistributionRow distribution, SurveyRow survey) {
        return DistributionAccess.continuing(situation(distribution, survey, 0, true), now());
    }

    /** 提交已经开始的作答：只看投放的开关和起止时间。 */
    public Status submission(DistributionRow distribution, SurveyRow survey) {
        return DistributionAccess.submission(situation(distribution, survey, 0, true), now());
    }

    private static Situation situation(DistributionRow d, SurveyRow s, long collected, boolean passGranted) {
        return new Situation(s.getPublishedVersionId() != null, s.getState(), d.getState(), d.getOpensAt(), d.getClosesAt(),
                d.getMaxResponses(), collected, d.getPasswordHash() != null, passGranted);
    }

    public Pass issuePass(DistributionRow distribution) {
        Instant expiresAt = Instant.now().plus(passTtl);
        return new Pass(tokens.issue(scope(distribution), expiresAt), expiresAt);
    }

    public boolean passGranted(DistributionRow distribution, String token) {
        return distribution.getPasswordHash() == null || tokens.valid(token, scope(distribution), Instant.now());
    }

    /** 令牌绑定链接和当前密码：改密码或清除密码后，旧令牌自动失效。 */
    private static String scope(DistributionRow distribution) {
        return distribution.getCode() + "\n" + distribution.getPasswordHash();
    }

    public record Pass(String token, Instant expiresAt) {}
}
