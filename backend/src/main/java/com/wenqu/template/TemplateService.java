package com.wenqu.template;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.auth.AuthEntities.UserMapper;
import com.wenqu.auth.AuthEntities.UserRow;
import com.wenqu.common.BusinessException;
import com.wenqu.common.CurrentUser;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.compiler.CompileReport;
import com.wenqu.core.pack.ScenarioPacks;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.core.template.TemplateFacts;
import com.wenqu.core.template.TemplateSanitizer;
import com.wenqu.survey.DraftCompiler;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import com.wenqu.template.BuiltInTemplates.BuiltIn;
import com.wenqu.template.TemplateEntities.TemplateMapper;
import com.wenqu.template.TemplateEntities.TemplateRow;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 模板中心（MGT-13）和存为模板（MGT-14）。
 *
 * <p>谁能看到：内置模板所有人可见；自己存的只有自己可见，勾了“共享”的所有登录用户可见。只有存的人能改、删，管理员也能删共享的模板。
 * 模板卡片上的题数、用时、量表、研究设计都由编译器算出（{@link TemplateFacts}），存为模板时先清理（{@link TemplateSanitizer}），有编译错误的不能存。
 */
@Service
public class TemplateService {

    public static final String SOURCE_DRAFT = "draft";
    public static final String SOURCE_PUBLISHED = "published";
    private static final int NAME_LIMIT = 100;
    private static final int DESCRIPTION_LIMIT = 500;

    private final TemplateMapper templates;
    private final BuiltInTemplates builtIns;
    private final SurveyAccess access;
    private final VersionMapper versions;
    private final DraftCompiler compiler;
    private final ScenarioPacks packs;
    private final UserMapper users;
    private final CurrentUser user;
    private final JsonColumns json;
    private final Map<String, TemplateFacts.Facts> builtInFacts = new ConcurrentHashMap<>();

    public TemplateService(TemplateMapper templates, BuiltInTemplates builtIns, SurveyAccess access, VersionMapper versions, DraftCompiler compiler,
                           ScenarioPacks packs, UserMapper users, CurrentUser user, JsonColumns json) {
        this.templates = templates;
        this.builtIns = builtIns;
        this.access = access;
        this.versions = versions;
        this.compiler = compiler;
        this.packs = packs;
        this.users = users;
        this.user = user;
        this.json = json;
    }

    /** source 是 builtin、mine 或 shared（别人共享的）。 */
    public record TemplateCard(String key, String name, String description, String kind, String kindLabel, String source, String owner,
                               boolean shared, TemplateFacts.Facts facts, Instant updatedAt) {}

    public record OutlineItem(String title, String type, boolean locked) {}

    public record OutlineBlock(String title, List<OutlineItem> items) {}

    public record TemplateDetail(TemplateCard card, List<OutlineBlock> outline) {}

    /** 存为模板前的检查：会去掉什么、发现了哪些可能的个人信息、存下来的模板长什么样。 */
    public record CheckView(TemplateSanitizer.Report report, TemplateFacts.Facts facts, Integer sourceVersion) {}

    public record SaveRequest(String name, String description, String source, Boolean shared) {}

    public record UpdateRequest(String name, String description, Boolean shared) {}

    public List<TemplateCard> list() {
        List<TemplateCard> cards = new ArrayList<>();
        for (BuiltIn builtIn : builtIns.all()) {
            cards.add(card(builtIn));
        }
        long me = user.id();
        List<TemplateRow> rows = templates.selectList(Wrappers.<TemplateRow>lambdaQuery()
                .select(TemplateRow::getId, TemplateRow::getOwnerId, TemplateRow::getName, TemplateRow::getDescription, TemplateRow::getKind,
                        TemplateRow::getShared, TemplateRow::getFacts, TemplateRow::getUpdatedAt)
                .and(query -> query.eq(TemplateRow::getOwnerId, me).or().eq(TemplateRow::getShared, true))
                .orderByDesc(TemplateRow::getUpdatedAt));
        Map<Long, String> names = ownerNames(rows.stream().map(TemplateRow::getOwnerId).collect(Collectors.toSet()));
        for (TemplateRow row : rows) {
            cards.add(card(row, names.get(row.getOwnerId())));
        }
        return cards;
    }

