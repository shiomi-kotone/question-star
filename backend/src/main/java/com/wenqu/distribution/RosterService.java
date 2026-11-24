package com.wenqu.distribution;

import com.wenqu.common.BusinessException;
import com.wenqu.common.ExcelRows;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.importing.RosterImport;
import com.wenqu.core.runtime.InviteProgress;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.DistributionMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 名单和一人一码（DST-11、12），催答记录（DST-14）。只有名单链接（channel = roster）能导入名单。
 *
 * <p>不做服务器发信：催答由作者复制个人链接，或在自己的邮件程序里打开，这里只记“提醒过几次、上次什么时候”。
 * 匿名问卷的名单只记“填完没有”，规则在 {@link InviteProgress}。
 * <p>对应功能：ACC-05 填写者身份认证。
 */
@Service
public class RosterService {

    public static final String ROSTER = "roster";
    static final int MAX_INVITEES = 5000;
    /** 匿名问卷只把名单里至少这么多人共有的取值带进答卷（DST-11）。 */
    public static final int MIN_GROUP = 5;
    static final int MAX_TEXT = 400_000;
    private static final String CODE_ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";
    private static final int CODE_LENGTH = 10;
    private static final String COLUMNS = "id, distribution_id, label, contact, attributes, code, opened_at, started_at, finished_at, outcome,"
            + " reminders, last_reminded_at, revoked_at";

    private final JdbcTemplate jdbc;
    private final SurveyAccess access;
    private final DistributionMapper distributions;
    private final VersionMapper versions;
    private final JsonColumns json;
    private final SecureRandom random = new SecureRandom();

    public RosterService(JdbcTemplate jdbc, SurveyAccess access, DistributionMapper distributions, VersionMapper versions, JsonColumns json) {
        this.jdbc = jdbc;
        this.access = access;
        this.distributions = distributions;
        this.versions = versions;
        this.json = json;
    }

    /** 一个人在名单上的记录。 */
    public record Invitee(long id, long distributionId, String label, String contact, Map<String, Object> attributes, String code,
                          LocalDateTime openedAt, LocalDateTime startedAt, LocalDateTime finishedAt, String outcome, int reminders,
                          LocalDateTime lastRemindedAt, LocalDateTime revokedAt) {
        public InviteProgress.Status status() {
            return InviteProgress.status(revokedAt, openedAt, startedAt, finishedAt);
        }
    }

    public record InviteeView(long id, String label, String contact, Map<String, Object> attributes, String code, String status,
                              Instant openedAt, Instant startedAt, Instant finishedAt, String outcome, int reminders, Instant lastRemindedAt) {}

    public record Summary(int total, int pending, int opened, int started, int finished, int revoked) {}

    /**
     * anonymous：当前发布版本是匿名问卷，名单上的时间只到天、没有结局。
     * inviteFields：问卷声明的 invite 来源隐藏字段，名单里同名的列会带进答卷。
     */
    public record RosterView(long distributionId, String distributionCode, boolean anonymous, List<String> inviteFields, Summary summary,
                             List<InviteeView> invitees) {}

    /** skipped 是名单里已经有的名字，没有重复导入。 */
    public record ImportResult(int added, List<String> skipped, List<String> unusedColumns, RosterView roster) {}

    public RosterView list(Long distributionId) {
        Owned owned = owned(distributionId);
        return view(owned);
    }

    @Transactional
    public ImportResult importText(Long distributionId, String text) {
        if (text == null || text.isBlank() || text.length() > MAX_TEXT) {
            throw unprocessable("IMPORT_INVALID", "粘贴名单，第一行是表头");
        }
        return save(owned(distributionId), RosterImport.parseText(text));
    }

    @Transactional
    public ImportResult importExcel(Long distributionId, MultipartFile file) {
        Owned owned = owned(distributionId);
        ExcelRows.Sheet1 sheet = ExcelRows.read(file, RosterImport.MAX_ROWS + 2);
        return save(owned, RosterImport.fromRows(sheet.rows(), sheet.lines()));
    }

