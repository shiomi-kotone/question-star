package com.wenqu.survey;

import com.wenqu.common.BusinessException;
import com.wenqu.common.CurrentUser;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.purge.PurgePolicy;
import com.wenqu.core.purge.PurgePolicy.Counts;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 彻底删除（MGT-16）。规则在 {@link PurgePolicy}。
 *
 * <p>在一个事务里，先锁住问卷行（提交答卷要读这一行的外键，会排在删除后面），记下数量和回执码哈希，再按外键顺序删除：
 * 动态、答卷、配额、名单、投放、版本、问卷。模板和 AI 用量记录只断开关联。survey_event 平时只追加，这里是唯一删除它的地方。
 */
@Service
public class PurgeService {

    private static final int LIST_LIMIT = 50;

    private final JdbcTemplate jdbc;
    private final SurveyAccess access;
    private final CurrentUser user;
    private final JsonColumns json;

    public PurgeService(JdbcTemplate jdbc, SurveyAccess access, CurrentUser user, JsonColumns json) {
        this.jdbc = jdbc;
        this.access = access;
        this.user = user;
        this.json = json;
    }

    public record Preview(String title, Counts counts, List<String> deleted, List<String> kept, List<String> notes) {}

    public record PurgeRecord(long id, long surveyId, String title, Instant purgedAt, Counts counts, List<String> deleted, List<String> kept) {}

    public Preview preview(Long surveyId) {
        SurveyRow survey = trashed(access.ownedIncludingTrash(surveyId));
        Counts counts = counts(surveyId);
        return new Preview(survey.getTitle(), counts, PurgePolicy.deleted(counts), PurgePolicy.kept(counts), PurgePolicy.notes(counts));
    }

