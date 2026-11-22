package com.wenqu.fill;

import com.wenqu.core.echo.EchoBuilder;
import com.wenqu.core.result.ResultBuilder;
import java.util.Map;
import com.wenqu.event.SurveyEvents;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.runtime.DistributionAccess;
import com.wenqu.core.runtime.ReceiptCode;
import com.wenqu.core.runtime.ReceiptPolicy;
import com.wenqu.survey.PurgeService;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.DistributionMapper;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 回执码（FIL-14 续答和确认、FIL-15 撤回）。数据库只存哈希；码只在发放时返回一次。
 * 查询、续答、撤回都不需要登录，接口另有限流（ReceiptRateLimitInterceptor）。
 */
@Service
public class ReceiptService {

    private static final String IN_PROGRESS = "in_progress";
    private static final List<String> RECEIVED = List.of("submitted", "flagged", "invalid");
    private static final int MAX_ATTEMPTS = 5;

    private final SurveyMapper surveys;
    private final VersionMapper versions;
    private final DistributionMapper distributions;
    private final ResponseMapper responses;
    private final SurveyEvents events;
    private final JsonColumns json;
    private final DistributionGate gate;
    private final ResultService results;
    private final EchoService echoes;
    private final PurgeService purges;
    private final RandomGenerator random = new SecureRandom();

    public ReceiptService(SurveyMapper surveys, VersionMapper versions, DistributionMapper distributions, ResponseMapper responses, JsonColumns json,
                          DistributionGate gate, SurveyEvents events, ResultService results, EchoService echoes, PurgeService purges) {
        this.purges = purges;
        this.echoes = echoes;
        this.results = results;
        this.events = events;
        this.gate = gate;
        this.surveys = surveys;
        this.versions = versions;
        this.distributions = distributions;
        this.responses = responses;
        this.json = json;
    }

    public ReceiptPolicy policy(Long versionId) {
        VersionRow version = versions.selectById(versionId);
        return version == null ? ReceiptPolicy.DISABLED : ReceiptPolicy.of(json.map(version.getDefinition()));
    }

