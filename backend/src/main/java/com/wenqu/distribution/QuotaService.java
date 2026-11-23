package com.wenqu.distribution;

import com.wenqu.common.BusinessException;
import com.wenqu.common.CurrentUser;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.expr.ExprSyntaxException;
import com.wenqu.core.runtime.QuotaCheck;
import com.wenqu.core.runtime.ResponseScope;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 配额（DST-10）：按条件控制各类人群的数量，属于问卷，所有投放链接共用。判断规则在 {@link QuotaCheck}。
 *
 * <p>落进配额的答卷记在 quota_member，提交时写入；新建配额、改条件时按现有答卷重新算一遍，
 * 所以中途加的配额会把已经收到的答卷算进去。计数时连上答卷状态，撤回、作废的自动不算。
 *
 * <p>筛掉过人的配额只能停用，不能删除：删掉后这些人会被算成中途离开。
 */
@Service
public class QuotaService {

    static final int MAX_QUOTAS = 20;
    static final int NAME_LIMIT = 100;
    static final int CONDITION_LIMIT = 1000;
    static final int LIMIT_MAX = 1_000_000;
    private static final String COUNTED = "r.state IN ('submitted', 'flagged') AND r.is_test = FALSE";
    /** 重算成员时也算作废的答卷：作废可以恢复，恢复后要直接计入；计数时仍按 COUNTED 过滤。 */
    private static final String MEMBERS = "r.state IN ('submitted', 'flagged', 'invalid') AND r.is_test = FALSE";

    private final JdbcTemplate jdbc;
    private final SurveyAccess access;
    private final VersionMapper versions;
    private final JsonColumns json;
    private final CurrentUser user;

    public QuotaService(JdbcTemplate jdbc, SurveyAccess access, VersionMapper versions, JsonColumns json, CurrentUser user) {
        this.jdbc = jdbc;
        this.access = access;
        this.versions = versions;
        this.json = json;
        this.user = user;
    }

    /**
     * status：open 还能收、full 已满（启用时会拦人）、inactive 已停用。
     * filled 是落进配额的已提交和可疑答卷，screened 是因这个配额结束作答的人数。
     */
    public record QuotaView(long id, String name, String condition, int limit, boolean active, long filled, long screened, String status,
                            List<String> variables, Instant createdAt) {}

    public List<QuotaView> list(Long surveyId) {
        access.active(surveyId);
        return views(surveyId, null);
    }

    @Transactional
    public QuotaView create(Long surveyId, String name, String condition, Object limit) {
        SurveyRow survey = access.activeForUpdate(surveyId);
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM survey_quota WHERE survey_id = ?", Integer.class, surveyId);
        if (existing != null && existing >= MAX_QUOTAS) {
            throw unprocessable("QUOTA_TOO_MANY", "一份问卷最多 " + MAX_QUOTAS + " 个配额");
        }
        String cleanName = cleanName(name);
        String cleanCondition = checkedCondition(survey, condition);
        int cleanLimit = limit(limit);
        jdbc.update("INSERT INTO survey_quota (survey_id, name, condition_text, quota_limit, created_by) VALUES (?, ?, ?, ?, ?)",
                surveyId, cleanName, cleanCondition, cleanLimit, user.id());
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        recount(surveyId, id, cleanCondition);
        return views(surveyId, id).get(0);
    }

