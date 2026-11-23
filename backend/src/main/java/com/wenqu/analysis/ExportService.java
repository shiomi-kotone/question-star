package com.wenqu.analysis;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.export.CsvWriter;
import com.wenqu.core.export.ResponseTable;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.DistributionMapper;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 导出答卷（RPT-01）。本机演示的数据量小，同步生成直接返回文件，不建导出任务（异步导出是 RPT-03）。
 * 一次只导出一个发布版本，缺省是当前版本：不同版本的题目可能不同，混在一张表里列对不齐。
 */
@Service
public class ExportService {

    /** 缺省导出已完成和可疑的答卷，不含测试答卷。 */
    static final List<String> DEFAULT_STATES = List.of("submitted", "flagged");
    private static final List<String> ALLOWED_STATES = List.of("submitted", "flagged", "invalid", "in_progress");
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final ResponseMapper responses;
    private final VersionMapper versions;
    private final DistributionMapper distributions;
    private final SurveyAccess access;
    private final JsonColumns json;
    private final ScaleCatalog scales;
    private final VersionScopes scopes;

    public ExportService(ResponseMapper responses, VersionMapper versions, DistributionMapper distributions, SurveyAccess access, JsonColumns json,
            ScaleCatalog scales, VersionScopes scopes) {
        this.scopes = scopes;
        this.responses = responses;
        this.versions = versions;
        this.distributions = distributions;
        this.access = access;
        this.json = json;
        this.scales = scales;
    }

    public record ExportFile(String filename, String contentType, byte[] content) {}

    /** spss（RPT-02）是一个 zip：原始值的 CSV 加一份读取它并设置标签的 SPSS 语法。 */
    public enum Format {
        CSV("csv", "csv", "text/csv; charset=UTF-8"),
        XLSX("xlsx", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
        SPSS("spss", "zip", "application/zip");

        final String key;
        final String extension;
        final String contentType;

        Format(String key, String extension, String contentType) {
            this.key = key;
            this.extension = extension;
            this.contentType = contentType;
        }

        static Format parse(String text) {
            for (Format format : values()) {
                if (format.key.equalsIgnoreCase(text == null ? "" : text.trim())) {
                    return format;
                }
            }
            throw invalid("导出格式只能是 csv、xlsx 或 spss");
        }
    }

    public ExportFile export(Long surveyId, String formatText, boolean labels, Long versionId, String statesText) {
        SurveyRow survey = access.active(surveyId);
        Format format = Format.parse(formatText);
        List<String> states = states(statesText);
        // 和分析页同一个范围（MGT-10）：没指定版本时合并和当前版本之间没有破坏性改动的旧版本。
        VersionScopes.Scope scope = scopes.resolve(survey, versionId);
        VersionRow version = scope.target();
        SurveyDefinition definition = SurveyReader.read(json.map(version.getDefinition()));
        // SPSS 用原始值，文字标签写进语法里的取值标签
        ResponseTable.Table table = ResponseTable.build(definition, usedScales(version), rows(surveyId, scope, states), labels && format != Format.SPSS);
        String base = safeName(survey.getTitle()) + "-答卷-" + LocalDate.now().format(FILE_DATE);
        byte[] content = switch (format) {
            case CSV -> CsvWriter.write(table);
            case XLSX -> XlsxWriter.write(table);
            case SPSS -> spssPackage(table, base, survey.getTitle());
        };
        String filename = base + (format == Format.SPSS ? "-SPSS." : ".") + format.extension;
        return new ExportFile(filename, format.contentType, content);
    }

