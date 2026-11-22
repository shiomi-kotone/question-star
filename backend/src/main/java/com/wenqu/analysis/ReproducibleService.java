package com.wenqu.analysis;

import com.wenqu.common.JsonColumns;
import com.wenqu.core.compiler.CompileReport;
import com.wenqu.core.exchange.SurveyFile;
import com.wenqu.core.privacy.PersonalInfo;
import com.wenqu.core.repro.ReproducibleChecks;
import com.wenqu.survey.DraftCompiler;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * 可复现包（RPT-10）：问卷快照、这次分析用到的答卷、分析设置和页面结果、核对脚本，打成一个 zip。
 * 统计和页面同一次计算（AnalysisService.packageData），所以脚本对得上就说明页面上的数字能在别的电脑上复现。
 *
 * <p>原始答卷表里的邮箱、手机号、长串号码换成占位符，规则和发给模型前的脱敏（AI-08）相同；
 * analysis_columns.csv 只有类别代码和数字，保持原样，否则就复现不了。
 */
@Service
public class ReproducibleService {

    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final Map<String, String> KIND_LABELS = Map.of(
            "numeric", "分题均值", "options", "分题计数", "multi", "多选计数", "nps", "净推荐值",
            "crosstab", "交叉表卡方", "compare", "组间比较", "correlation", "相关分析");

    private final AnalysisService analysis;
    private final ExportService exports;
    private final SurveyAccess access;
    private final DraftCompiler compiler;
    private final JsonColumns json;
    private final JsonMapper mapper;

    public ReproducibleService(AnalysisService analysis, ExportService exports, SurveyAccess access, DraftCompiler compiler, JsonColumns json,
                               JsonMapper mapper) {
        this.analysis = analysis;
        this.exports = exports;
        this.access = access;
        this.compiler = compiler;
        this.json = json;
        this.mapper = mapper;
    }

    public record PackageFile(String filename, byte[] content) {}

    public PackageFile build(Long surveyId, Long versionId, String filter, boolean excludeFlagged, List<AnalysisService.CrosstabRequest> crosstabs,
                             List<AnalysisService.CompareRequest> comparisons, AnalysisService.CorrelationSelection correlation) {
        SurveyRow survey = access.active(surveyId);
        AnalysisService.PackageData data = analysis.packageData(surveyId, versionId, filter, excludeFlagged, crosstabs, comparisons, correlation);
        VersionRow target = data.scope().target();
        List<Long> ids = data.responses().stream().map(row -> row.getId()).toList();
        ReproducibleChecks.Built built = ReproducibleChecks.build(new ReproducibleChecks.Inputs(data.survey(), ids, data.rows(), data.summaries(),
                data.crosstabs(), data.comparisons(), data.correlation()));
        String generatedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        List<Integer> numbers = data.scope().versionIds().stream().map(id -> data.scope().numbers().get(id)).sorted().toList();
        String versions = numbers.stream().map(number -> "v" + number).collect(Collectors.joining("、")) + (numbers.size() > 1 ? "（合并可比的版本）" : "");

        Map<String, Object> analysisJson = new LinkedHashMap<>();
        analysisJson.put("format", ReproducibleChecks.FORMAT);
        analysisJson.put("formatVersion", ReproducibleChecks.FORMAT_VERSION);
        analysisJson.put("survey", Map.of("title", survey.getTitle(), "versions", versions));
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("versionNumbers", numbers);
        scope.put("filter", filter == null || filter.isBlank() ? null : filter);
        scope.put("excludeFlagged", excludeFlagged);
        analysisJson.put("scope", scope);
        analysisJson.put("n", data.rows().size());
        analysisJson.put("generatedAt", generatedAt);
        analysisJson.put("checks", built.checks());

        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("README.md", readme(survey, versions, filter, excludeFlagged, data.rows().size(), built.checks(), generatedAt).getBytes(StandardCharsets.UTF_8));
        files.put("survey.wenqu.json", surveyFile(survey, target, generatedAt));
        String responses = new String(exports.responsesCsv(surveyId, data.scope(), data.survey(), data.responses()), StandardCharsets.UTF_8);
        files.put("responses.csv", PersonalInfo.redact(responses).text().getBytes(StandardCharsets.UTF_8));
        files.put("analysis_columns.csv", withBom(ReproducibleChecks.csv(built.table())));
        files.put("analysis.json", pretty(analysisJson));
        files.put("reproduce.py", resource("repro/reproduce.py"));
        Map<String, String> hashes = new LinkedHashMap<>();
        files.forEach((name, content) -> hashes.put(name, sha256(content)));
        files.put("manifest.json", pretty(Map.of("format", "wenqu.manifest", "generatedAt", generatedAt, "files", hashes)));

        String filename = ExportService.safeName(survey.getTitle()) + "-可复现包-" + LocalDate.now().format(FILE_DATE) + ".zip";
        return new PackageFile(filename, zip(files));
    }

