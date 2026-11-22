package com.wenqu.survey;

import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.compiler.CompileReport;
import com.wenqu.core.exchange.SurveyFile;
import com.wenqu.core.exchange.SurveyFile.Integrity;
import com.wenqu.core.exchange.SurveyFile.InvalidFile;
import com.wenqu.core.exchange.SurveyFile.Opened;
import com.wenqu.core.exchange.SurveyFile.Source;
import com.wenqu.core.pack.ScenarioPack;
import com.wenqu.core.pack.ScenarioPacks;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.core.template.TemplateFacts;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyService.SurveyDetail;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 问卷文件的导出和导入（MGT-15）。
 *
 * <p>导出：草稿、当前发布版或某个历史版本，包上来源、量表状态和校验和（{@link SurveyFile}）。文件只有问卷定义，不含答卷和投放。
 * 导入分两步：先检查（协议、类型、校验和、量表、编译摘要），用户看过再导入，导入时重新检查一遍，不信任上一步的结果。
 * 导入的结果总是一份新问卷的草稿；编译有错误也能导入，改好才能发布；不符合协议的文件不能导入，因为编辑器打不开它。
 */
@Service
public class SurveyFileService {

    private static final int TITLE_LIMIT = 200;
    private static final int SCHEMA_ERROR_LIMIT = 8;
    private static final String FALLBACK_TITLE = "导入的问卷";

    private final SurveyAccess access;
    private final VersionService versions;
    private final SurveyService surveys;
    private final DraftCompiler compiler;
    private final ScenarioPacks packs;
    private final JsonColumns json;
    private final JsonMapper mapper;

    public SurveyFileService(SurveyAccess access, VersionService versions, SurveyService surveys, DraftCompiler compiler, ScenarioPacks packs,
                             JsonColumns json, JsonMapper mapper) {
        this.access = access;
        this.versions = versions;
        this.surveys = surveys;
        this.compiler = compiler;
        this.packs = packs;
        this.json = json;
        this.mapper = mapper;
    }

    public record ExportedFile(String filename, byte[] content) {}

    /** level 是 warning 或 info。 */
    public record Note(String level, String text) {}

    /** integrity 是 verified、modified 或 none；source 只有问渠导出的文件才有。 */
    public record ImportCheck(String title, String kind, String kindLabel, Source source, String integrity, TemplateFacts.Facts facts,
                              List<Note> notes) {}

