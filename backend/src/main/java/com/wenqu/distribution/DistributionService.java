package com.wenqu.distribution;

import com.wenqu.event.SurveyEvents;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.runtime.AccessPassword;
import com.wenqu.core.runtime.DistributionAccess;
import com.wenqu.core.runtime.DistributionAccess.Situation;
import com.wenqu.core.stats.ChannelComparison;
import com.wenqu.core.stats.ResponseOverview;
import com.wenqu.survey.DistributionCodes;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.DistributionMapper;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 投放管理（DST-01～08、12、16）：一份问卷多个链接，各有起止时间、回收上限、暂停开关、访问密码和重复限制；
 * 名单链接只接受名单里的个人码（RosterService）；渠道分析比较各链接的回收。
 * 规则在填写端生效，见 FillService 和 core.runtime.DistributionAccess。
 */
@Service
public class DistributionService {

    static final int NAME_LIMIT = 100;
    static final int MAX_RESPONSES_LIMIT = 1_000_000;
    private static final List<String> COLLECTED = List.of("submitted", "flagged");
    private static final Set<String> PATCH_FIELDS = Set.of("name", "opensAt", "closesAt", "maxResponses", "repeatLimit", "password", "clearPassword");

    private final DistributionMapper distributions;
    private final SurveyEvents events;
    private final VersionMapper versions;
    private final ResponseMapper responses;
    private final SurveyAccess access;
    private final DistributionCodes codes;
    private final JsonColumns json;
    private final JdbcTemplate jdbc;
    private final RosterService rosters;
    private final SecureRandom random = new SecureRandom();

    public DistributionService(DistributionMapper distributions, VersionMapper versions, ResponseMapper responses, SurveyAccess access,
                               DistributionCodes codes, JsonColumns json, JdbcTemplate jdbc, SurveyEvents events, RosterService rosters) {
        this.rosters = rosters;
        this.events = events;
        this.distributions = distributions;
        this.versions = versions;
        this.responses = responses;
        this.access = access;
        this.codes = codes;
        this.json = json;
        this.jdbc = jdbc;
    }

    public List<DistributionView> list(Long surveyId) {
        SurveyRow survey = access.active(surveyId);
        List<DistributionRow> rows = distributions.selectList(Wrappers.<DistributionRow>lambdaQuery()
                .eq(DistributionRow::getSurveyId, surveyId)
                .orderByAsc(DistributionRow::getId));
        return views(survey, rows);
    }

    @Transactional
    public DistributionView create(Long surveyId, String name) {
        return create(surveyId, name, "link");
    }

    /** channel：link 公开链接，roster 名单链接（DST-12，只接受名单里的个人码）。建好后不能改。 */
    @Transactional
    public DistributionView create(Long surveyId, String name, String channel) {
        String kind = channel == null || channel.isBlank() ? "link" : channel;
        if (!"link".equals(kind) && !RosterService.ROSTER.equals(kind)) {
            throw badRequest("channel 只能是 link 或 roster");
        }
        SurveyRow survey = access.activeForUpdate(surveyId);
        if (survey.getPublishedVersionId() == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_NOT_PUBLISHED", "问卷发布后才能新建投放链接");
        }
        DistributionRow row = new DistributionRow();
        row.setSurveyId(surveyId);
        row.setName(cleanName(name));
        row.setChannel(kind);
        row.setCode(codes.unused());
        row.setState("open");
        row.setRepeatLimit("none");
        distributions.insert(row);
        events.publish(surveyId, SurveyEvents.DISTRIBUTION_CREATED, Map.of("distributionId", row.getId(), "name", row.getName()));
        return one(survey, distributions.selectById(row.getId()));
    }

    public DistributionView get(Long id) {
        Owned owned = owned(id);
        return one(owned.survey(), owned.row());
    }

