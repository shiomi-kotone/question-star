package com.wenqu.analysis;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.stats.FlowStream;
import com.wenqu.core.stats.FlowStream.ItemStat;
import com.wenqu.core.stats.FlowStream.NodeStat;
import com.wenqu.core.stats.FlowStream.Totals;
import com.wenqu.core.stats.FlowStream.Transition;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 水流图（ANA-18）和流失分析（ANA-11）。只读答卷，按发布快照重放后汇总，算法在 core.stats.FlowStream。 */
@Service
public class StreamService {

    /** 参与水流统计的状态。无效和撤回的答卷不算，测试答卷另外排除。 */
    private static final List<String> STATES = List.of("submitted", "flagged", "in_progress", "abandoned");

    private final ResponseMapper responses;
    private final VersionMapper versions;
    private final SurveyAccess access;
    private final JsonColumns json;
    private final JdbcTemplate jdbc;

    public StreamService(ResponseMapper responses, VersionMapper versions, SurveyAccess access, JsonColumns json, JdbcTemplate jdbc) {
        this.responses = responses;
        this.versions = versions;
        this.access = access;
        this.json = json;
        this.jdbc = jdbc;
    }

    /**
     * 判断“填写中”用的现在时刻取数据库的 NOW()。updated_at 由数据库按会话时区写入，
     * 和 JVM 的时区不一定相同，两边用同一个时钟才不会把刚保存的答卷算成流失。
     */
    private FlowStream streamAtDatabaseNow() {
        LocalDateTime now = jdbc.queryForObject("SELECT NOW(3)", LocalDateTime.class);
        ZoneId zone = ZoneId.systemDefault();
        return new FlowStream(Clock.fixed(now.atZone(zone).toInstant(), zone));
    }

    public Stream stream(Long surveyId, Long versionId) {
        SurveyRow survey = access.active(surveyId);
        VersionRow version = version(survey, versionId);
        Map<String, Object> definition = json.map(version.getDefinition());
        Map<String, Object> compiled = json.map(version.getCompiled());
        List<FlowStream.Response> rows = responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                        .select(ResponseRow::getState, ResponseRow::getAnswers, ResponseRow::getHiddenFields,
                                ResponseRow::getAssignments, ResponseRow::getEnding, ResponseRow::getUpdatedAt, ResponseRow::getScreenedBy)
                        .eq(ResponseRow::getVersionId, version.getId())
                        .eq(ResponseRow::getIsTest, false)
                        .in(ResponseRow::getState, STATES))
                .stream()
                .map(row -> new FlowStream.Response(row.getState(), json.map(row.getAnswers()), json.map(row.getHiddenFields()),
                        json.map(row.getAssignments()), row.getEnding(), row.getUpdatedAt(), row.getScreenedBy() != null))
                .toList();
        FlowStream.Result result = streamAtDatabaseNow().analyze(compiled, SurveyReader.read(definition), rows);
        return new Stream(version.getId(), version.getNumber(), definition, result.totals(), result.nodes(), result.items(),
                result.blockExits(), result.transitions(), result.activeWindowMinutes());
    }

    /** 缺省为当前发布版本，错误码和 AnalysisService 一致。 */
    private VersionRow version(SurveyRow survey, Long versionId) {
        Long id = versionId;
        if (id == null) {
            if (survey.getPublishedVersionId() == null) {
                throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_NOT_PUBLISHED", "问卷还没有发布，没有可分析的数据");
            }
            id = survey.getPublishedVersionId();
        }
        VersionRow version = versions.selectOne(Wrappers.<VersionRow>lambdaQuery()
                .eq(VersionRow::getId, id)
                .eq(VersionRow::getSurveyId, survey.getId())
                .eq(VersionRow::getIsDraft, false));
        if (version == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "找不到这个发布版本");
        }
        return version;
    }

    /** definition 是这个版本的问卷，前端用它排版流程图，不用编辑中的草稿。 */
    public record Stream(
            Long versionId,
            int versionNumber,
            Map<String, Object> definition,
            Totals totals,
            Map<String, NodeStat> nodes,
            Map<String, ItemStat> items,
            Map<String, Integer> blockExits,
            List<Transition> transitions,
            int activeWindowMinutes) {}
}