    private byte[] surveyFile(SurveyRow survey, VersionRow target, String generatedAt) {
        Map<String, Object> definition = json.map(target.getDefinition());
        boolean draft = Boolean.TRUE.equals(target.getIsDraft());
        Integer number = draft ? null : target.getNumber();
        SurveyFile.Source source = new SurveyFile.Source(survey.getTitle(), survey.getKind(), draft ? "草稿" : "第 " + number + " 版", number, generatedAt);
        List<CompileReport.ScaleUse> scales = compiler.report(target.getDefinition()).map(CompileReport::scales).orElse(List.of());
        return pretty(SurveyFile.envelope(definition, source, scales));
    }

    private static String readme(SurveyRow survey, String versions, String filter, boolean excludeFlagged, int n, List<Map<String, Object>> checks,
                                 String generatedAt) {
        Map<String, Long> kinds = checks.stream().collect(Collectors.groupingBy(check -> String.valueOf(check.get("kind")), LinkedHashMap::new, Collectors.counting()));
        String counted = kinds.entrySet().stream().map(entry -> KIND_LABELS.getOrDefault(entry.getKey(), entry.getKey()) + " " + entry.getValue() + " 项")
                .collect(Collectors.joining("、"));
        return """
                # 可复现包：%s

                由问渠生成于 %s。包里有这次分析用到的全部材料，可以在任何装了 Python 3.8 以上的电脑上重新算一遍，核对问渠页面上的数字。

                ## 怎么核对

                在解压后的目录里运行：

                ```
                python reproduce.py
                ```

                脚本只用 Python 标准库。它先核对每个文件的 SHA-256，再从 analysis_columns.csv 把各项统计重新算一遍，和页面上的结果逐项比对。
                全部一致时最后一行是“结果：全部 %d 项一致”，退出码为 0；有不一致时列出是哪个数字、页面上是多少、复算是多少，退出码为 1。

                ## 这次分析

                - 版本：%s
                - 筛选条件：%s
                - 排除可疑答卷：%s
                - 答卷：%d 份
                - 核对项：%s

                ## 文件

                | 文件 | 内容 |
                |---|---|
                | survey.wenqu.json | 问卷定义快照，带校验和，可以导入问渠（从 JSON 文件导入） |
                | responses.csv | 这次分析用到的答卷的原始答案，列和“导出答卷”相同，写选项代码；邮箱、手机号、长串号码已换成占位符 |
                | analysis_columns.csv | 每份答卷在各项统计里用到的值：num: 数值，cat: 类别，grp: 组间比较的分组，var: 组间比较的结果和相关分析的变量 |
                | analysis.json | 分析设置和页面上的统计结果（期望值） |
                | reproduce.py | 核对脚本 |
                | manifest.json | 以上文件的 SHA-256 |

                ## 说明

                - analysis_columns.csv 里的量表分、计算变量和带分值选项的分数，是问渠按问卷定义算出的，规则写在 survey.wenqu.json 里。
                  脚本核对的是从这些值到统计结果这一步；原始答案在 responses.csv，可以对照检查前一步。
                - 统计方法：标准差用 n−1；卡方检验去掉全零的行和列；两组用 Welch t 检验，三组及以上用 Welch 方差分析；
                  斯皮尔曼相关对平均秩求皮尔逊相关；多对相关的 p 值做 Holm 校正。脚本开头写了全部细节。
                - responses.csv 可能包含开放题的文字答案，分享前请再检查一遍。
                """.formatted(survey.getTitle(), generatedAt, checks.size(), versions, filter == null || filter.isBlank() ? "无" : filter,
                excludeFlagged ? "是" : "否", n, counted.isEmpty() ? "无" : counted);
    }

    private byte[] pretty(Object value) {
        return mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(value);
    }

    private static byte[] withBom(String text) {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[BOM.length + content.length];
        System.arraycopy(BOM, 0, result, 0, BOM.length);
        System.arraycopy(content, 0, result, BOM.length, content.length);
        return result;
    }

    private static byte[] resource(String name) {
        try (InputStream input = new ClassPathResource(name).getInputStream()) {
            return input.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("读取 " + name + " 失败", e);
        }
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] zip(Map<String, byte[]> files) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                out.putNextEntry(new ZipEntry(file.getKey()));
                out.write(file.getValue());
                out.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }
}
