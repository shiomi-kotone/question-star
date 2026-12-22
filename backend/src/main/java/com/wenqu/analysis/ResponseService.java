package com.wenqu.analysis;

import com.wenqu.event.SurveyEvents;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.runtime.QualityGrade;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 答卷管理：RSP-01、02、03、05。（对应功能：RSP-04 答卷状态） */
@Service
public class ResponseService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final List<String> COLLECTED = List.of("submitted", "flagged");

    private final ResponseMapper responses;
    private final SurveyEvents events;
    private final VersionMapper versions;
    private final SurveyAccess access;
    private final JsonColumns json;

    public ResponseService(ResponseMapper responses, VersionMapper versions, SurveyAccess access, JsonColumns json, SurveyEvents events) {
        this.events = events;
        this.responses = responses;
        this.versions = versions;
        this.access = access;
        this.json = json;
    }

    public ResponsePage list(Long surveyId, String state, int page, int pageSize, String filterText) {
        access.active(surveyId);
        ResponseFilter filter = ResponseFilter.parse(filterText);
        int size = Math.clamp(pageSize, 1, MAX_PAGE_SIZE);
        int first = (Math.max(page, 1) - 1) * size;
        List<ResponseRow> rows;
        long total;
        if (filter.isEmpty()) {
            total = responses.selectCount(query(surveyId, state));
            rows = responses.selectList(query(surveyId, state).orderByDesc(ResponseRow::getId).last("limit " + first + ", " + size));
        } else {
            // 条件是表达式，只能在应用层求值，所以先取出再分页。
            List<ResponseRow> matched = matching(responses.selectList(query(surveyId, state).orderByDesc(ResponseRow::getId)), filter);
            total = matched.size();
            rows = matched.subList(Math.min(first, matched.size()), Math.min(first + size, matched.size()));
        }
        Map<Long, Integer> numbers = versionNumbers(rows);
        return new ResponsePage(rows.stream().map(row -> item(row, numbers)).toList(), total);
    }

    private LambdaQueryWrapper<ResponseRow> query(Long surveyId, String state) {
        return Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getSurveyId, surveyId)
                .eq(ResponseRow::getIsTest, false)
                .eq(state != null && !state.isBlank(), ResponseRow::getState, state);
    }

    private List<ResponseRow> matching(List<ResponseRow> rows, ResponseFilter filter) {
        Map<Long, Map<String, Object>> compiled = new HashMap<>();
        return rows.stream()
                .filter(row -> filter.matches(
                        compiled.computeIfAbsent(row.getVersionId(), id -> json.map(versions.selectById(id).getCompiled())),
                        json.map(row.getAnswers()), json.map(row.getComputed()), json.map(row.getHiddenFields())))
                .toList();
    }

    private Map<Long, Integer> versionNumbers(List<ResponseRow> rows) {
        Map<Long, Integer> numbers = new HashMap<>();
        if (!rows.isEmpty()) {
            versions.selectList(Wrappers.<VersionRow>lambdaQuery()
                            .select(VersionRow::getId, VersionRow::getNumber)
                            .in(VersionRow::getId, rows.stream().map(ResponseRow::getVersionId).distinct().toList()))
                    .forEach(version -> numbers.put(version.getId(), version.getNumber()));
        }
        return numbers;
    }

    private ResponseItem item(ResponseRow row, Map<Long, Integer> numbers) {
        List<Object> flags = json.list(row.getQualityFlags());
        return new ResponseItem(row.getId(), row.getState(), JsonColumns.instant(row.getSubmittedAt()), JsonColumns.instant(row.getStartedAt()),
                row.getDurationMs(), numbers.get(row.getVersionId()), flags, QualityGrade.of(flags), json.map(row.getAnswers()));
    }

    public ResponseDetail detail(Long id) {
        return toDetail(owned(id));
    }

    @Transactional
    public ResponseDetail invalidate(Long id) {
        ResponseRow row = owned(id);
        requireWritable(row);
        requireChanged(responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                .eq(ResponseRow::getId, id)
                .in(ResponseRow::getState, COLLECTED)
                .set(ResponseRow::getState, "invalid")), "只有已完成或可疑的答卷可以标记无效");
        events.publish(row.getSurveyId(), SurveyEvents.RESPONSE_INVALIDATED, Map.of("responseId", id));
        return toDetail(responses.selectById(id));
    }

    @Transactional
    public ResponseDetail restore(Long id) {
        ResponseRow row = owned(id);
        requireWritable(row);
        String state = json.list(row.getQualityFlags()).isEmpty() ? "submitted" : "flagged";
        requireChanged(responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                .eq(ResponseRow::getId, id)
                .eq(ResponseRow::getState, "invalid")
                .set(ResponseRow::getState, state)), "只有无效的答卷可以恢复");
        events.publish(row.getSurveyId(), SurveyEvents.RESPONSE_RESTORED, Map.of("responseId", id, "state", state));
        return toDetail(responses.selectById(id));
    }

    /** 一次最多处理的答卷数。 */
    public static final int MAX_BATCH = 500;

    /** changed 是状态真的变了的份数；skipped 是不属于这份问卷、是测试答卷或当前状态不能这样改的份数。 */
    public record BatchResult(int changed, int skipped) {}

    /**
     * RSP-06：批量标记无效或恢复。规则和单份相同（只有已完成、可疑的能标无效，只有无效的能恢复），
     * 不能改的跳过并计数，不让整批失败。不提供删除答卷：作废可以恢复，研究数据不在这里抹掉（彻底删除见 MGT-16）。
     */
    @Transactional
    public BatchResult batch(Long surveyId, String action, List<Long> ids) {
        SurveyRow survey = access.active(surveyId);
        if ("archived".equals(survey.getState())) {
            throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_INVALID_STATE", "已归档的问卷不能修改答卷");
        }
        boolean invalidate = "invalidate".equals(action);
        if (!invalidate && !"restore".equals(action)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "BATCH_INVALID", "操作只能是标记无效（invalidate）或恢复（restore）");
        }
        List<Long> unique = ids == null ? List.of() : ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (unique.isEmpty() || unique.size() > MAX_BATCH) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "BATCH_INVALID", "一次选 1～" + MAX_BATCH + " 份答卷");
        }
        int changed = 0;
        for (ResponseRow row : responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getSurveyId, surveyId)
                .eq(ResponseRow::getIsTest, false)
                .in(ResponseRow::getId, unique))) {
            String next = invalidate ? "invalid" : json.list(row.getQualityFlags()).isEmpty() ? "submitted" : "flagged";
            int updated = responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                    .eq(ResponseRow::getId, row.getId())
                    .in(ResponseRow::getState, invalidate ? COLLECTED : List.of("invalid"))
                    .set(ResponseRow::getState, next));
            if (updated > 0) {
                changed++;
                events.publish(surveyId, invalidate ? SurveyEvents.RESPONSE_INVALIDATED : SurveyEvents.RESPONSE_RESTORED,
                        invalidate ? Map.of("responseId", row.getId(), "batch", true) : Map.of("responseId", row.getId(), "state", next, "batch", true));
            }
        }
        return new BatchResult(changed, unique.size() - changed);
    }

    /** 状态图：已归档的问卷只读。 */
    private void requireWritable(ResponseRow row) {
        SurveyRow survey = access.active(row.getSurveyId());
        if ("archived".equals(survey.getState())) {
            throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_INVALID_STATE", "已归档的问卷不能修改答卷");
        }
    }

    private static void requireChanged(int updated, String message) {
        if (updated == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "RESPONSE_INVALID_STATE", message);
        }
    }

    private ResponseRow owned(Long id) {
        ResponseRow row = responses.selectById(id);
        if (row == null || Boolean.TRUE.equals(row.getIsTest())) {
            throw notFound();
        }
        try {
            access.active(row.getSurveyId());
        } catch (BusinessException e) {
            throw notFound();
        }
        return row;
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "RESPONSE_NOT_FOUND", "找不到这份答卷");
    }

    private ResponseDetail toDetail(ResponseRow row) {
        VersionRow version = versions.selectById(row.getVersionId());
        List<Object> flags = json.list(row.getQualityFlags());
        return new ResponseDetail(row.getId(), row.getState(), JsonColumns.instant(row.getSubmittedAt()), JsonColumns.instant(row.getStartedAt()),
                row.getDurationMs(), version.getNumber(), flags, QualityGrade.of(flags), json.map(row.getAnswers()),
                json.list(row.getPath()), json.map(row.getComputed()), json.map(row.getHiddenFields()), row.getEnding(), json.map(row.getAssignments()),
                json.map(version.getDefinition()));
    }

    public record ResponsePage(List<ResponseItem> items, long total) {}

    /** quality 是质量等级（SEC-07），由 flags 汇总。 */
    public record ResponseItem(Long id, String state, Instant submittedAt, Instant startedAt, Long durationMs, Integer versionNumber,
            List<Object> flags, QualityGrade.Grade quality, Map<String, Object> answers) {}

    /** definition 是答卷绑定的那一版问卷：题目改过以后，旧答卷仍按填写者当时看到的题干和选项显示（MGT-06）。 */
    public record ResponseDetail(Long id, String state, Instant submittedAt, Instant startedAt, Long durationMs, Integer versionNumber,
            List<Object> flags, QualityGrade.Grade quality, Map<String, Object> answers, List<Object> path, Map<String, Object> computed,
            Map<String, Object> hiddenFields, String ending, Map<String, Object> assignments, Map<String, Object> definition) {}
}
