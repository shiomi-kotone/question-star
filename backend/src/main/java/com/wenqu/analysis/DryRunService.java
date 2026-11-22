package com.wenqu.analysis;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.analysis.ExportService.ExportFile;
import com.wenqu.analysis.ExportService.Format;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.dryrun.DryRunReport;
import com.wenqu.core.dryrun.DryRunner;
import com.wenqu.core.export.CsvWriter;
import com.wenqu.core.export.ResponseTable;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.core.survey.TimingModel;
import com.wenqu.survey.DraftCompiler;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 发布前空跑（CHK-18）：用当前草稿生成模拟答卷，交给统计和导出跑一遍。只读草稿，不写数据库，
 * 所以不需要清理，也不影响概览、答卷和分析页。同一个种子得到同样的报告和下载文件。
 */
@Service
public class DryRunService {

    public static final int DEFAULT_COUNT = 100;
    private static final SecureRandom SEEDS = new SecureRandom();

    private final SurveyAccess access;
    private final VersionMapper versions;
    private final DraftCompiler compiler;
    private final ScaleCatalog scales;
    private final JsonColumns json;
    private final DryRunner runner = new DryRunner(QuestionTypes.builtIn(), TimingModel.DEFAULT);

    public DryRunService(SurveyAccess access, VersionMapper versions, DraftCompiler compiler, ScaleCatalog scales, JsonColumns json) {
        this.access = access;
        this.versions = versions;
        this.compiler = compiler;
        this.scales = scales;
        this.json = json;
    }

    /** @param seed 不传时随机生成，报告里带回，下载模拟数据时传同一个值 */
    public Map<String, Object> report(Long surveyId, Integer count, String seed) {
        Draft draft = draft(surveyId);
        DryRunner.Run run = runner.run(draft.survey(), draft.compiled(), count(count), seed(seed));
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("draftRevision", draft.revision());
        report.putAll(DryRunReport.build(draft.survey(), draft.scales(), run));
        return report;
    }

    /** 模拟数据的下载，列和正式导出（RPT-01）完全一样，可以先拿它写好分析脚本。 */
    public ExportFile export(Long surveyId, Integer count, String seed, String formatText, boolean labels) {
        Format format = Format.parse(formatText);
        Draft draft = draft(surveyId);
        long seedValue = seed(seed);
        DryRunner.Run run = runner.run(draft.survey(), draft.compiled(), count(count), seedValue);
        List<DryRunner.Simulated> collected = run.responses().stream().filter(DryRunner.Simulated::collected).toList();
        ResponseTable.Table table = ResponseTable.build(draft.survey(), draft.scales(), DryRunReport.responses(collected), labels);
        byte[] content = format == Format.CSV ? CsvWriter.write(table) : XlsxWriter.write(table);
        String filename = ExportService.safeName(draft.title()) + "-空跑模拟数据-种子" + seedValue + "." + format.extension;
        return new ExportFile(filename, format.contentType, content);
    }

    private record Draft(String title, Integer revision, SurveyDefinition survey, Map<String, Object> compiled, List<ScaleDefinition> scales) {
    }

    @SuppressWarnings("unchecked")
    private Draft draft(Long surveyId) {
        SurveyRow survey = access.active(surveyId);
        VersionRow draft = versions.selectOne(Wrappers.<VersionRow>lambdaQuery()
                .eq(VersionRow::getSurveyId, surveyId)
                .eq(VersionRow::getIsDraft, true));
        DraftCompiler.Outcome outcome = compiler.compile(surveyId, draft.getDefinition());
        if (!outcome.errors().isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "SURVEY_CHECK_FAILED",
                    "问卷存在 " + outcome.errors().size() + " 个错误，先修好再空跑", outcome.errors());
        }
        List<ScaleDefinition> used = new ArrayList<>();
        for (Map<String, Object> use : (List<Map<String, Object>>) outcome.report().getOrDefault("scales", List.of())) {
            scales.find(String.valueOf(use.get("scaleId")), String.valueOf(use.get("version"))).ifPresent(used::add);
        }
        return new Draft(survey.getTitle(), draft.getRevision(), SurveyReader.read(json.map(draft.getDefinition())), outcome.compiled(), used);
    }

    private static int count(Integer count) {
        int value = count == null ? DEFAULT_COUNT : count;
        if (value < 1 || value > DryRunner.MAX_COUNT) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "DRY_RUN_INVALID", "模拟答卷数要在 1 到 " + DryRunner.MAX_COUNT + " 之间");
        }
        return value;
    }

    /** 种子按字符串收发：long 超过 JavaScript 能精确表示的范围。 */
    private static long seed(String seed) {
        if (seed == null || seed.isBlank()) {
            return SEEDS.nextLong() & 0x1F_FFFF_FFFF_FFFFL;
        }
        try {
            return Long.parseLong(seed.trim());
        } catch (NumberFormatException e) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "DRY_RUN_INVALID", "种子要是整数");
        }
    }
}