    public ExportedFile export(Long surveyId, String version) {
        SurveyRow survey = access.active(surveyId);
        VersionRow row = versions.resolve(survey, version == null || version.isBlank() ? VersionService.DRAFT : version);
        Map<String, Object> definition = json.map(row.getDefinition());
        boolean draft = Boolean.TRUE.equals(row.getIsDraft());
        Integer number = draft ? null : row.getNumber();
        String title = definition.get("meta") instanceof Map<?, ?> meta && meta.get("title") instanceof String text && !text.isBlank()
                ? text : survey.getTitle();
        Source source = new Source(title, survey.getKind(), draft ? "草稿" : "第 " + number + " 版", number,
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        List<CompileReport.ScaleUse> scales = compiler.report(row.getDefinition()).map(CompileReport::scales).orElse(List.of());
        byte[] content = mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(SurveyFile.envelope(definition, source, scales));
        return new ExportedFile(SurveyFile.filename(title, number), content);
    }

    public ImportCheck check(JsonNode file) {
        return prepare(file, null).check();
    }

    @Transactional
    public SurveyDetail importFile(JsonNode file, String title) {
        Prepared prepared = prepare(file, title);
        Map<String, Object> imported = new LinkedHashMap<>();
        imported.put("integrity", prepared.integrity().wire());
        if (prepared.source() != null) {
            imported.put("title", prepared.source().title());
            imported.put("version", prepared.source().version());
        }
        return surveys.createImported(prepared.title(), prepared.kind(), prepared.definition(), imported);
    }

    private record Prepared(String title, String kind, String kindLabel, String definition, Source source, Integrity integrity,
                            TemplateFacts.Facts facts, List<Note> notes) {

        ImportCheck check() {
            return new ImportCheck(title, kind, kindLabel, source, integrity.wire(), facts, notes);
        }
    }

    private Prepared prepare(JsonNode file, String titleOverride) {
        if (file == null || file.isNull() || file.isMissingNode()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "缺少文件内容");
        }
        if (json.write(file).getBytes(StandardCharsets.UTF_8).length > SurveyFile.MAX_BYTES) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "IMPORT_TOO_LARGE", "文件超过 2 MB，不像是一份问卷");
        }
        Opened opened;
        try {
            opened = SurveyFile.open(file.isObject() ? json.toMap(file) : file.toString());
        } catch (InvalidFile e) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "IMPORT_INVALID", e.getMessage());
        }
        List<String> problems = compiler.schemaErrors(json.node(json.write(opened.definition())), SCHEMA_ERROR_LIMIT);
        if (!problems.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "IMPORT_INVALID", "文件里的问卷定义不符合问卷协议，不能导入", problems);
        }

        List<Note> notes = new ArrayList<>();
        Set<String> kinds = packs.all().stream().map(ScenarioPack::kind).collect(Collectors.toSet());
        String kind = SurveyFile.kind(opened.definition(), kinds);
        if (kind == null) {
            Object declared = opened.definition().get("meta") instanceof Map<?, ?> meta ? meta.get("kind") : null;
            kind = ScenarioPacks.DEFAULT_KIND;
            notes.add(new Note("warning", "类型“" + declared + "”在这里没有对应的场景包，按" + packs.find(kind).label() + "导入"));
        }
        String title = title(titleOverride, opened);
        Map<String, Object> definition = json.map(json.write(opened.definition()));
        Map<String, Object> meta = new LinkedHashMap<>(json.map(json.write(definition.get("meta"))));
        meta.put("title", title);
        meta.put("kind", kind);
        definition.put("meta", meta);
        String text = json.write(definition);

        notes.add(integrityNote(opened));
        CompileReport report = compiler.report(text).orElseThrow(() ->
                new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "IMPORT_INVALID", "文件里的问卷定义不符合问卷协议，不能导入"));
        SurveyFile.scaleNotes(opened.scales(), report.scales()).forEach(note -> notes.add(new Note("warning", note)));
        TemplateFacts.Facts facts = TemplateFacts.of(SurveyReader.read(definition), report);
        if (facts.errors() > 0) {
            notes.add(new Note("warning", "编译有 " + facts.errors() + " 个错误。可以导入，导入后在编辑器里改好才能发布"));
        }
        notes.add(new Note("info", "导入后是一份新问卷的草稿，不带答卷和投放链接"));
        return new Prepared(title, kind, packs.find(kind).label(), text, opened.source(), opened.integrity(), facts, notes);
    }

    private static String title(String override, Opened opened) {
        String title = override;
        if (title == null || title.isBlank()) {
            title = opened.definition().get("meta") instanceof Map<?, ?> meta && meta.get("title") instanceof String text ? text : null;
        }
        if ((title == null || title.isBlank()) && opened.source() != null) {
            title = opened.source().title();
        }
        title = title == null || title.isBlank() ? FALLBACK_TITLE : title.strip();
        return title.length() <= TITLE_LIMIT ? title : title.substring(0, TITLE_LIMIT);
    }

    private static Note integrityNote(Opened opened) {
        return switch (opened.integrity()) {
            case VERIFIED -> new Note("info", "文件和导出时一致（校验和对得上）");
            case MODIFIED -> new Note("warning", "文件导出后被改过（校验和对不上），下面的检查按改过的内容进行");
            case NONE -> opened.source() == null
                    ? new Note("info", "这是一份问卷定义，不是问渠导出的文件，没有来源和校验和")
                    : new Note("info", "文件没有校验和，无法确认导出后是否被改过");
        };
    }
}