    /** 作答中换设备：生成新码替换旧哈希，旧码随即失效。 */
    @Transactional
    public Issued issueForSession(String sessionId) {
        ResponseRow row = responses.selectOne(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getClientToken, sessionId)
                .last("for update"));
        SurveyRow survey = row == null ? null : surveys.selectById(row.getSurveyId());
        if (survey == null || survey.getDeletedAt() != null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "找不到这次作答");
        }
        if (!policy(row.getVersionId()).enabled()) {
            throw new BusinessException(HttpStatus.CONFLICT, "RECEIPT_DISABLED", "这份问卷没有开启回执码");
        }
        if (!IN_PROGRESS.equals(row.getState())) {
            throw new BusinessException(HttpStatus.CONFLICT, "SESSION_CLOSED", "这次作答已经结束");
        }
        String code = assign(row.getId(), List.of(IN_PROGRESS));
        return new Issued(code);
    }

    /**
     * 提交时由 FillService 在同一个事务里调用。还没有码就发一个；已经有了（作答中换过设备）就不再发，
     * 前端用本地保存的码显示。返回 null 表示没有新码。
     */
    String issueOnSubmit(ResponseRow row, String state) {
        if (row.getReceiptHash() != null) {
            return null;
        }
        return assign(row.getId(), List.of(state));
    }

    /** 生成码并写入哈希。哈希撞上已有的就重试，最多 5 次。 */
    private String assign(Long responseId, List<String> expectedStates) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String code = ReceiptCode.generate(random);
            String hash = ReceiptCode.hash(code);
            if (responses.exists(Wrappers.<ResponseRow>lambdaQuery().eq(ResponseRow::getReceiptHash, hash))) {
                continue;
            }
            int updated = responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                    .eq(ResponseRow::getId, responseId)
                    .in(ResponseRow::getState, expectedStates)
                    .set(ResponseRow::getReceiptHash, hash));
            if (updated == 0) {
                throw new BusinessException(HttpStatus.CONFLICT, "SESSION_CLOSED", "这次作答已经结束");
            }
            return code;
        }
        throw new IllegalStateException("连续 " + MAX_ATTEMPTS + " 次生成的回执码都已存在");
    }

    public Lookup lookup(String code) {
        Found found = find(code, false);
        ResponseRow row = found.row();
        ReceiptPolicy policy = policy(row.getVersionId());
        boolean canResume = resumable(found);
        LocalDateTime deadline = policy.deadline(row.getSubmittedAt());
        boolean canWithdraw = policy.check(row.getState(), row.getSubmittedAt(), LocalDateTime.now()) == ReceiptPolicy.WithdrawCheck.OK;
        return new Lookup(found.survey().getTitle(), ReceiptPolicy.publicStatus(row.getState()), JsonColumns.instant(row.getSubmittedAt()),
                canResume, canResume ? found.distribution().getCode() : null,
                canWithdraw, RECEIVED.contains(row.getState()) ? JsonColumns.instant(deadline) : null,
                results.forResponse(row).orElse(null), echoes.forResponse(row).orElse(null));
    }

    /** 撤回：答案和所有能关联到人的字段一起清空，只留下“有一份答卷已撤回”。分组保留，保证分组人数的历史不变。 */
    @Transactional
    public Lookup withdraw(String code) {
        Found found = find(code, true);
        ResponseRow row = found.row();
        ReceiptPolicy.WithdrawCheck check = policy(row.getVersionId()).check(row.getState(), row.getSubmittedAt(), LocalDateTime.now());
        switch (check) {
            case OK -> {
            }
            case ALREADY_WITHDRAWN -> throw conflict("RECEIPT_ALREADY_WITHDRAWN", "这份答卷已经撤回了");
            case NOT_ALLOWED -> throw conflict("RECEIPT_WITHDRAW_NOT_ALLOWED", "这份问卷不允许撤回答卷");
            case EXPIRED -> throw conflict("RECEIPT_WITHDRAW_EXPIRED", "已经超过撤回期限");
            case NOT_SUBMITTED -> throw conflict("RECEIPT_NOT_SUBMITTED", "这份答卷还没有提交，不能撤回");
        }
        int updated = responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                .eq(ResponseRow::getId, row.getId())
                .in(ResponseRow::getState, RECEIVED)
                .set(ResponseRow::getState, "withdrawn")
                .set(ResponseRow::getAnswers, "{}")
                .set(ResponseRow::getComputed, null)
                .set(ResponseRow::getHiddenFields, null)
                .set(ResponseRow::getDeviceHash, null)
                .set(ResponseRow::getQualityFlags, null)
                .set(ResponseRow::getPath, null));
        if (updated == 0) {
            throw conflict("RECEIPT_ALREADY_WITHDRAWN", "这份答卷已经撤回了");
        }
        events.publish(row.getSurveyId(), SurveyEvents.RESPONSE_WITHDRAWN, Map.of("responseId", row.getId()));
        return lookup(code);
    }

    /** 换设备续答：只有作答中且问卷仍在收集时可以。 */
    public Resume resume(String code) {
        Found found = find(code, false);
        if (!resumable(found)) {
            throw new BusinessException(HttpStatus.CONFLICT, "RECEIPT_NOT_RESUMABLE", "这份答卷现在不能继续填写");
        }
        return new Resume(found.distribution().getCode(), found.row().getClientToken());
    }

    private boolean resumable(Found found) {
        return IN_PROGRESS.equals(found.row().getState()) && found.distribution() != null
                && gate.continuing(found.distribution(), found.survey()) == DistributionAccess.Status.OPEN;
    }

    private record Found(ResponseRow row, SurveyRow survey, DistributionRow distribution) {}

    /**
     * 格式不对、找不到、问卷在回收站，一律同样的 404，不让人借错误信息试探。
     * 问卷被彻底删除（MGT-16）时例外：持有回执码的人本来就有权知道，返回 410 和删除日期，明确告诉他答卷已经删了。
     */
    private Found find(String code, boolean lock) {
        Optional<String> canonical = ReceiptCode.normalize(code);
        if (canonical.isEmpty()) {
            throw notFound();
        }
        String hash = ReceiptCode.hash(canonical.get());
        List<ResponseRow> rows = responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getReceiptHash, hash)
                .last(lock ? "limit 2 for update" : "limit 2"));
        if (rows.isEmpty()) {
            purges.noticeForReceipt(hash).ifPresent(notice -> {
                throw new BusinessException(HttpStatus.GONE, "RECEIPT_PURGED", notice);
            });
        }
        if (rows.size() != 1) {
            throw notFound();
        }
        ResponseRow row = rows.get(0);
        SurveyRow survey = surveys.selectById(row.getSurveyId());
        if (survey == null || survey.getDeletedAt() != null) {
            throw notFound();
        }
        DistributionRow distribution = row.getDistributionId() == null ? null : distributions.selectById(row.getDistributionId());
        return new Found(row, survey, distribution);
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "RECEIPT_NOT_FOUND", "没有找到这个回执码，请检查是否抄错");
    }

    private static BusinessException conflict(String code, String message) {
        return new BusinessException(HttpStatus.CONFLICT, code, message);
    }

    public record Issued(String code) {}

    /** result：测评的结果页，凭回执码可以再看一次（PKG-06）；撤回后答案已清空，没有结果。 */
    public record Lookup(String surveyTitle, String status, Instant submittedAt, boolean canResume, String formCode,
                         boolean canWithdraw, Instant withdrawDeadline, ResultBuilder.Result result, EchoBuilder.Echo echo) {}

    public record Resume(String formCode, String sessionId) {}
}
