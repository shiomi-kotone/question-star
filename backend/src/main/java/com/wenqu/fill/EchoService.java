package com.wenqu.fill;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.analysis.VersionScopes;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.echo.EchoBuilder;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 回声（FIL-16）：提交后和凭回执码查询时，给填写者看同辈的汇总。计算和保护规则在 {@link EchoBuilder}。
 *
 * <p>数的是哪些答卷：和分析页同一个范围（MGT-10），即当前发布版本加上和它之间没有破坏性改动的旧版本；
 * 这份答卷的版本不在范围里时（它和当前版本有破坏性改动），只数它自己那个版本。只数已提交和可疑的答卷，不含测试答卷。
 */
@Service
public class EchoService {

    private static final Set<String> RECEIVED = Set.of("submitted", "flagged", "invalid");
    private static final List<String> COUNTED = List.of("submitted", "flagged");

    private final VersionMapper versions;
    private final ResponseMapper responses;
    private final SurveyMapper surveys;
    private final VersionScopes scopes;
    private final JsonColumns json;

    public EchoService(VersionMapper versions, ResponseMapper responses, SurveyMapper surveys, VersionScopes scopes, JsonColumns json) {
        this.versions = versions;
        this.responses = responses;
        this.surveys = surveys;
        this.scopes = scopes;
        this.json = json;
    }

    public Optional<EchoBuilder.Echo> forResponse(ResponseRow row) {
        if (row == null || !RECEIVED.contains(row.getState())) {
            return Optional.empty();
        }
        VersionRow version = versions.selectById(row.getVersionId());
        if (version == null) {
            return Optional.empty();
        }
        SurveyDefinition survey = SurveyReader.read(json.map(version.getDefinition()));
        if (survey.settings().echo() == null) {
            return Optional.empty();
        }
        List<Map<String, Object>> answers = responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                        .select(ResponseRow::getAnswers)
                        .in(ResponseRow::getVersionId, versionIds(row))
                        .eq(ResponseRow::getIsTest, false)
                        .in(ResponseRow::getState, COUNTED))
                .stream()
                .map(response -> json.map(response.getAnswers()))
                .toList();
        return Optional.ofNullable(EchoBuilder.build(survey, answers, json.map(row.getAnswers())));
    }

    private List<Long> versionIds(ResponseRow row) {
        SurveyRow survey = surveys.selectById(row.getSurveyId());
        try {
            List<Long> ids = scopes.resolve(survey, null).versionIds();
            return ids.contains(row.getVersionId()) ? ids : List.of(row.getVersionId());
        } catch (BusinessException e) {
            return List.of(row.getVersionId());
        }
    }
}
