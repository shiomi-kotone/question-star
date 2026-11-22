package com.wenqu.survey;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.compiler.CompileReport;
import com.wenqu.core.compiler.SurveyCompiler;
import com.wenqu.core.pack.ScenarioPacks;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyMappers.DistributionMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** 编译流程的第一步是协议校验（CHK-01），之后交给 core 的编译器。检查、预览和发布都走这里，结论才一致。 */
@Component
public class DraftCompiler {

    /** report 是 CompileReport.toTree() 的结构；compiled 只有在没有错误时才有值。 */
    public record Outcome(Map<String, Object> report, Map<String, Object> compiled) {

        public List<Map<String, Object>> errors() {
            return diagnostics("error");
        }

        public List<Map<String, Object>> warnings() {
            return diagnostics("warning");
        }

        @SuppressWarnings("unchecked")
        private List<Map<String, Object>> diagnostics(String severity) {
            return ((List<Map<String, Object>>) report.get("diagnostics")).stream()
                    .filter(diagnostic -> severity.equals(diagnostic.get("severity")))
                    .toList();
        }
    }

    private final JsonColumns json;
    private final DistributionMapper distributions;
    private final Schema schema;
    private final ScaleCatalog scales;
    private final ScenarioPacks packs;
    private final SurveyCompiler compiler = new SurveyCompiler();

    public DraftCompiler(JsonColumns json, DistributionMapper distributions, ScaleCatalog scales, ScenarioPacks packs) {
        this.packs = packs;
        this.json = json;
        this.distributions = distributions;
        this.scales = scales;
        this.schema = loadSchema();
    }

    private static Schema loadSchema() {
        try (InputStream source = new ClassPathResource("protocol/survey.schema.json").getInputStream()) {
            return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(source, InputFormat.JSON);
        } catch (IOException e) {
            throw new UncheckedIOException("读取问卷协议失败", e);
        }
    }

    public Outcome compile(Long surveyId, String definition) {
        JsonNode tree = json.node(definition);
        List<Error> errors = schema.validate(tree);
        if (!errors.isEmpty()) {
            return new Outcome(schemaReport(errors), null);
        }
        CompileOptions options = CompileOptions.defaults().withRepeatLimits(repeatLimits(surveyId)).withScales(scales).withPacks(packs);
        SurveyCompiler.Result result = compiler.compile(SurveyReader.read(json.toMap(tree)), options);
        return new Outcome(result.report().toTree(), result.compiled());
    }

    /**
     * 模板用（MGT-13、MGT-14）：不属于某份问卷，没有投放的重复限制。不符合协议时返回空，调用方当作有错误。
     */
    public Optional<CompileReport> report(String definition) {
        JsonNode tree = json.node(definition);
        if (!schema.validate(tree).isEmpty()) {
            return Optional.empty();
        }
        CompileOptions options = CompileOptions.defaults().withScales(scales).withPacks(packs);
        return Optional.of(compiler.compile(SurveyReader.read(json.toMap(tree)), options).report());
    }

    /** 导入文件用（MGT-15）：不符合问卷协议的地方，每条写明位置，最多 limit 条。 */
    public List<String> schemaErrors(JsonNode tree, int limit) {
        return schema.validate(tree).stream().limit(limit).map(DraftCompiler::describe).toList();
    }

    private static String describe(Error error) {
        String location = String.valueOf(error.getInstanceLocation());
        String message = error.getMessage();
        if (location.isEmpty() || "null".equals(location) || message.startsWith(location)) {
            return message;
        }
        return location + "：" + message;
    }

    private Set<String> repeatLimits(Long surveyId) {
        if (surveyId == null) {
            return Set.of();
        }
        return distributions.selectList(Wrappers.<DistributionRow>lambdaQuery()
                        .select(DistributionRow::getRepeatLimit)
                        .eq(DistributionRow::getSurveyId, surveyId)
                        .ne(DistributionRow::getRepeatLimit, "none"))
                .stream()
                .map(DistributionRow::getRepeatLimit)
                .collect(Collectors.toSet());
    }

    private static Map<String, Object> schemaReport(List<Error> errors) {
        List<Map<String, Object>> diagnostics = errors.stream().map(DraftCompiler::schemaDiagnostic).toList();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("canPublish", false);
        report.put("diagnostics", diagnostics);
        report.put("paths", List.of());
        report.put("pathsTruncated", false);
        report.put("scales", List.of());
        return report;
    }

    private static Map<String, Object> schemaDiagnostic(Error error) {
        Map<String, Object> diagnostic = new LinkedHashMap<>();
        diagnostic.put("code", "CHK-01");
        diagnostic.put("severity", "error");
        diagnostic.put("message", error.getMessage());
        diagnostic.put("location", Map.of("kind", "survey", "id", String.valueOf(error.getInstanceLocation())));
        return diagnostic;
    }
}