    private ImportResult save(Owned owned, RosterImport.Result parsed) {
        requireRoster(owned.row());
        if (!parsed.ok()) {
            List<Map<String, Object>> details = parsed.problems().stream()
                    .map(problem -> Map.<String, Object>of("line", problem.line(), "message", problem.message())).toList();
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "IMPORT_INVALID", "名单有 " + details.size() + " 处要改，没有导入", details);
        }
        // 锁住投放行，并发导入排队；锁到以后用加锁读取拿最新的名单，普通读取在可重复读下可能还是排队前的样子。
        jdbc.queryForObject("SELECT id FROM distribution WHERE id = ? FOR UPDATE", Long.class, owned.row().getId());
        Set<String> existing = new HashSet<>(jdbc.queryForList("SELECT label FROM invitee WHERE distribution_id = ? FOR SHARE", String.class,
                owned.row().getId()));
        List<RosterImport.Row> fresh = parsed.rows().stream().filter(row -> !existing.contains(row.label())).toList();
        List<String> skipped = new ArrayList<>(parsed.rows().stream().map(RosterImport.Row::label).filter(existing::contains).toList());
        if (existing.size() + fresh.size() > MAX_INVITEES) {
            throw unprocessable("ROSTER_TOO_LARGE", "一个名单链接最多 " + MAX_INVITEES + " 人，现在有 " + existing.size() + " 人");
        }
        int added = 0;
        for (RosterImport.Row row : fresh) {
            try {
                jdbc.update("INSERT INTO invitee (distribution_id, label, contact, attributes, code) VALUES (?, ?, ?, ?, ?)",
                        owned.row().getId(), row.label(), row.contact(), row.attributes().isEmpty() ? null : json.write(row.attributes()), unusedCode());
                added++;
            } catch (org.springframework.dao.DuplicateKeyException e) {
                // 数据库比较名字时不分大小写和全半角（utf8mb4_0900_ai_ci），StudentA 和 studenta 算同一个人，按已在名单里跳过。
                skipped.add(row.label());
            }
        }
        List<String> inviteFields = inviteFields(owned.version());
        List<String> unused = parsed.attributes().stream().filter(name -> !inviteFields.contains(name)).toList();
        return new ImportResult(added, skipped, unused, view(owned));
    }

    /** 记一次提醒。已经填完和停用的人跳过。 */
    @Transactional
    public RosterView remind(Long distributionId, List<Long> ids) {
        Owned owned = owned(distributionId);
        if (ids == null || ids.isEmpty() || ids.size() > MAX_INVITEES) {
            throw badRequest("要提醒的人不能为空");
        }
        for (Long id : ids) {
            jdbc.update("UPDATE invitee SET reminders = reminders + 1, last_reminded_at = NOW(3)"
                    + " WHERE id = ? AND distribution_id = ? AND finished_at IS NULL AND revoked_at IS NULL", id, owned.row().getId());
        }
        return view(owned);
    }

    /** 停用：个人链接立刻不能用。已经填完的人不用停用（停用了也仍算完成，只会让回复率的分母对不上）。再次调用 restore 恢复。 */
    @Transactional
    public InviteeView setRevoked(Long inviteeId, boolean revoked) {
        Invitee invitee = ownedInvitee(inviteeId);
        if (revoked && invitee.finishedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVITE_FINISHED", "这个人已经填完了，不用停用");
        }
        jdbc.update("UPDATE invitee SET revoked_at = " + (revoked ? "COALESCE(revoked_at, NOW(3))" : "NULL") + " WHERE id = ?", invitee.id());
        return view(find(inviteeId), anonymous(owned(invitee.distributionId()).version()));
    }

    /** 个人链接泄露时换一个码，旧链接立刻失效。已经填完的人不用换。 */
    @Transactional
    public InviteeView resetCode(Long inviteeId) {
        Invitee invitee = ownedInvitee(inviteeId);
        if (invitee.finishedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVITE_FINISHED", "这个人已经填完了，不用换链接");
        }
        jdbc.update("UPDATE invitee SET code = ? WHERE id = ?", unusedCode(), invitee.id());
        return view(find(inviteeId), anonymous(owned(invitee.distributionId()).version()));
    }

    /** 只能删除还没开始填的人；开始过的只能停用，免得答卷对不上名单。 */
    @Transactional
    public void delete(Long inviteeId) {
        Invitee invitee = ownedInvitee(inviteeId);
        Long linked = jdbc.queryForObject("SELECT COUNT(*) FROM response WHERE invitee_id = ?", Long.class, invitee.id());
        if (invitee.startedAt() != null || invitee.finishedAt() != null || (linked != null && linked > 0)) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVITE_IN_USE", "已经开始填写的人不能删除，可以停用");
        }
        jdbc.update("DELETE FROM invitee WHERE id = ?", invitee.id());
    }

    // ---- 填写端用 ----

    public Invitee byCode(long distributionId, String code) {
        if (code == null || code.length() != CODE_LENGTH) {
            return null;
        }
        List<Invitee> found = jdbc.query("SELECT " + COLUMNS + " FROM invitee WHERE code = ? AND distribution_id = ?", this::invitee,
                code, distributionId);
        return found.isEmpty() ? null : found.get(0);
    }

    public Invitee forUpdate(long id) {
        return jdbc.queryForObject("SELECT " + COLUMNS + " FROM invitee WHERE id = ? FOR UPDATE", this::invitee, id);
    }

    public void markOpened(Invitee invitee, boolean anonymous, LocalDateTime now) {
        if (invitee.openedAt() == null) {
            jdbc.update("UPDATE invitee SET opened_at = ? WHERE id = ? AND opened_at IS NULL", InviteProgress.stamp(anonymous, now), invitee.id());
        }
    }

    public void markStarted(Invitee invitee, boolean anonymous, LocalDateTime now) {
        LocalDateTime stamp = InviteProgress.stamp(anonymous, now);
        jdbc.update("UPDATE invitee SET opened_at = COALESCE(opened_at, ?), started_at = COALESCE(started_at, ?) WHERE id = ?", stamp, stamp, invitee.id());
    }

    /** outcome：submitted / declined / screened；匿名问卷不记。 */
    public void markFinished(long inviteeId, boolean anonymous, String outcome, LocalDateTime now) {
        LocalDateTime stamp = InviteProgress.stamp(anonymous, now);
        jdbc.update("UPDATE invitee SET opened_at = COALESCE(opened_at, ?), started_at = COALESCE(started_at, ?), finished_at = ?, outcome = ? WHERE id = ?",
                stamp, stamp, stamp, InviteProgress.outcome(anonymous, outcome), inviteeId);
    }

    /** 这个人还没交的作答（可能在另一台设备上开始的），换设备打开个人链接时接着填。 */
    public String openSession(long inviteeId) {
        List<String> tokens = jdbc.queryForList("SELECT client_token FROM response WHERE invitee_id = ? AND state = 'in_progress' AND is_test = FALSE"
                + " ORDER BY id DESC LIMIT 1", String.class, inviteeId);
        return tokens.isEmpty() ? null : tokens.get(0);
    }

    /**
     * 渠道分析（DST-16）：每个名单链接的人数和打开过的人数。不算停用的人，但已经填完的人一直算（填完后再停用也算），
     * 和回复率分子（完成的答卷）同一口径，回复率不会超过 100%。
     */
    public Map<Long, long[]> counts(Long surveyId) {
        Map<Long, long[]> counts = new LinkedHashMap<>();
        jdbc.query("SELECT i.distribution_id, COUNT(*) AS total, SUM(CASE WHEN i.opened_at IS NOT NULL THEN 1 ELSE 0 END) AS opened"
                        + " FROM invitee i JOIN distribution d ON d.id = i.distribution_id"
                        + " WHERE d.survey_id = ? AND (i.revoked_at IS NULL OR i.finished_at IS NOT NULL) GROUP BY i.distribution_id",
                rs -> {
                    counts.put(rs.getLong("distribution_id"), new long[] {rs.getLong("total"), rs.getLong("opened")});
                }, surveyId);
        return counts;
    }

    /**
     * 匿名问卷带进答卷的名单列（DST-11）：只留名单里至少 minGroup 人共有的取值（不算停用的人）。
     * 像学号这样一人一个的值留在名单上，不进答卷，免得凭它把答卷对回名单。
     */
    public Map<String, Object> sharedAttributes(Invitee invitee, int minGroup) {
        if (invitee.attributes().isEmpty()) {
            return Map.of();
        }
        Map<String, Map<Object, Integer>> counts = new HashMap<>();
        jdbc.query("SELECT attributes FROM invitee WHERE distribution_id = ? AND revoked_at IS NULL AND attributes IS NOT NULL", rs -> {
            json.map(rs.getString("attributes")).forEach((name, value) ->
                    counts.computeIfAbsent(name, key -> new HashMap<>()).merge(value, 1, Integer::sum));
        }, invitee.distributionId());
        Map<String, Object> kept = new LinkedHashMap<>();
        invitee.attributes().forEach((name, value) -> {
            if (counts.getOrDefault(name, Map.of()).getOrDefault(value, 0) >= minGroup) {
                kept.put(name, value);
            }
        });
        return kept;
    }

    public boolean anonymous(VersionRow version) {
        if (version == null) {
            return false;
        }
        Map<String, Object> definition = json.map(version.getDefinition());
        return definition.get("settings") instanceof Map<?, ?> settings && "anonymous".equals(settings.get("anonymity"));
    }

    /** 问卷声明的 invite 来源隐藏字段名。 */
    public List<String> inviteFields(VersionRow version) {
        List<String> names = new ArrayList<>();
        if (version != null && json.map(version.getDefinition()).get("hiddenFields") instanceof List<?> fields) {
            for (Object field : fields) {
                if (field instanceof Map<?, ?> map && "invite".equals(map.get("source")) && map.get("name") instanceof String name) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    // ---- 内部 ----

    private record Owned(DistributionRow row, SurveyRow survey, VersionRow version) {}

    private Owned owned(Long distributionId) {
        DistributionRow row = distributions.selectById(distributionId);
        if (row == null) {
            throw notFound();
        }
        SurveyRow survey;
        try {
            survey = access.active(row.getSurveyId());
        } catch (BusinessException e) {
            throw notFound();
        }
        VersionRow version = survey.getPublishedVersionId() == null ? null : versions.selectById(survey.getPublishedVersionId());
        return new Owned(row, survey, version);
    }

    private Invitee ownedInvitee(Long inviteeId) {
        Invitee invitee = find(inviteeId);
        if (invitee == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "INVITEE_NOT_FOUND", "名单里没有这个人");
        }
        owned(invitee.distributionId());
        return invitee;
    }

    private Invitee find(Long id) {
        List<Invitee> found = jdbc.query("SELECT " + COLUMNS + " FROM invitee WHERE id = ?", this::invitee, id);
        return found.isEmpty() ? null : found.get(0);
    }

    private static void requireRoster(DistributionRow row) {
        if (!ROSTER.equals(row.getChannel())) {
            throw new BusinessException(HttpStatus.CONFLICT, "NOT_ROSTER", "这是公开链接，只有名单链接能导入名单");
        }
    }

    private RosterView view(Owned owned) {
        boolean anonymous = anonymous(owned.version());
        List<Invitee> invitees = jdbc.query("SELECT " + COLUMNS + " FROM invitee WHERE distribution_id = ? ORDER BY id", this::invitee,
                owned.row().getId());
        int pending = 0;
        int opened = 0;
        int started = 0;
        int finished = 0;
        int revoked = 0;
        List<InviteeView> views = new ArrayList<>();
        for (Invitee invitee : invitees) {
            switch (invitee.status()) {
                case PENDING -> pending++;
                case OPENED -> opened++;
                case STARTED -> started++;
                case FINISHED -> finished++;
                case REVOKED -> revoked++;
            }
            views.add(view(invitee, anonymous));
        }
        return new RosterView(owned.row().getId(), owned.row().getCode(), anonymous, inviteFields(owned.version()),
                new Summary(invitees.size(), pending, opened, started, finished, revoked), views);
    }

    private InviteeView view(Invitee invitee, boolean anonymous) {
        return new InviteeView(invitee.id(), invitee.label(), invitee.contact(), invitee.attributes(), invitee.code(), invitee.status().wire(),
                JsonColumns.instant(invitee.openedAt()), JsonColumns.instant(invitee.startedAt()), JsonColumns.instant(invitee.finishedAt()),
                anonymous ? null : invitee.outcome(), invitee.reminders(), JsonColumns.instant(invitee.lastRemindedAt()));
    }

    private Invitee invitee(ResultSet rs, int index) throws SQLException {
        String attributes = rs.getString("attributes");
        Map<String, Object> parsed = attributes == null ? Map.of() : json.map(attributes);
        return new Invitee(rs.getLong("id"), rs.getLong("distribution_id"), rs.getString("label"), rs.getString("contact"), parsed, rs.getString("code"),
                time(rs.getTimestamp("opened_at")), time(rs.getTimestamp("started_at")), time(rs.getTimestamp("finished_at")), rs.getString("outcome"),
                rs.getInt("reminders"), time(rs.getTimestamp("last_reminded_at")), time(rs.getTimestamp("revoked_at")));
    }

    private static LocalDateTime time(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private String unusedCode() {
        String code;
        do {
            StringBuilder builder = new StringBuilder(CODE_LENGTH);
            for (int i = 0; i < CODE_LENGTH; i++) {
                builder.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            }
            code = builder.toString();
        } while (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM invitee WHERE code = ?)", Boolean.class, code)));
        return code;
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "DISTRIBUTION_NOT_FOUND", "找不到这个投放");
    }

    private static BusinessException badRequest(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message);
    }

    private static BusinessException unprocessable(String code, String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }
}