    /**
     * 只改请求里出现的字段；opensAt、closesAt、maxResponses 传 null 表示清除。
     * 时间用 ISO 8601（带时区），按本机时区换算后存进数据库，和 NOW() 比较。
     */
    @Transactional
    public DistributionView update(Long id, Map<String, Object> patch) {
        Owned owned = owned(id);
        DistributionRow row = owned.row();
        for (String key : patch.keySet()) {
            if (!PATCH_FIELDS.contains(key)) {
                throw badRequest("不认识的字段：" + key);
            }
        }
        var update = Wrappers.<DistributionRow>lambdaUpdate().eq(DistributionRow::getId, id);
        if (patch.containsKey("name")) {
            String name = cleanName(patch.get("name") instanceof String text ? text : null);
            update.set(DistributionRow::getName, name);
        }
        LocalDateTime opensAt = patch.containsKey("opensAt") ? time(patch.get("opensAt"), "开始时间") : row.getOpensAt();
        LocalDateTime closesAt = patch.containsKey("closesAt") ? time(patch.get("closesAt"), "结束时间") : row.getClosesAt();
        if (opensAt != null && closesAt != null && !closesAt.isAfter(opensAt)) {
            throw unprocessable("SCHEDULE_INVALID", "结束时间要晚于开始时间");
        }
        if (patch.containsKey("opensAt")) {
            update.set(DistributionRow::getOpensAt, opensAt);
        }
        if (patch.containsKey("closesAt")) {
            update.set(DistributionRow::getClosesAt, closesAt);
        }
        if (patch.containsKey("maxResponses")) {
            update.set(DistributionRow::getMaxResponses, maxResponses(patch.get("maxResponses")));
        }
        if (patch.containsKey("repeatLimit")) {
            update.set(DistributionRow::getRepeatLimit, repeatLimit(patch.get("repeatLimit"), owned.survey()));
        }
        boolean clear = Boolean.TRUE.equals(patch.get("clearPassword"));
        if (patch.containsKey("clearPassword") && !(patch.get("clearPassword") instanceof Boolean)) {
            throw badRequest("clearPassword 只能是 true 或 false");
        }
        if (patch.containsKey("password")) {
            if (clear) {
                throw badRequest("不能同时设置和清除密码");
            }
            if (!(patch.get("password") instanceof String password) || !AccessPassword.acceptableLength(password)) {
                throw unprocessable("PASSWORD_INVALID", "访问密码要 " + AccessPassword.MIN_LENGTH + "～" + AccessPassword.MAX_LENGTH + " 个字符");
            }
            update.set(DistributionRow::getPasswordHash, AccessPassword.hash(password, random));
        } else if (clear) {
            update.set(DistributionRow::getPasswordHash, null);
        }
        distributions.update(update);
        return one(owned.survey(), distributions.selectById(id));
    }

    /** DST-06。已关闭的投放不能再暂停或恢复；重复操作直接返回当前状态。 */
    @Transactional
    public DistributionView setState(Long id, String target) {
        Owned owned = owned(id);
        String current = owned.row().getState();
        if ("closed".equals(current)) {
            throw new BusinessException(HttpStatus.CONFLICT, "DISTRIBUTION_CLOSED", "这个投放已经关闭");
        }
        if (!target.equals(current)) {
            distributions.update(Wrappers.<DistributionRow>lambdaUpdate()
                    .eq(DistributionRow::getId, id)
                    .set(DistributionRow::getState, target));
            events.publish(owned.survey().getId(), SurveyEvents.DISTRIBUTION_STATE,
                    Map.of("distributionId", id, "name", owned.row().getName(), "state", target));
        }
        return one(owned.survey(), distributions.selectById(id));
    }

    private record Owned(DistributionRow row, SurveyRow survey) {}

    /** 别人的问卷、回收站里的问卷，它们的投放都按不存在处理。 */
    private Owned owned(Long id) {
        DistributionRow row = distributions.selectById(id);
        if (row == null) {
            throw notFound();
        }
        try {
            return new Owned(row, access.active(row.getSurveyId()));
        } catch (BusinessException e) {
            throw notFound();
        }
    }