    public TemplateDetail detail(String key) {
        if (key.startsWith(BuiltInTemplates.PREFIX)) {
            BuiltIn builtIn = builtIns.find(key).orElseThrow(TemplateService::notFound);
            return new TemplateDetail(card(builtIn), outline(builtIn.definition()));
        }
        TemplateRow row = visible(key);
        return new TemplateDetail(card(row, ownerNames(Set.of(row.getOwnerId())).get(row.getOwnerId())), outline(json.map(row.getDefinition())));
    }

    /** 用模板新建问卷时取定义和类型。看不到的模板按不存在处理。 */
    public Usable usable(String key) {
        if (key.startsWith(BuiltInTemplates.PREFIX)) {
            BuiltIn builtIn = builtIns.find(key).orElseThrow(TemplateService::notFound);
            return new Usable(builtIn.name(), builtIn.kind(), builtIn.definition());
        }
        TemplateRow row = visible(key);
        return new Usable(row.getName(), row.getKind(), json.map(row.getDefinition()));
    }

    public record Usable(String name, String kind, Map<String, Object> definition) {}

    public CheckView check(Long surveyId, SaveRequest request) {
        Prepared prepared = prepare(surveyId, request);
        return new CheckView(prepared.result().report(), prepared.facts(), prepared.version());
    }

