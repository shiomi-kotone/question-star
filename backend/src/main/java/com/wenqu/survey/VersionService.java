package com.wenqu.survey;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.version.VersionDiff;
import com.wenqu.event.SurveyEvents;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 版本对比（MGT-10）和回滚（MGT-11）。对比的算法在 {@link VersionDiff}，这里负责找到两边的定义。
 * 一边可以是发布版本的编号、草稿（draft）或当前发布版本（published）。
 */
@Service
public class VersionService {

    public static final String DRAFT = "draft";
    public static final String PUBLISHED = "published";
    private static final List<String> COLLECTED = List.of("submitted", "flagged");

    private final SurveyAccess access;
    private final VersionMapper versions;
    private final ResponseMapper responses;
    private final SurveyService surveys;
    private final SurveyEvents events;
    private final JsonColumns json;

    public VersionService(SurveyAccess access, VersionMapper versions, ResponseMapper responses, SurveyService surveys, SurveyEvents events, JsonColumns json) {
        this.access = access;
        this.versions = versions;
        this.responses = responses;
        this.surveys = surveys;
        this.events = events;
        this.json = json;
    }

    /** number 为空表示草稿；responseCount 是这个版本收到的答卷（不含测试），草稿为空。 */
    public record VersionRef(String key, String label, Integer number, Long responseCount) {}

    public record ChangeView(String level, String target, String id, String label, String kind, String summary, String reason, List<VersionDiff.Detail> details) {}

    /** level 是最高级别，没有改动时为 null。 */
    public record DiffView(VersionRef from, VersionRef to, String level, Map<String, Long> counts, List<ChangeView> changes) {}

    public record RollbackView(int revision, int restoredFrom) {}

    public DiffView diff(Long surveyId, String from, String to) {
        SurveyRow survey = access.active(surveyId);
        VersionRow a = resolve(survey, from);
        VersionRow b = resolve(survey, to);
        return view(ref(a), ref(b), VersionDiff.compare(json.map(a.getDefinition()), json.map(b.getDefinition())));
    }

    public static Map<String, Long> counts(VersionDiff.Result result) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (VersionDiff.Level level : VersionDiff.Level.values()) {
            counts.put(level.wire(), result.count(level));
        }
        return counts;
    }

    public static List<ChangeView> changes(VersionDiff.Result result, VersionDiff.Level level) {
        return result.changes().stream().filter(change -> level == null || change.level() == level).map(VersionService::change).toList();
    }

    /** 把某个发布版本的内容恢复成草稿（MGT-11）。发布版本和答卷都不动；草稿按修订号检查冲突，和保存草稿一样。 */
    @Transactional
    public RollbackView rollback(Long surveyId, int number, int revision) {
        SurveyRow survey = access.active(surveyId);
        VersionRow version = resolve(survey, String.valueOf(number));
        int next = surveys.saveDraft(surveyId, revision, json.node(version.getDefinition()));
        events.publish(surveyId, SurveyEvents.SURVEY_ROLLED_BACK, Map.of("version", number));
        return new RollbackView(next, number);
    }

    /** key 是 draft、published 或版本号。导出问卷文件（MGT-15）也用这里。 */
    VersionRow resolve(SurveyRow survey, String key) {
        if (DRAFT.equals(key)) {
            return versions.selectOne(Wrappers.<VersionRow>lambdaQuery().eq(VersionRow::getSurveyId, survey.getId()).eq(VersionRow::getIsDraft, true));
        }
        if (PUBLISHED.equals(key)) {
            if (survey.getPublishedVersionId() == null) {
                throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_NOT_PUBLISHED", "问卷还没有发布");
            }
            return versions.selectById(survey.getPublishedVersionId());
        }
        VersionRow version = key != null && key.matches("\\d{1,9}") ? versions.selectOne(Wrappers.<VersionRow>lambdaQuery()
                .eq(VersionRow::getSurveyId, survey.getId())
                .eq(VersionRow::getIsDraft, false)
                .eq(VersionRow::getNumber, Integer.parseInt(key))) : null;
        if (version == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "找不到版本“" + key + "”");
        }
        return version;
    }

    private VersionRef ref(VersionRow row) {
        if (Boolean.TRUE.equals(row.getIsDraft())) {
            return new VersionRef(DRAFT, "草稿", null, null);
        }
        long count = responses.selectCount(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getVersionId, row.getId())
                .eq(ResponseRow::getIsTest, false)
                .in(ResponseRow::getState, COLLECTED));
        return new VersionRef(String.valueOf(row.getNumber()), "v" + row.getNumber(), row.getNumber(), count);
    }

    private static DiffView view(VersionRef from, VersionRef to, VersionDiff.Result result) {
        VersionDiff.Level level = result.level();
        return new DiffView(from, to, level == null ? null : level.wire(), counts(result), changes(result, null));
    }

    private static ChangeView change(VersionDiff.Change change) {
        return new ChangeView(change.level().wire(), change.target(), change.id(), change.label(), change.kind(), change.summary(), change.reason(), change.details());
    }
}