    private static byte[] spssPackage(ResponseTable.Table table, String base, String title) {
        String dataFile = base + ".csv";
        String syntax = com.wenqu.core.export.SpssSyntax.write(table, dataFile, title).syntax();
        try (java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
             java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes, java.nio.charset.StandardCharsets.UTF_8)) {
            zip.putNextEntry(new java.util.zip.ZipEntry(dataFile));
            zip.write(CsvWriter.write(table));
            zip.closeEntry();
            zip.putNextEntry(new java.util.zip.ZipEntry(base + ".sps"));
            // SPSS 读 UTF-8 语法时认 BOM
            zip.write(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
            zip.write(syntax.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            return bytes.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static List<String> states(String text) {
        if (text == null || text.isBlank()) {
            return DEFAULT_STATES;
        }
        Set<String> states = new LinkedHashSet<>();
        for (String part : text.split(",")) {
            String state = part.trim();
            if (state.isEmpty()) {
                continue;
            }
            if (!ALLOWED_STATES.contains(state)) {
                throw invalid("不能导出“" + state + "”状态的答卷，可选 " + String.join("、", ALLOWED_STATES));
            }
            states.add(state);
        }
        if (states.isEmpty()) {
            throw invalid("至少选择一种答卷状态");
        }
        return List.copyOf(states);
    }

    /** 编译报告里记下的量表，按记下的版本从量表库取，取不到的跳过。 */
    @SuppressWarnings("unchecked")
    private List<ScaleDefinition> usedScales(VersionRow version) {
        List<ScaleDefinition> used = new ArrayList<>();
        Map<String, Object> report = json.map(version.getCheckReport());
        for (Map<String, Object> use : (List<Map<String, Object>>) report.getOrDefault("scales", List.of())) {
            scales.find(String.valueOf(use.get("scaleId")), String.valueOf(use.get("version"))).ifPresent(used::add);
        }
        return used;
    }

    private List<ResponseTable.Response> rows(Long surveyId, VersionScopes.Scope scope, List<String> states) {
        Map<Long, String> links = new HashMap<>();
        for (DistributionRow row : distributions.selectList(Wrappers.<DistributionRow>lambdaQuery().eq(DistributionRow::getSurveyId, surveyId))) {
            links.put(row.getId(), row.getName());
        }
        List<ResponseTable.Response> result = new ArrayList<>();
        for (ResponseRow row : responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                .in(ResponseRow::getVersionId, scope.versionIds())
                .eq(ResponseRow::getIsTest, false)
                .in(ResponseRow::getState, states)
                .orderByAsc(ResponseRow::getId))) {
            result.add(tableRow(row, links, scope));
        }
        return result;
    }

    /**
     * 可复现包（RPT-10）里的原始答卷表：和导出答卷（RPT-01）同样的列，只包含这次分析用到的答卷，写代码不写标签。
     */
    byte[] responsesCsv(Long surveyId, VersionScopes.Scope scope, SurveyDefinition definition, List<ResponseRow> chosen) {
        Map<Long, String> links = new HashMap<>();
        for (DistributionRow row : distributions.selectList(Wrappers.<DistributionRow>lambdaQuery().eq(DistributionRow::getSurveyId, surveyId))) {
            links.put(row.getId(), row.getName());
        }
        List<ResponseTable.Response> result = new ArrayList<>();
        for (ResponseRow row : chosen) {
            result.add(tableRow(row, links, scope));
        }
        return CsvWriter.write(ResponseTable.build(definition, usedScales(scope.target()), result, false));
    }

    private ResponseTable.Response tableRow(ResponseRow row, Map<Long, String> links, VersionScopes.Scope scope) {
        List<ResponseTable.Flag> flags = new ArrayList<>();
        for (Object flag : json.list(row.getQualityFlags())) {
            if (flag instanceof Map<?, ?> map) {
                flags.add(new ResponseTable.Flag(String.valueOf(map.get("code")), String.valueOf(map.get("message"))));
            }
        }
        return new ResponseTable.Response(row.getId(), row.getState(), row.getStartedAt(), row.getSubmittedAt(), row.getDurationMs(),
                row.getDistributionId() == null ? null : links.get(row.getDistributionId()),
                json.map(row.getAnswers()), json.map(row.getComputed()), json.map(row.getHiddenFields()), flags, scope.numbers().get(row.getVersionId()));
    }

    /** 文件名里不能有的字符换成下划线，太长的标题截短。 */
    static String safeName(String title) {
        String name = title == null || title.isBlank() ? "问卷" : title.strip().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        return name.length() > 60 ? name.substring(0, 60) : name;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "EXPORT_INVALID", message);
    }
}