    @Transactional
    public TemplateCard save(Long surveyId, SaveRequest request) {
        Prepared prepared = prepare(surveyId, request);
        if (prepared.facts().errors() > 0) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "TEMPLATE_HAS_ERRORS",
                    "这份问卷还有 " + prepared.facts().errors() + " 个错误，改好后再存为模板，或者改用已发布的版本");
        }
        TemplateRow row = new TemplateRow();
        row.setOwnerId(user.id());
        row.setName(prepared.name());
        row.setDescription(description(request.description()));
        row.setKind(prepared.survey().getKind());
        row.setShared(Boolean.TRUE.equals(request.shared()));
        row.setDefinition(json.write(prepared.result().definition()));
        row.setFacts(json.write(prepared.facts()));
        row.setSourceSurveyId(surveyId);
        row.setSourceVersion(prepared.version());
        templates.insert(row);
        return card(templates.selectById(row.getId()), ownerNames(Set.of(user.id())).get(user.id()));
    }

    @Transactional
    public TemplateCard update(String key, UpdateRequest request) {
        TemplateRow row = owned(key);
        templates.update(Wrappers.<TemplateRow>lambdaUpdate()
                .eq(TemplateRow::getId, row.getId())
                .set(request.name() != null, TemplateRow::getName, request.name() == null ? null : name(request.name()))
                .set(request.description() != null, TemplateRow::getDescription, description(request.description()))
                .set(request.shared() != null, TemplateRow::getShared, request.shared()));
        return card(templates.selectById(row.getId()), ownerNames(Set.of(row.getOwnerId())).get(row.getOwnerId()));
    }

    @Transactional
    public void delete(String key) {
        TemplateRow row = visible(key);
        boolean mine = row.getOwnerId().equals(user.id());
        if (!mine && !(Boolean.TRUE.equals(row.getShared()) && "admin".equals(user.principal().role()))) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "只有存这个模板的人能删除它");
        }
        templates.deleteById(row.getId());
    }

    private record Prepared(SurveyRow survey, String name, Integer version, TemplateSanitizer.Result result, TemplateFacts.Facts facts) {}

    private Prepared prepare(Long surveyId, SaveRequest request) {
        SurveyRow survey = access.active(surveyId);
        boolean published = SOURCE_PUBLISHED.equals(request.source());
        VersionRow version;
        if (published) {
            if (survey.getPublishedVersionId() == null) {
                throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_NOT_PUBLISHED", "问卷还没有发布，只能用草稿存为模板");
            }
            version = versions.selectById(survey.getPublishedVersionId());
        } else {
            version = versions.selectOne(Wrappers.<VersionRow>lambdaQuery().eq(VersionRow::getSurveyId, surveyId).eq(VersionRow::getIsDraft, true));
        }
        String name = name(request.name() == null || request.name().isBlank() ? survey.getTitle() : request.name());
        TemplateSanitizer.Result result = TemplateSanitizer.sanitize(json.map(version.getDefinition()), name);
        return new Prepared(survey, name, published ? version.getNumber() : null, result, facts(json.write(result.definition())));
    }

    private TemplateFacts.Facts facts(String definition) {
        CompileReport report = compiler.report(definition).orElse(null);
        if (report == null) {
            return new TemplateFacts.Facts(0, 0, null, null, List.of(), List.of(), 1, 0);
        }
        return TemplateFacts.of(SurveyReader.read(json.map(definition)), report);
    }

    private TemplateCard card(BuiltIn builtIn) {
        TemplateFacts.Facts facts = builtInFacts.computeIfAbsent(builtIn.key(), key -> facts(json.write(builtIn.definition())));
        return new TemplateCard(builtIn.key(), builtIn.name(), builtIn.description(), builtIn.kind(), packs.find(builtIn.kind()).label(),
                "builtin", null, true, facts, null);
    }

    private TemplateCard card(TemplateRow row, String owner) {
        boolean mine = row.getOwnerId().equals(user.id());
        TemplateFacts.Facts facts = json.readValue(row.getFacts(), TemplateFacts.Facts.class);
        Instant updated = row.getUpdatedAt() == null ? null : row.getUpdatedAt().atZone(ZoneId.systemDefault()).toInstant();
        return new TemplateCard(String.valueOf(row.getId()), row.getName(), row.getDescription(), row.getKind(), packs.find(row.getKind()).label(),
                mine ? "mine" : "shared", owner, Boolean.TRUE.equals(row.getShared()), facts, updated);
    }

    private TemplateRow visible(String key) {
        TemplateRow row = key.matches("\\d{1,18}") ? templates.selectById(Long.parseLong(key)) : null;
        if (row == null || !(row.getOwnerId().equals(user.id()) || Boolean.TRUE.equals(row.getShared()))) {
            throw notFound();
        }
        return row;
    }

    private TemplateRow owned(String key) {
        TemplateRow row = visible(key);
        if (!row.getOwnerId().equals(user.id())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "只有存这个模板的人能修改它");
        }
        return row;
    }

    @SuppressWarnings("unchecked")
    private static List<OutlineBlock> outline(Map<String, Object> definition) {
        List<OutlineBlock> blocks = new ArrayList<>();
        if (definition.get("blocks") instanceof List<?> list) {
            for (Object element : list) {
                Map<String, Object> block = (Map<String, Object>) element;
                List<OutlineItem> items = new ArrayList<>();
                if (block.get("items") instanceof List<?> entries) {
                    for (Object entry : entries) {
                        Map<String, Object> item = (Map<String, Object>) entry;
                        boolean locked = item.get("origin") instanceof Map<?, ?> origin && "scale".equals(origin.get("type"));
                        items.add(new OutlineItem(String.valueOf(item.getOrDefault("title", "")), String.valueOf(item.get("type")), locked));
                    }
                }
                blocks.add(new OutlineBlock(String.valueOf(block.getOrDefault("title", "")), items));
            }
        }
        return blocks;
    }

    private Map<Long, String> ownerNames(Set<Long> ids) {
        Map<Long, String> names = new HashMap<>();
        if (!ids.isEmpty()) {
            users.selectList(Wrappers.<UserRow>lambdaQuery().in(UserRow::getId, ids)).forEach(row -> names.put(row.getId(), row.getDisplayName()));
        }
        return names;
    }

    private static String name(String text) {
        String clean = text == null ? "" : text.strip();
        if (clean.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "TEMPLATE_INVALID", "请填写模板名称");
        }
        return clean.length() > NAME_LIMIT ? clean.substring(0, NAME_LIMIT) : clean;
    }

    private static String description(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String clean = text.strip();
        return clean.length() > DESCRIPTION_LIMIT ? clean.substring(0, DESCRIPTION_LIMIT) : clean;
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "TEMPLATE_NOT_FOUND", "找不到这个模板");
    }
}
