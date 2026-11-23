package com.wenqu.share;

import com.wenqu.analysis.ReportService;
import com.wenqu.auth.Principal;
import com.wenqu.common.BusinessException;
import com.wenqu.common.CurrentUser;
import com.wenqu.survey.SurveyAccess;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * 只读分享链接（RPT-05）：研究报告分享给不登录的人看。
 *
 * <pre>
 * 内容   和研究报告页相同的统计结果（分题统计、计划分析、结论体检、编码频数），不含原始答卷，也不含 AI 解读
 * 令牌   32 字节随机数，数据库只存 SHA-256；链接只在创建时显示一次，丢了就撤销再建
 * 失效   撤销、问卷移入回收站或彻底删除后，链接打不开（统一返回“链接不存在或已失效”，不透露原因）
 * 读取   验证令牌后，以问卷所有者的身份只读这一份报告（只在这个请求里），不能做任何修改
 * </pre>
 */
@Service
public class ShareService {

    private static final SecureRandom RANDOM = new SecureRandom();
    /** 一份问卷最多同时有效的分享链接数。 */
    public static final int MAX_ACTIVE = 10;

    private final JdbcTemplate jdbc;
    private final SurveyAccess access;
    private final CurrentUser user;
    private final ReportService reports;

    public ShareService(JdbcTemplate jdbc, SurveyAccess access, CurrentUser user, ReportService reports) {
        this.jdbc = jdbc;
        this.access = access;
        this.user = user;
        this.reports = reports;
    }

    /** token 只在创建时返回。 */
    public record Created(long id, String token, boolean excludeFlagged, Instant createdAt) {}

    public record Share(long id, boolean excludeFlagged, Instant createdAt, Instant revokedAt, Instant lastViewedAt, int views) {}

    @Transactional
    public Created create(Long surveyId, boolean excludeFlagged) {
        access.active(surveyId);
        Integer active = jdbc.queryForObject("SELECT COUNT(*) FROM report_share WHERE survey_id = ? AND revoked_at IS NULL", Integer.class, surveyId);
        if (active != null && active >= MAX_ACTIVE) {
            throw new BusinessException(HttpStatus.CONFLICT, "SHARE_LIMIT", "一份问卷最多同时有 " + MAX_ACTIVE + " 个有效的分享链接，先撤销不用的");
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("INSERT INTO report_share (survey_id, token_hash, exclude_flagged, created_by) VALUES (?, ?, ?, ?)",
                surveyId, hash(token), excludeFlagged, user.id());
        return jdbc.queryForObject("SELECT id, created_at FROM report_share WHERE token_hash = ?",
                (rs, n) -> new Created(rs.getLong("id"), token, excludeFlagged, rs.getTimestamp("created_at").toInstant()), hash(token));
    }

    public List<Share> list(Long surveyId) {
        access.active(surveyId);
        return jdbc.query("SELECT id, exclude_flagged, created_at, revoked_at, last_viewed_at, views FROM report_share WHERE survey_id = ? ORDER BY id DESC",
                (rs, n) -> new Share(rs.getLong("id"), rs.getBoolean("exclude_flagged"), instant(rs.getTimestamp("created_at")),
                        instant(rs.getTimestamp("revoked_at")), instant(rs.getTimestamp("last_viewed_at")), rs.getInt("views")), surveyId);
    }

    @Transactional
    public void revoke(Long surveyId, long shareId) {
        access.active(surveyId);
        int updated = jdbc.update("UPDATE report_share SET revoked_at = NOW(3) WHERE id = ? AND survey_id = ? AND revoked_at IS NULL", shareId, surveyId);
        if (updated == 0) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "SHARE_NOT_FOUND", "找不到这个分享链接，或者已经撤销了");
        }
    }

    /** 公开读取：令牌对应的报告。 */
    @Transactional
    public Map<String, Object> view(String token) {
        List<Map<String, Object>> rows = token == null || token.isBlank() || token.length() > 100 ? List.of() : jdbc.queryForList("""
                SELECT r.id, r.survey_id, r.exclude_flagged, s.owner_id FROM report_share r JOIN survey s ON s.id = r.survey_id
                WHERE r.token_hash = ? AND r.revoked_at IS NULL AND s.deleted_at IS NULL""", hash(token));
        if (rows.isEmpty()) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "SHARE_NOT_FOUND", "链接不存在或已失效");
        }
        Map<String, Object> row = rows.get(0);
        jdbc.update("UPDATE report_share SET views = views + 1, last_viewed_at = NOW(3) WHERE id = ?", row.get("id"));
        RequestAttributes attributes = RequestContextHolder.currentRequestAttributes();
        // 只在这个请求里以所有者身份只读报告；接口本身不经过登录拦截器，所以没有别的身份会被覆盖
        attributes.setAttribute(Principal.ATTRIBUTE, new Principal(((Number) row.get("owner_id")).longValue(), "share", "只读分享", "viewer"),
                RequestAttributes.SCOPE_REQUEST);
        try {
            Map<String, Object> report = new LinkedHashMap<>(reports.report(((Number) row.get("survey_id")).longValue(), null, null,
                    Boolean.TRUE.equals(row.get("exclude_flagged"))));
            report.remove("plannedRequests");
            report.put("shared", true);
            return report;
        } finally {
            attributes.removeAttribute(Principal.ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        }
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