    @Transactional
    public PurgeRecord purge(Long surveyId, String confirmTitle) {
        SurveyRow survey = trashed(access.ownedForUpdate(surveyId));
        if (!PurgePolicy.confirmed(survey.getTitle(), confirmTitle)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PURGE_CONFIRM_MISMATCH", "输入的标题和问卷标题不一致");
        }
        Counts counts = counts(surveyId);
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO survey_purge (survey_id, owner_id, purged_by, title, counts) VALUES (?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, surveyId);
            statement.setLong(2, survey.getOwnerId());
            statement.setLong(3, user.id());
            statement.setString(4, survey.getTitle());
            statement.setString(5, json.write(counts));
            return statement;
        }, key);
        long purgeId = key.getKey().longValue();
        jdbc.update("INSERT INTO purged_receipt (receipt_hash, purge_id) SELECT DISTINCT receipt_hash, ? FROM response WHERE survey_id = ? AND receipt_hash IS NOT NULL",
                purgeId, surveyId);
        jdbc.update("UPDATE survey_template SET source_survey_id = NULL, source_version = NULL WHERE source_survey_id = ?", surveyId);
        jdbc.update("UPDATE ai_call SET survey_id = NULL WHERE survey_id = ?", surveyId);
        jdbc.update("DELETE FROM survey_event WHERE survey_id = ?", surveyId);
        // 开放题编码（RSP-07）挂在答卷上，先删
        jdbc.update("DELETE FROM text_coding WHERE response_id IN (SELECT id FROM response WHERE survey_id = ?)", surveyId);
        jdbc.update("DELETE FROM text_coding_state WHERE response_id IN (SELECT id FROM response WHERE survey_id = ?)", surveyId);
        jdbc.update("DELETE FROM text_code WHERE survey_id = ?", surveyId);
        jdbc.update("DELETE FROM report_share WHERE survey_id = ?", surveyId);
        jdbc.update("DELETE FROM quota_member WHERE quota_id IN (SELECT id FROM survey_quota WHERE survey_id = ?)", surveyId);
        jdbc.update("DELETE FROM response WHERE survey_id = ?", surveyId);
        jdbc.update("DELETE FROM survey_quota WHERE survey_id = ?", surveyId);
        jdbc.update("DELETE FROM invitee WHERE distribution_id IN (SELECT id FROM distribution WHERE survey_id = ?)", surveyId);
        jdbc.update("DELETE FROM distribution WHERE survey_id = ?", surveyId);
        jdbc.update("UPDATE survey SET draft_version_id = NULL, published_version_id = NULL WHERE id = ?", surveyId);
        jdbc.update("DELETE FROM survey_version WHERE survey_id = ?", surveyId);
        jdbc.update("DELETE FROM survey WHERE id = ?", surveyId);
        return record(purgeId);
    }

    /** 自己的删除记录，新的在前。 */
    public List<PurgeRecord> list() {
        return jdbc.query("SELECT id, survey_id, title, counts, created_at FROM survey_purge WHERE owner_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                (rs, row) -> record(rs.getLong("id"), rs.getLong("survey_id"), rs.getString("title"), rs.getString("counts"), rs.getTimestamp("created_at")),
                user.id(), LIST_LIMIT);
    }

    /** 回执码对应的问卷被彻底删除时，返回给填写者看的说明（FIL-14）。 */
    public Optional<String> noticeForReceipt(String receiptHash) {
        List<String> notices = jdbc.query("""
                        SELECT p.title, p.created_at FROM purged_receipt r JOIN survey_purge p ON p.id = r.purge_id
                        WHERE r.receipt_hash = ? ORDER BY p.id DESC LIMIT 1""",
                (rs, row) -> PurgePolicy.participantNotice(rs.getString("title"), rs.getTimestamp("created_at").toLocalDateTime().toLocalDate().toString()),
                receiptHash);
        return notices.stream().findFirst();
    }

    private PurgeRecord record(long purgeId) {
        return jdbc.queryForObject("SELECT id, survey_id, title, counts, created_at FROM survey_purge WHERE id = ?",
                (rs, row) -> record(rs.getLong("id"), rs.getLong("survey_id"), rs.getString("title"), rs.getString("counts"), rs.getTimestamp("created_at")),
                purgeId);
    }

    private PurgeRecord record(long id, long surveyId, String title, String countsJson, Timestamp createdAt) {
        // 投放模块（DST-10～12）之前的删除记录没有名单和配额两项，按 0 补上再读，否则 Jackson 不接受缺少的基本类型。
        Map<String, Object> raw = new java.util.LinkedHashMap<>(json.map(countsJson));
        raw.putIfAbsent("invitees", 0);
        raw.putIfAbsent("quotas", 0);
        Counts counts = json.readValue(json.write(raw), Counts.class);
        return new PurgeRecord(id, surveyId, title, JsonColumns.instant(createdAt.toLocalDateTime()), counts, PurgePolicy.deleted(counts),
                PurgePolicy.kept(counts));
    }

    private static SurveyRow trashed(SurveyRow survey) {
        if (survey.getDeletedAt() == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "PURGE_NOT_IN_TRASH", "只能彻底删除回收站里的问卷，请先移入回收站");
        }
        return survey;
    }

    private Counts counts(Long surveyId) {
        int versions = count("SELECT COUNT(*) FROM survey_version WHERE survey_id = ? AND is_draft = FALSE", surveyId);
        int responses = 0;
        int valid = 0;
        int invalid = 0;
        int withdrawn = 0;
        int unfinished = 0;
        int tests = 0;
        for (Map<String, Object> group : jdbc.queryForList(
                "SELECT state, is_test, COUNT(*) AS n FROM response WHERE survey_id = ? GROUP BY state, is_test", surveyId)) {
            int n = ((Number) group.get("n")).intValue();
            if (Boolean.TRUE.equals(group.get("is_test")) || Integer.valueOf(1).equals(group.get("is_test"))) {
                tests += n;
                continue;
            }
            responses += n;
            switch (String.valueOf(group.get("state"))) {
                case "submitted", "flagged" -> valid += n;
                case "invalid" -> invalid += n;
                case "withdrawn" -> withdrawn += n;
                default -> unfinished += n;
            }
        }
        int receipts = count("SELECT COUNT(DISTINCT receipt_hash) FROM response WHERE survey_id = ? AND receipt_hash IS NOT NULL", surveyId);
        int distributions = count("SELECT COUNT(*) FROM distribution WHERE survey_id = ?", surveyId);
        int events = count("SELECT COUNT(*) FROM survey_event WHERE survey_id = ?", surveyId);
        int templates = count("SELECT COUNT(*) FROM survey_template WHERE source_survey_id = ?", surveyId);
        int aiCalls = count("SELECT COUNT(*) FROM ai_call WHERE survey_id = ?", surveyId);
        int invitees = count("SELECT COUNT(*) FROM invitee i JOIN distribution d ON d.id = i.distribution_id WHERE d.survey_id = ?", surveyId);
        int quotas = count("SELECT COUNT(*) FROM survey_quota WHERE survey_id = ?", surveyId);
        return new Counts(versions, responses, valid, invalid, withdrawn, unfinished, tests, receipts, distributions, events, templates, aiCalls,
                invitees, quotas);
    }

    private int count(String sql, Long surveyId) {
        Integer value = jdbc.queryForObject(sql, Integer.class, surveyId);
        return value == null ? 0 : value;
    }
}