    /** 只改出现的字段：name、condition、limit、active。改了条件会重新计数。 */
    @Transactional
    public QuotaView update(Long quotaId, Map<String, Object> patch) {
        Map<String, Object> row = owned(quotaId);
        long surveyId = ((Number) row.get("survey_id")).longValue();
        SurveyRow survey = access.activeForUpdate(surveyId);
        for (String key : patch.keySet()) {
            if (!Set.of("name", "condition", "limit", "active").contains(key)) {
                throw badRequest("不认识的字段：" + key);
            }
        }
        if (patch.containsKey("name")) {
            jdbc.update("UPDATE survey_quota SET name = ? WHERE id = ?", cleanName(patch.get("name") instanceof String text ? text : null), quotaId);
        }
        if (patch.containsKey("limit")) {
            jdbc.update("UPDATE survey_quota SET quota_limit = ? WHERE id = ?", limit(patch.get("limit")), quotaId);
        }
        if (patch.containsKey("active")) {
            if (!(patch.get("active") instanceof Boolean active)) {
                throw badRequest("active 只能是 true 或 false");
            }
            jdbc.update("UPDATE survey_quota SET active = ? WHERE id = ?", active, quotaId);
        }
        if (patch.containsKey("condition")) {
            String condition = checkedCondition(survey, patch.get("condition") instanceof String text ? text : null);
            if (!condition.equals(row.get("condition_text"))) {
                jdbc.update("UPDATE survey_quota SET condition_text = ? WHERE id = ?", condition, quotaId);
                recount(surveyId, quotaId, condition);
                revokeAdmissions(surveyId, quotaId);
            }
        }
        return views(surveyId, quotaId).get(0);
    }