    private String repeatLimit(Object value, SurveyRow survey) {
        if ("none".equals(value)) {
            return "none";
        }
        if ("account".equals(value)) {
            throw unprocessable("REPEAT_LIMIT_UNSUPPORTED", "按账号限制要等填写者登录功能完成后才能使用");
        }
        if (!"device".equals(value)) {
            throw badRequest("repeatLimit 只能是 none、device 或 account");
        }
        if (anonymous(survey)) {
            throw unprocessable("REPEAT_LIMIT_ANONYMOUS", "匿名问卷不记录设备，不能按设备限制");
        }
        return "device";
    }

    /** 看当前发布版本的设置：填写端按发布快照决定记不记录设备。 */
    private boolean anonymous(SurveyRow survey) {
        if (survey.getPublishedVersionId() == null) {
            return false;
        }
        VersionRow version = versions.selectById(survey.getPublishedVersionId());
        Map<String, Object> definition = json.map(version.getDefinition());
        return definition.get("settings") instanceof Map<?, ?> settings && "anonymous".equals(settings.get("anonymity"));
    }

    private static String cleanName(String name) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty()) {
            throw unprocessable("NAME_REQUIRED", "请填写链接名称");
        }
        if (trimmed.codePointCount(0, trimmed.length()) > NAME_LIMIT) {
            throw unprocessable("NAME_TOO_LONG", "链接名称不能超过 " + NAME_LIMIT + " 个字");
        }
        return trimmed;
    }

    private static LocalDateTime time(Object value, String label) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw badRequest(label + "要用 ISO 8601 格式");
        }
        try {
            return LocalDateTime.ofInstant(Instant.parse(text), ZoneId.systemDefault());
        } catch (DateTimeParseException e) {
            throw badRequest(label + "要用 ISO 8601 格式，例如 2026-12-01T08:00:00Z");
        }
    }

    private static Integer maxResponses(Object value) {
        if (value == null) {
            return null;
        }
        boolean integral = value instanceof Integer || value instanceof Long
                || (value instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue()));
        if (!integral) {
            throw unprocessable("MAX_RESPONSES_INVALID", "回收上限要是正整数");
        }
        double number = ((Number) value).doubleValue();
        if (number < 1 || number > MAX_RESPONSES_LIMIT) {
            throw unprocessable("MAX_RESPONSES_INVALID", "回收上限要在 1～" + MAX_RESPONSES_LIMIT + " 之间");
        }
        return (int) number;
    }

    private DistributionView one(SurveyRow survey, DistributionRow row) {
        return views(survey, List.of(row)).get(0);
    }

    /**
     * 渠道分析（DST-16）：每个投放链接的回收情况，口径和回收概览相同，完成率差异做卡方检验。
     * 不含测试答卷；名单链接另有名单人数和打开过的人数。
     */
    public ChannelComparison.Result compare(Long surveyId) {
        access.active(surveyId);
        List<DistributionRow> rows = distributions.selectList(Wrappers.<DistributionRow>lambdaQuery()
                .eq(DistributionRow::getSurveyId, surveyId)
                .orderByAsc(DistributionRow::getId));
        Map<Long, List<ResponseOverview.Row>> byDistribution = new HashMap<>();
        responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                        .select(ResponseRow::getDistributionId, ResponseRow::getState, ResponseRow::getEnding, ResponseRow::getUpdatedAt,
                                ResponseRow::getDurationMs, ResponseRow::getScreenedBy)
                        .eq(ResponseRow::getSurveyId, surveyId)
                        .eq(ResponseRow::getIsTest, false)
                        .isNotNull(ResponseRow::getDistributionId))
                .forEach(row -> byDistribution.computeIfAbsent(row.getDistributionId(), id -> new ArrayList<>())
                        .add(new ResponseOverview.Row(row.getState(), row.getEnding(), row.getUpdatedAt(), row.getDurationMs(), row.getScreenedBy() != null)));
        Map<Long, long[]> roster = rosters.counts(surveyId);
        List<ChannelComparison.Input> inputs = rows.stream().map(row -> {
            boolean isRoster = RosterService.ROSTER.equals(row.getChannel());
            long[] invited = roster.getOrDefault(row.getId(), new long[2]);
            return new ChannelComparison.Input(row.getId(), row.getName(), isRoster, isRoster ? invited[0] : null, isRoster ? invited[1] : null,
                    byDistribution.getOrDefault(row.getId(), List.of()));
        }).toList();
        LocalDateTime now = jdbc.queryForObject("SELECT NOW(3)", LocalDateTime.class);
        return ChannelComparison.compare(inputs, now);
    }

    private List<DistributionView> views(SurveyRow survey, List<DistributionRow> rows) {
        Map<Long, long[]> counts = counts(rows.stream().map(DistributionRow::getId).toList());
        Map<Long, long[]> roster = rows.stream().anyMatch(row -> RosterService.ROSTER.equals(row.getChannel())) ? rosters.counts(survey.getId()) : Map.of();
        LocalDateTime now = jdbc.queryForObject("SELECT NOW(3)", LocalDateTime.class);
        boolean deviceLimitAvailable = !anonymous(survey);
        return rows.stream().map(row -> {
            long[] c = counts.getOrDefault(row.getId(), new long[2]);
            // 作者看到的状态不考虑密码：密码只拦填写者。
            String status = DistributionAccess.entry(new Situation(survey.getPublishedVersionId() != null, survey.getState(), row.getState(),
                    row.getOpensAt(), row.getClosesAt(), row.getMaxResponses(), c[0], false, true), now).wire();
            return new DistributionView(row.getId(), row.getName(), row.getChannel(), row.getCode(), row.getState(), status,
                    JsonColumns.instant(row.getOpensAt()), JsonColumns.instant(row.getClosesAt()), row.getMaxResponses(), row.getRepeatLimit(),
                    row.getPasswordHash() != null, deviceLimitAvailable, c[0], c[1], JsonColumns.instant(row.getCreatedAt()),
                    RosterService.ROSTER.equals(row.getChannel()) ? roster.getOrDefault(row.getId(), new long[2])[0] : null);
        }).toList();
    }

    /** 每个投放的 [已回收, 已开始]，都不含测试答卷。已回收 = 已提交 + 可疑，和概览、上限的口径一致。 */
    private Map<Long, long[]> counts(List<Long> ids) {
        Map<Long, long[]> counts = new HashMap<>();
        if (ids.isEmpty()) {
            return counts;
        }
        String collected = "'" + String.join("','", COLLECTED) + "'";
        responses.selectMaps(Wrappers.<ResponseRow>query()
                        .select("distribution_id AS owner_key",
                                "SUM(CASE WHEN state IN (" + collected + ") THEN 1 ELSE 0 END) AS collected",
                                "COUNT(*) AS started")
                        .in("distribution_id", ids)
                        .eq("is_test", false)
                        .groupBy("distribution_id"))
                .forEach(row -> counts.put(((Number) row.get("owner_key")).longValue(),
                        new long[] {((Number) row.get("collected")).longValue(), ((Number) row.get("started")).longValue()}));
        return counts;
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

    /**
     * status 是填写者此刻会看到的状态（不考虑密码）：open、paused、not_started、ended、full、not_published。
     * state 是作者设置的开关：open、paused、closed。不返回密码哈希，只返回 hasPassword。
     * deviceLimitAvailable：当前发布版本是匿名问卷时为 false，不记录设备，不能按设备限制。
     * channel：link 公开链接，roster 名单链接；invited 是名单链接的名单人数（不含停用的），公开链接为 null。
     */
    public record DistributionView(Long id, String name, String channel, String code, String state, String status,
                                   Instant opensAt, Instant closesAt, Integer maxResponses, String repeatLimit, boolean hasPassword,
                                   boolean deviceLimitAvailable, long collected, long started, Instant createdAt, Long invited) {}
}
