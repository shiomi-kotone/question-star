package com.wenqu.fill;

import com.wenqu.common.JsonColumns;
import com.wenqu.core.expr.ExprRange;
import com.wenqu.core.pack.ScenarioPack;
import com.wenqu.core.pack.ScenarioPacks;
import com.wenqu.core.result.ResultBuilder;
import com.wenqu.core.result.ResultBuilder.Result;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 结果页（PKG-06、PKG-13）：按答卷绑定的发布快照算出给填写者看的分数，提交时和凭回执码查询时都用它。
 * 计算在 {@link ResultBuilder}，这里只负责读快照、判断这份答卷该不该有结果。
 */
@Service
public class ResultService {

    /** 收到的答卷才有结果；进行中、拒绝知情同意、已撤回的没有。 */
    private static final Set<String> RECEIVED = Set.of("submitted", "flagged", "invalid");

    private final VersionMapper versions;
    private final ScaleCatalog scales;
    private final ScenarioPacks packs;
    private final JsonColumns json;
    private final ResultBuilder builder = new ResultBuilder();

    public ResultService(VersionMapper versions, ScaleCatalog scales, ScenarioPacks packs, JsonColumns json) {
        this.versions = versions;
        this.scales = scales;
        this.packs = packs;
        this.json = json;
    }

    /** 只有打开了结果反馈能力的场景包（测评）、设了结果页、而且确实有可展示的分数时才有结果。 */
    @SuppressWarnings("unchecked")
    public Optional<Result> forResponse(ResponseRow row) {
        if (row == null || !RECEIVED.contains(row.getState())) {
            return Optional.empty();
        }
        VersionRow version = versions.selectById(row.getVersionId());
        if (version == null || version.getCompiled() == null) {
            return Optional.empty();
        }
        SurveyDefinition survey = SurveyReader.read(json.map(version.getDefinition()));
        if (!packs.find(survey.meta().kind()).has(ScenarioPack.RESULT_FEEDBACK) || survey.settings().result() == null) {
            return Optional.empty();
        }
        Map<String, Object> compiled = json.map(version.getCompiled());
        Map<String, Object> report = version.getCheckReport() == null ? Map.of() : json.map(version.getCheckReport());
        Map<String, Object> symbols = compiled.get("symbols") instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
        Result result = builder.build(new ResultBuilder.Input(survey, json.map(row.getAnswers()), json.map(row.getComputed()), symbols,
                ranges(report), scaleRefs(report), scales));
        return result.nothingToShow() ? Optional.empty() : Optional.of(result);
    }

    /** 发布时的编译报告里推出的变量范围。旧版本的报告没有这一项，结果页就不画分数条。 */
    private static Map<String, ExprRange.Interval> ranges(Map<String, Object> report) {
        Map<String, ExprRange.Interval> ranges = new HashMap<>();
        if (report.get("ranges") instanceof List<?> list) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> range && range.get("name") instanceof String name
                        && range.get("min") instanceof Number min && range.get("max") instanceof Number max && min.doubleValue() <= max.doubleValue()) {
                    ranges.put(name, new ExprRange.Interval(min.doubleValue(), max.doubleValue()));
                }
            }
        }
        return ranges;
    }

    private static List<ResultBuilder.ScaleRef> scaleRefs(Map<String, Object> report) {
        List<ResultBuilder.ScaleRef> refs = new ArrayList<>();
        if (report.get("scales") instanceof List<?> list) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> use) {
                    refs.add(new ResultBuilder.ScaleRef(String.valueOf(use.get("scaleId")), String.valueOf(use.get("version")), "intact".equals(use.get("status"))));
                }
            }
        }
        return refs;
    }
}