    @Transactional
    public void delete(Long quotaId) {
        Map<String, Object> row = owned(quotaId);
        access.activeForUpdate(((Number) row.get("survey_id")).longValue());
        Long screened = jdbc.queryForObject("SELECT COUNT(*) FROM response WHERE screened_by = ?", Long.class, quotaId);
        if (screened != null && screened > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "QUOTA_IN_USE",
                    "这个配额已经筛掉过 " + screened + " 人，只能停用。删掉后这些人会被算成中途离开");
        }
        jdbc.update("DELETE FROM survey_quota WHERE id = ?", quotaId);
    }

    /** 填写端用的配额，带着现在的计数。 */
    public List<QuotaCheck.Quota> forFilling(Long surveyId) {
        List<QuotaCheck.Quota> quotas = new ArrayList<>();
        jdbc.query("SELECT q.id, q.name, q.condition_text, q.quota_limit, q.active, (SELECT COUNT(*) FROM quota_member m JOIN response r ON r.id = m.response_id"
                        + " WHERE m.quota_id = q.id AND " + COUNTED + ") AS filled FROM survey_quota q WHERE q.survey_id = ? ORDER BY q.id",
                rs -> {
                    quotas.add(new QuotaCheck.Quota(rs.getLong("id"), rs.getString("name"), QuotaCheck.parse(rs.getString("condition_text")),
                            rs.getInt("quota_limit"), rs.getBoolean("active"), rs.getLong("filled")));
                }, surveyId);
        return quotas;
    }

    /**
     * 填写端什么时候来问（DST-10）：页上有这些题时翻页前问一次。条件里用了计算变量时每页都问（不知道它依赖哪些题）；
     * 只用隐藏字段的条件在开始作答时就判断了。没有启用的配额时返回 null。
     */
    public record Checkpoint(List<String> codes, boolean everyPage) {}

    @SuppressWarnings("unchecked")
    public Checkpoint checkpoint(Long surveyId, Map<String, Object> compiled) {
        Map<String, Map<String, Object>> symbols = (Map<String, Map<String, Object>>) compiled.getOrDefault("symbols", Map.of());
        Set<String> codes = new LinkedHashSet<>();
        boolean everyPage = false;
        boolean any = false;
        for (QuotaCheck.Quota quota : forFilling(surveyId)) {
            if (!quota.active()) {
                continue;
            }
            any = true;
            for (String name : QuotaCheck.variables(quota.tree())) {
                Map<String, Object> symbol = symbols.get(name);
                String kind = symbol == null ? null : String.valueOf(symbol.get("kind"));
                if ("question".equals(kind)) {
                    codes.add(name);
                } else if ("variable".equals(kind) || "set".equals(kind)) {
                    everyPage = true;
                }
            }
        }
        return any ? new Checkpoint(List.copyOf(codes), everyPage) : null;
    }

    /** 提交成功的答卷落进了哪些配额。 */
    public void addMembers(long responseId, List<Long> quotaIds) {
        for (Long quotaId : quotaIds) {
            jdbc.update("INSERT IGNORE INTO quota_member (quota_id, response_id) VALUES (?, ?)", quotaId, responseId);
        }
    }

    /**
     * 改了条件：作答中的人按旧条件拿到的放行资格作废，按新条件重新判断（DST-10）。
     * 否则改成另一类人以后，旧放行会让这类人在满额后照样交上来。
     */
    private void revokeAdmissions(long surveyId, long quotaId) {
        List<Object[]> updates = new ArrayList<>();
        jdbc.query("SELECT id, quota_admitted FROM response WHERE survey_id = ? AND state = 'in_progress' AND quota_admitted IS NOT NULL"
                + " AND JSON_CONTAINS(quota_admitted, CAST(? AS JSON))", rs -> {
            List<Object> kept = json.list(rs.getString("quota_admitted")).stream()
                    .filter(id -> ((Number) id).longValue() != quotaId).toList();
            updates.add(new Object[] {kept.isEmpty() ? null : json.write(kept), rs.getLong("id")});
        }, surveyId, String.valueOf(quotaId));
        if (!updates.isEmpty()) {
            jdbc.batchUpdate("UPDATE response SET quota_admitted = ? WHERE id = ?", updates);
        }
    }

    /** 按条件把这份问卷的全部已收答卷（包括作废的，见 MEMBERS）重新算一遍，各用自己版本的编译产物取值。 */
    private void recount(long surveyId, long quotaId, String condition) {
        Map<String, Object> tree = QuotaCheck.parse(condition);
        jdbc.update("DELETE FROM quota_member WHERE quota_id = ?", quotaId);
        Map<Long, Map<String, Object>> compiledByVersion = new HashMap<>();
        List<Object[]> members = new ArrayList<>();
        jdbc.query("SELECT r.id, r.version_id, r.answers, r.computed, r.hidden_fields FROM response r WHERE r.survey_id = ? AND " + MEMBERS, rs -> {
            long versionId = rs.getLong("version_id");
            Map<String, Object> compiled = compiledByVersion.computeIfAbsent(versionId, id -> json.map(versions.selectById(id).getCompiled()));
            Map<String, Object> scope = ResponseScope.of(compiled, json.map(rs.getString("answers")), json.map(rs.getString("computed")),
                    json.map(rs.getString("hidden_fields")));
            if (QuotaCheck.matches(tree, scope)) {
                members.add(new Object[] {quotaId, rs.getLong("id")});
            }
        }, surveyId);
        if (!members.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO quota_member (quota_id, response_id) VALUES (?, ?)", members);
        }
    }

    /**
     * 条件要能解析，用到的变量要在当前发布版本里（题目、计算变量或隐藏字段）。
     * 写错变量名的配额永远不会落进人，等于没设，所以直接拒绝。
     */
    @SuppressWarnings("unchecked")
    private String checkedCondition(SurveyRow survey, String condition) {
        String text = condition == null ? "" : condition.strip();
        if (text.isEmpty()) {
            throw unprocessable("QUOTA_CONDITION_INVALID", "请填写条件，例如 {性别} = \"女\"");
        }
        if (text.length() > CONDITION_LIMIT) {
            throw unprocessable("QUOTA_CONDITION_INVALID", "条件不能超过 " + CONDITION_LIMIT + " 个字");
        }
        if (survey.getPublishedVersionId() == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_NOT_PUBLISHED", "问卷发布后才能设置配额");
        }
        Map<String, Object> tree;
        com.wenqu.core.expr.Expr expression;
        try {
            expression = com.wenqu.core.expr.ExprParser.parse(text);
            tree = com.wenqu.core.expr.ExprTree.toTree(expression);
        } catch (ExprSyntaxException e) {
            throw unprocessable("QUOTA_CONDITION_INVALID", "条件写得不对：" + e.getMessage());
        }
        List<String> variables = QuotaCheck.variables(tree);
        if (variables.isEmpty()) {
            throw unprocessable("QUOTA_CONDITION_INVALID", "条件里要用到至少一道题或一个隐藏字段");
        }
        VersionRow version = versions.selectById(survey.getPublishedVersionId());
        Map<String, Object> symbols = (Map<String, Object>) json.map(version.getCompiled()).getOrDefault("symbols", Map.of());
        List<String> unknown = variables.stream().filter(name -> !symbols.containsKey(name)).toList();
        if (!unknown.isEmpty()) {
            throw unprocessable("QUOTA_CONDITION_INVALID", "当前发布的版本里没有 " + String.join("、", unknown.stream().map(name -> "{" + name + "}").toList()));
        }
        // 和问卷里的显示条件用同一套类型规则：函数和参数、两边类型对得上、结果是真假值。
        // 写成 {性别} 或 {性别} = 2 的配额永远不会落进人，等于没设，所以拒绝。
        List<String> problems = com.wenqu.core.compiler.SurveyCompiler.checkCondition(
                com.wenqu.core.survey.SurveyReader.read(json.map(version.getDefinition())), com.wenqu.core.compiler.CompileOptions.defaults(), text);
        if (!problems.isEmpty()) {
            throw unprocessable("QUOTA_CONDITION_INVALID", "条件写得不对：" + problems.get(0));
        }
        return text;
    }

    private Map<String, Object> owned(Long quotaId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT id, survey_id, condition_text FROM survey_quota WHERE id = ?", quotaId);
        if (rows.isEmpty()) {
            throw notFound();
        }
        try {
            access.active(((Number) rows.get(0).get("survey_id")).longValue());
        } catch (BusinessException e) {
            throw notFound();
        }
        return rows.get(0);
    }

    private List<QuotaView> views(long surveyId, Long onlyId) {
        String sql = "SELECT q.id, q.name, q.condition_text, q.quota_limit, q.active, q.created_at,"
                + " (SELECT COUNT(*) FROM quota_member m JOIN response r ON r.id = m.response_id WHERE m.quota_id = q.id AND " + COUNTED + ") AS filled,"
                + " (SELECT COUNT(*) FROM response r WHERE r.screened_by = q.id AND r.is_test = FALSE) AS screened"
                + " FROM survey_quota q WHERE q.survey_id = ?" + (onlyId == null ? "" : " AND q.id = ?") + " ORDER BY q.id";
        Object[] args = onlyId == null ? new Object[] {surveyId} : new Object[] {surveyId, onlyId};
        return jdbc.query(sql, (rs, index) -> {
            boolean active = rs.getBoolean("active");
            long filled = rs.getLong("filled");
            int limit = rs.getInt("quota_limit");
            String condition = rs.getString("condition_text");
            String status = !active ? "inactive" : filled >= limit ? "full" : "open";
            return new QuotaView(rs.getLong("id"), rs.getString("name"), condition, limit, active, filled, rs.getLong("screened"), status,
                    QuotaCheck.variables(QuotaCheck.parse(condition)), JsonColumns.instant(rs.getTimestamp("created_at").toLocalDateTime()));
        }, args);
    }

    private static String cleanName(String name) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty()) {
            throw unprocessable("NAME_REQUIRED", "请填写配额名称");
        }
        if (trimmed.codePointCount(0, trimmed.length()) > NAME_LIMIT) {
            throw unprocessable("NAME_TOO_LONG", "配额名称不能超过 " + NAME_LIMIT + " 个字");
        }
        return trimmed;
    }

    private static int limit(Object value) {
        boolean integral = value instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue());
        if (!integral || ((Number) value).doubleValue() < 1 || ((Number) value).doubleValue() > LIMIT_MAX) {
            throw unprocessable("QUOTA_LIMIT_INVALID", "配额数量要是 1～" + LIMIT_MAX + " 的整数");
        }
        return ((Number) value).intValue();
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "QUOTA_NOT_FOUND", "找不到这个配额");
    }

    private static BusinessException badRequest(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message);
    }

    private static BusinessException unprocessable(String code, String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }
}
