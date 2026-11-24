package com.wenqu.survey;

import com.wenqu.template.TemplateService;
import com.wenqu.core.version.VersionDiff;
import com.wenqu.event.SurveyEvents;
import com.wenqu.core.pack.ScenarioPacks;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.CurrentUser;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.stats.ResponseOverview;
import com.wenqu.core.survey.SurveyLifecycle;
import com.wenqu.core.survey.SurveyLifecycle.Action;
import com.wenqu.core.survey.SurveyLifecycle.State;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.DistributionMapper;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** 问卷管理：MGT-01、02、04、05、06、07、08、09，CHK-01、CHK-08。（对应功能：MGT-03 问卷类型、EDT-16 编辑冲突提示） */
@Service
public class SurveyService {

    private static final int TITLE_LIMIT = 200;
    private static final int KIND_LIMIT = 32;
    private static final int MAX_PAGE_SIZE = 100;
    private static final String COPY_SUFFIX = "（副本）";
    private static final Set<String> DELETABLE = Set.of("draft", "ended", "archived");
    private static final List<String> COLLECTED = List.of("submitted", "flagged");

    private final SurveyMapper surveys;
    private final VersionMapper versions;
    private final DistributionMapper distributions;
    private final ResponseMapper responses;
    private final SurveyAccess access;
    private final CurrentUser user;
    private final JsonColumns json;
    private final DraftCompiler compiler;
    private final JdbcTemplate jdbc;
    private final DistributionCodes codes;
    private final SurveyEvents events;
    private final ScenarioPacks packs;
    private final TemplateService templates;

    public SurveyService(SurveyMapper surveys, VersionMapper versions, DistributionMapper distributions, ResponseMapper responses,
            SurveyAccess access, CurrentUser user, JsonColumns json, DraftCompiler compiler, JdbcTemplate jdbc, DistributionCodes codes,
            SurveyEvents events, ScenarioPacks packs, TemplateService templates) {
        this.templates = templates;
        this.events = events;
        this.packs = packs;
        this.surveys = surveys;
        this.versions = versions;
        this.distributions = distributions;
        this.responses = responses;
        this.access = access;
        this.user = user;
        this.json = json;
        this.compiler = compiler;
        this.jdbc = jdbc;
        this.codes = codes;
    }

    public PageResult<SurveySummary> list(String q, String state, boolean trashed, int page, int pageSize) {
        int size = Math.clamp(pageSize, 1, MAX_PAGE_SIZE);
        long offset = (Math.max(page, 1) - 1L) * size;
        long total = surveys.selectCount(listQuery(q, state, trashed));
        List<SurveyRow> rows = surveys.selectList(listQuery(q, state, trashed)
                .orderByDesc(SurveyRow::getUpdatedAt)
                .orderByDesc(SurveyRow::getId)
                .last("limit " + offset + ", " + size));
        return new PageResult<>(summaries(rows), total);
    }

    private LambdaQueryWrapper<SurveyRow> listQuery(String q, String state, boolean trashed) {
        return Wrappers.<SurveyRow>lambdaQuery()
                .eq(SurveyRow::getOwnerId, user.id())
                .isNull(!trashed, SurveyRow::getDeletedAt)
                .isNotNull(trashed, SurveyRow::getDeletedAt)
                .like(q != null && !q.isBlank(), SurveyRow::getTitle, q)
                .eq(state != null && !state.isBlank(), SurveyRow::getState, state);
    }

    @Transactional
    public SurveyDetail create(String title, String kind, JsonNode definition) {
        return create(title, kind, definition, null);
    }

    /** template 是模板 key（MGT-13）：用模板的定义和类型，标题换成这次填的。 */
    @Transactional
    public SurveyDetail create(String title, String kind, JsonNode definition, String template) {
        Map<String, Object> created = new LinkedHashMap<>();
        String source;
        if (template != null && !template.isBlank()) {
            TemplateService.Usable usable = templates.usable(template);
            kind = usable.kind();
            Map<String, Object> copy = json.map(json.write(usable.definition()));
            Map<String, Object> meta = new LinkedHashMap<>(json.map(json.write(copy.get("meta"))));
            meta.put("title", title);
            meta.put("kind", kind);
            copy.put("meta", meta);
            source = json.write(copy);
            created.put("template", usable.name());
        } else {
            // 没带定义时用场景包的起始内容（PKG-01）。
            source = definition == null || definition.isNull() ? null : objectText(definition);
        }
        if (!packs.contains(kind)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "KIND_INVALID", "没有“" + kind + "”这种问卷类型");
        }
        if (source == null) {
            source = json.write(packs.find(kind).starter(title));
        }
        return insert(title, kind, source, created);
    }

    /**
     * 从问卷文件导入（MGT-15）。definition 已由 SurveyFileService 检查过协议、定好标题和类型；imported 写进 survey.created 事件，
     * 说明来自哪个文件。
     */
    @Transactional
    public SurveyDetail createImported(String title, String kind, String definition, Map<String, Object> imported) {
        Map<String, Object> created = new LinkedHashMap<>();
        created.put("imported", imported);
        return insert(title, kind, definition, created);
    }

    private SurveyDetail insert(String title, String kind, String definition, Map<String, Object> created) {
        SurveyRow survey = insertSurvey(title, kind);
        insertDraft(survey, definition);
        created.put("kind", kind);
        events.publish(survey.getId(), SurveyEvents.SURVEY_CREATED, user.id(), created);
        return detail(surveys.selectById(survey.getId()));
    }

    private SurveyRow insertSurvey(String title, String kind) {
        SurveyRow survey = new SurveyRow();
        survey.setOwnerId(user.id());
        survey.setTitle(title);
        survey.setKind(kind);
        survey.setState(State.DRAFT.wire());
        surveys.insert(survey);
        return survey;
    }

    private void insertDraft(SurveyRow survey, String definition) {
        VersionRow draft = new VersionRow();
        draft.setSurveyId(survey.getId());
        draft.setNumber(0);
        draft.setIsDraft(true);
        draft.setRevision(0);
        draft.setDefinition(definition);
        versions.insert(draft);
        surveys.update(Wrappers.<SurveyRow>lambdaUpdate()
                .eq(SurveyRow::getId, survey.getId())
                .set(SurveyRow::getDraftVersionId, draft.getId()));
    }

    public SurveyDetail get(Long id) {
        return detail(access.active(id));
    }

    @Transactional
    public void delete(Long id) {
        SurveyRow survey = access.activeForUpdate(id);
        if (!DELETABLE.contains(survey.getState())) {
            throw invalidState("收集中或已暂停的问卷不能删除，请先结束");
        }
        surveys.update(Wrappers.<SurveyRow>lambdaUpdate()
                .eq(SurveyRow::getId, id)
                .set(SurveyRow::getDeletedAt, LocalDateTime.now()));
        events.publish(id, SurveyEvents.SURVEY_TRASHED, user.id(), Map.of());
    }

    /** 按状态图：从未发布的回到草稿，发布过的回到已结束。 */
    @Transactional
    public SurveyDetail restore(Long id) {
        SurveyRow survey = access.ownedForUpdate(id);
        if (survey.getDeletedAt() == null) {
            throw invalidState("这份问卷不在回收站里");
        }
        State state = survey.getPublishedVersionId() == null ? State.DRAFT : State.ENDED;
        surveys.update(Wrappers.<SurveyRow>lambdaUpdate()
                .eq(SurveyRow::getId, id)
                .set(SurveyRow::getDeletedAt, null)
                .set(SurveyRow::getState, state.wire()));
        events.publish(id, SurveyEvents.SURVEY_RESTORED, user.id(), Map.of("state", state.wire()));
        return detail(surveys.selectById(id));
    }

    @Transactional
    public SurveyDetail duplicate(Long id) {
        SurveyRow source = access.active(id);
        String title = truncate(source.getTitle(), TITLE_LIMIT - COPY_SUFFIX.length()) + COPY_SUFFIX;
        Map<String, Object> definition = json.map(draftOf(id).getDefinition());
        if (definition.get("meta") instanceof Map<?, ?> meta) {
            @SuppressWarnings("unchecked")
            Map<String, Object> copy = (Map<String, Object>) meta;
            copy.put("title", title);
        }
        SurveyRow survey = insertSurvey(title, source.getKind());
        insertDraft(survey, json.write(definition));
        events.publish(survey.getId(), SurveyEvents.SURVEY_CREATED, user.id(), Map.of("kind", source.getKind(), "copiedFrom", id));
        return detail(surveys.selectById(survey.getId()));
    }

    public DraftView draft(Long id) {
        access.active(id);
        VersionRow draft = draftOf(id);
        return new DraftView(draft.getRevision(), json.node(draft.getDefinition()));
    }

    @Transactional
    public int saveDraft(Long id, int revision, JsonNode definition) {
        SurveyRow survey = access.active(id);
        if (State.ARCHIVED.wire().equals(survey.getState())) {
            throw invalidState("已归档的问卷不能修改");
        }
        String source = objectText(definition);
        int updated = versions.update(Wrappers.<VersionRow>lambdaUpdate()
                .eq(VersionRow::getSurveyId, id)
                .eq(VersionRow::getIsDraft, true)
                .eq(VersionRow::getRevision, revision)
                .set(VersionRow::getDefinition, source)
                .set(VersionRow::getCheckReport, null)
                .setSql("revision = revision + 1"));
        if (updated == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "DRAFT_CONFLICT", "草稿已经在别处更新，请刷新后再保存");
        }
        syncMeta(survey, json.toMap(definition));
        return revision + 1;
    }

    /** 列表显示用的标题和类型跟随草稿，内容缺失时保持不变。 */
    private void syncMeta(SurveyRow survey, Map<String, Object> definition) {
        Object title = definition.get("meta") instanceof Map<?, ?> meta ? meta.get("title") : null;
        Object kind = definition.get("meta") instanceof Map<?, ?> meta ? meta.get("kind") : null;
        surveys.update(Wrappers.<SurveyRow>lambdaUpdate()
                .eq(SurveyRow::getId, survey.getId())
                .set(title instanceof String text && !text.isBlank(), SurveyRow::getTitle, title instanceof String text ? truncate(text, TITLE_LIMIT) : null)
                // 只认已注册的场景包，未知类型保持原样（编译时也按调查包处理）。
                .set(kind instanceof String text && text.length() <= KIND_LIMIT && packs.contains(text), SurveyRow::getKind, kind)
                .setSql("updated_at = CURRENT_TIMESTAMP(3)"));
    }

    @Transactional
    public Map<String, Object> check(Long id) {
        access.active(id);
        VersionRow draft = draftOf(id);
        DraftCompiler.Outcome outcome = compiler.compile(id, draft.getDefinition());
        versions.update(Wrappers.<VersionRow>lambdaUpdate()
                .eq(VersionRow::getId, draft.getId())
                .set(VersionRow::getCheckReport, json.write(outcome.report())));
        return outcome.report();
    }

    public PreviewView preview(Long id) {
        access.active(id);
        VersionRow draft = draftOf(id);
        DraftCompiler.Outcome outcome = compiler.compile(id, draft.getDefinition());
        requireNoErrors(outcome);
        return new PreviewView(json.node(draft.getDefinition()), outcome.compiled());
    }

    private static void requireNoErrors(DraftCompiler.Outcome outcome) {
        List<Map<String, Object>> errors = outcome.errors();
        if (!errors.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "SURVEY_CHECK_FAILED",
                    "问卷存在 " + errors.size() + " 个错误，暂时无法发布", errors);
        }
    }

    @Transactional
    public SurveyDetail publish(Long id, boolean acknowledgeWarnings, boolean acknowledgeBreaking) {
        SurveyRow survey = access.activeForUpdate(id);
        VersionRow draft = draftOf(id);
        DraftCompiler.Outcome outcome = compiler.compile(id, draft.getDefinition());
        requireNoErrors(outcome);
        List<Map<String, Object>> warnings = outcome.warnings();
        if (!warnings.isEmpty() && !acknowledgeWarnings) {
            throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_WARNINGS_UNCONFIRMED",
                    "问卷有 " + warnings.size() + " 条警告，确认后才能发布", warnings);
        }
        // MGT-10：相对当前发布版本有破坏性改动时，新旧答卷要分开统计，必须明确确认（docs/功能细化.md 第六节）。
        VersionDiff.Result changes = survey.getPublishedVersionId() == null ? null
                : VersionDiff.compare(json.map(versions.selectById(survey.getPublishedVersionId()).getDefinition()), json.map(draft.getDefinition()));
        if (changes != null && changes.count(VersionDiff.Level.BREAKING) > 0 && !acknowledgeBreaking) {
            throw new BusinessException(HttpStatus.CONFLICT, "VERSION_BREAKING_UNCONFIRMED",
                    "相对当前发布版本有 " + changes.count(VersionDiff.Level.BREAKING) + " 处破坏性改动，新旧答卷要分开统计，确认后才能发布",
                    VersionService.changes(changes, VersionDiff.Level.BREAKING));
        }
        State next = transition(survey, Action.PUBLISH);

        VersionRow snapshot = new VersionRow();
        snapshot.setSurveyId(id);
        snapshot.setNumber(nextNumber(id));
        snapshot.setIsDraft(false);
        snapshot.setRevision(0);
        snapshot.setDefinition(draft.getDefinition());
        snapshot.setCompiled(json.write(outcome.compiled()));
        snapshot.setCheckReport(json.write(outcome.report()));
        snapshot.setPublishedAt(LocalDateTime.now());
        versions.insert(snapshot);

        surveys.update(Wrappers.<SurveyRow>lambdaUpdate()
                .eq(SurveyRow::getId, id)
                .set(SurveyRow::getPublishedVersionId, snapshot.getId())
                .set(SurveyRow::getState, next.wire())
                .setSql("updated_at = CURRENT_TIMESTAMP(3)"));
        createDefaultDistribution(id);
        Map<String, Object> published = new LinkedHashMap<>(Map.of("version", snapshot.getNumber(), "warnings", warnings.size()));
        if (changes != null) {
            published.put("changes", VersionService.counts(changes));
        }
        events.publish(id, SurveyEvents.SURVEY_PUBLISHED, user.id(), published);
        return detail(surveys.selectById(id));
    }

    private int nextNumber(Long surveyId) {
        VersionRow latest = versions.selectOne(Wrappers.<VersionRow>lambdaQuery()
                .select(VersionRow::getNumber)
                .eq(VersionRow::getSurveyId, surveyId)
                .eq(VersionRow::getIsDraft, false)
                .orderByDesc(VersionRow::getNumber)
                .last("limit 1"));
        return latest == null ? 1 : latest.getNumber() + 1;
    }

    private void createDefaultDistribution(Long surveyId) {
        boolean exists = distributions.exists(Wrappers.<DistributionRow>lambdaQuery().eq(DistributionRow::getSurveyId, surveyId));
        if (exists) {
            return;
        }
        DistributionRow distribution = new DistributionRow();
        distribution.setSurveyId(surveyId);
        distribution.setName("默认链接");
        distribution.setChannel("link");
        distribution.setCode(codes.unused());
        distribution.setState("open");
        distribution.setRepeatLimit("none");
        distributions.insert(distribution);
    }

    @Transactional
    public SurveyDetail changeState(Long id, String action) {
        SurveyRow survey = access.activeForUpdate(id);
        State next = transition(survey, Action.valueOf(action.toUpperCase(Locale.ROOT)));
        surveys.update(Wrappers.<SurveyRow>lambdaUpdate()
                .eq(SurveyRow::getId, id)
                .set(SurveyRow::getState, next.wire()));
        events.publish(id, SurveyEvents.SURVEY_STATE, user.id(), Map.of("action", action.toLowerCase(Locale.ROOT), "state", next.wire()));
        return detail(surveys.selectById(id));
    }

    private static State transition(SurveyRow survey, Action action) {
        return SurveyLifecycle.next(State.of(survey.getState()), action)
                .orElseThrow(() -> invalidState("当前状态不能" + action.label()));
    }

    public List<VersionSummary> versions(Long id) {
        access.active(id);
        List<VersionRow> rows = versions.selectList(Wrappers.<VersionRow>lambdaQuery()
                .select(VersionRow::getId, VersionRow::getNumber, VersionRow::getPublishedAt)
                .eq(VersionRow::getSurveyId, id)
                .eq(VersionRow::getIsDraft, false)
                .orderByDesc(VersionRow::getNumber));
        Map<Long, Long> counts = collectedCounts("version_id", rows.stream().map(VersionRow::getId).toList());
        return rows.stream()
                .map(row -> new VersionSummary(row.getId(), row.getNumber(), JsonColumns.instant(row.getPublishedAt()), counts.getOrDefault(row.getId(), 0L)))
                .toList();
    }

    /**
     * 回收概览。分类规则和水流图相同（core.stats.ResponseOutcome），“现在”取数据库的 NOW()，
     * 和 updated_at 用同一个时钟，见 StreamService。
     */
    public ResponseOverview overview(Long id) {
        access.active(id);
        List<ResponseOverview.Row> rows = responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                        .select(ResponseRow::getState, ResponseRow::getEnding, ResponseRow::getUpdatedAt, ResponseRow::getDurationMs, ResponseRow::getScreenedBy)
                        .eq(ResponseRow::getSurveyId, id)
                        .eq(ResponseRow::getIsTest, false))
                .stream()
                .map(row -> new ResponseOverview.Row(row.getState(), row.getEnding(), row.getUpdatedAt(), row.getDurationMs(), row.getScreenedBy() != null))
                .toList();
        LocalDateTime now = jdbc.queryForObject("SELECT NOW(3)", LocalDateTime.class);
        return ResponseOverview.of(rows, now);
    }

    private VersionRow draftOf(Long surveyId) {
        return versions.selectOne(Wrappers.<VersionRow>lambdaQuery()
                .eq(VersionRow::getSurveyId, surveyId)
                .eq(VersionRow::getIsDraft, true));
    }

    private String objectText(JsonNode definition) {
        if (definition == null || !definition.isObject()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "definition 必须是 JSON 对象");
        }
        return json.write(definition);
    }

    private static String truncate(String text, int limit) {
        return text.length() <= limit ? text : text.substring(0, limit);
    }

    private static BusinessException invalidState(String message) {
        return new BusinessException(HttpStatus.CONFLICT, "SURVEY_INVALID_STATE", message);
    }

    private SurveyDetail detail(SurveyRow survey) {
        SurveySummary summary = summaries(List.of(survey)).get(0);
        List<String> actions = SurveyLifecycle.available(State.of(survey.getState())).stream()
                .sorted(Comparator.naturalOrder())
                .map(action -> action.name().toLowerCase(Locale.ROOT))
                .toList();
        return new SurveyDetail(summary.id(), summary.title(), summary.kind(), summary.state(), summary.responseCount(),
                summary.publishedVersion(), summary.updatedAt(), actions, fillCode(survey.getId()));
    }

    private String fillCode(Long surveyId) {
        DistributionRow distribution = distributions.selectOne(Wrappers.<DistributionRow>lambdaQuery()
                .select(DistributionRow::getCode)
                .eq(DistributionRow::getSurveyId, surveyId)
                .orderByAsc(DistributionRow::getId)
                .last("limit 1"));
        return distribution == null ? null : distribution.getCode();
    }

    private List<SurveySummary> summaries(List<SurveyRow> rows) {
        Map<Long, Long> counts = collectedCounts("survey_id", rows.stream().map(SurveyRow::getId).toList());
        Map<Long, Integer> numbers = versionNumbers(rows.stream().map(SurveyRow::getPublishedVersionId).filter(Objects::nonNull).toList());
        List<SurveySummary> summaries = new ArrayList<>(rows.size());
        for (SurveyRow row : rows) {
            summaries.add(new SurveySummary(row.getId(), row.getTitle(), row.getKind(), row.getState(),
                    counts.getOrDefault(row.getId(), 0L), numbers.get(row.getPublishedVersionId()), JsonColumns.instant(row.getUpdatedAt())));
        }
        return summaries;
    }

    private Map<Long, Integer> versionNumbers(Collection<Long> ids) {
        Map<Long, Integer> numbers = new HashMap<>();
        if (!ids.isEmpty()) {
            versions.selectList(Wrappers.<VersionRow>lambdaQuery().select(VersionRow::getId, VersionRow::getNumber).in(VersionRow::getId, ids))
                    .forEach(row -> numbers.put(row.getId(), row.getNumber()));
        }
        return numbers;
    }

    private Map<Long, Long> collectedCounts(String column, Collection<Long> ids) {
        Map<Long, Long> counts = new HashMap<>();
        if (!ids.isEmpty()) {
            responses.selectMaps(Wrappers.<ResponseRow>query()
                            .select(column + " AS owner_key", "COUNT(*) AS total")
                            .in(column, ids)
                            .eq("is_test", false)
                            .in("state", COLLECTED)
                            .groupBy(column))
                    .forEach(row -> counts.put(((Number) row.get("owner_key")).longValue(), ((Number) row.get("total")).longValue()));
        }
        return counts;
    }

    public record PageResult<T>(List<T> items, long total) {}

    public record SurveySummary(Long id, String title, String kind, String state, long responseCount, Integer publishedVersion, Instant updatedAt) {}

    public record SurveyDetail(Long id, String title, String kind, String state, long responseCount, Integer publishedVersion, Instant updatedAt,
            List<String> actions, String fillCode) {}

    public record DraftView(int revision, JsonNode definition) {}

    public record PreviewView(JsonNode definition, Map<String, Object> compiled) {}

    public record VersionSummary(Long id, int number, Instant publishedAt, long responseCount) {}
}
