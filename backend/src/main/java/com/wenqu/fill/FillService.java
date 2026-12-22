package com.wenqu.fill;

import com.wenqu.core.echo.EchoBuilder;
import com.wenqu.core.result.ResultBuilder;
import com.wenqu.event.SurveyEvents;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.ai.InterviewService;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.runtime.AccessPassword;
import com.wenqu.core.runtime.AnswerValidator;
import com.wenqu.core.runtime.DistributionAccess.Status;
import com.wenqu.core.runtime.DistributionAccess;
import com.wenqu.core.runtime.InviteProgress;
import com.wenqu.core.runtime.QuotaCheck;
import com.wenqu.core.runtime.ResponseScope;
import com.wenqu.distribution.QuotaService;
import com.wenqu.distribution.RosterService;
import com.wenqu.core.runtime.ContradictionCheck;
import com.wenqu.core.runtime.QualityChecker;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.runtime.RandomAssigner;
import com.wenqu.core.runtime.SurveyWalker;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.core.survey.TimingModel;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.DistributionMapper;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 填写端：FIL-05、06、07、14、15，LOG-15，SEC-03～05、SEC-12，DST-04～08。前端传来的内容一律按发布快照重放后才保存。
 *
 * <p>投放规则（DST）：打开链接和开始新的作答检查全部规则（时间、暂停、上限、密码、按设备限制）；
 * 续答已有会话不再检查；提交时只检查这个投放没有暂停、关闭、截止（问卷整体暂停时已经开始的会话仍能提交，是原有行为）。
 * 回收上限不在提交时检查：开始作答时已经检查过，已经在填的人不能白填，所以最终回收数可能略超上限。
 * <p>对应功能：DST-09 URL 参数、QT-24 隐藏字段、ACC-05 填写者身份认证。
 */
@Service
public class FillService {

    private static final String IN_PROGRESS = "in_progress";
    private static final String ABANDONED = "abandoned";
    private static final List<String> NOT_COUNTED = List.of(ABANDONED, "invalid", "withdrawn");
    private static final List<String> COLLECTED = List.of("submitted", "flagged");

    private final SurveyMapper surveys;
    private final VersionMapper versions;
    private final DistributionMapper distributions;
    private final ResponseMapper responses;
    private final JsonColumns json;
    private final AnswerValidator validator;
    private final QualityChecker quality;
    private final ReceiptService receipts;
    private final DistributionGate gate;
    private final InterviewService interviews;
    private final ResultService results;
    private final EchoService echoes;
    private final SurveyEvents events;
    private final ScaleCatalog scales;
    private final QuotaService quotas;
    private final RosterService rosters;

    public FillService(SurveyMapper surveys, VersionMapper versions, DistributionMapper distributions, ResponseMapper responses, JsonColumns json,
                       ReceiptService receipts, DistributionGate gate, InterviewService interviews, SurveyEvents events, ResultService results, EchoService echoes,
                       ScaleCatalog scales, QuotaService quotas, RosterService rosters) {
        this.quotas = quotas;
        this.rosters = rosters;
        this.scales = scales;
        this.echoes = echoes;
        this.results = results;
        this.events = events;
        this.interviews = interviews;
        this.receipts = receipts;
        this.gate = gate;
        this.surveys = surveys;
        this.versions = versions;
        this.distributions = distributions;
        this.responses = responses;
        this.json = json;
        QuestionTypes types = CompileOptions.defaults().types();
        this.validator = new AnswerValidator(types);
        this.quality = new QualityChecker(types, TimingModel.DEFAULT);
    }

    public PublicForm form(String code, String passToken) {
        return form(code, passToken, null);
    }

    /**
     * 不是 open 时只返回标题和起止时间，不返回问卷内容；设了密码的链接在验证前也一样。
     * 名单链接（DST-12）要带个人码，第一次打开时在名单上记“打开过”。
     */
    public PublicForm form(String code, String passToken, String inviteCode) {
        return form(code, passToken, inviteCode, null);
    }

    /**
     * sessionToken：这台设备上已有的会话（断点续答、凭回执码换设备）。它属于这个投放、还在作答中时，
     * 按“已经在填的人”的规则判断（DistributionAccess.continuing），不再看上限、个人码和密码，
     * 否则名单链接凭回执码续答、收满或设了密码的链接续答都会被挡在门外。
     * <p>续答时返回答卷绑定的版本，不是当前发布的版本：作者中途改版以后，题目、路径和提交时的校验要用同一版（MGT-06）。
     */
    public PublicForm form(String code, String passToken, String inviteCode, String sessionToken) {
        Target target = target(code);
        DistributionRow d = target.distribution();
        boolean roster = RosterService.ROSTER.equals(d.getChannel());
        RosterService.Invitee invitee = roster ? rosters.byCode(d.getId(), inviteCode) : null;
        ResponseRow session = sessionToken == null || sessionToken.isBlank() ? null : byToken(sessionToken);
        boolean continuing = session != null && d.getId().equals(session.getDistributionId()) && IN_PROGRESS.equals(session.getState());
        String status = (continuing ? gate.continuing(d, target.survey()) : gate.entry(d, target.survey(), passToken, inviteState(roster, invitee))).wire();
        Instant opensAt = JsonColumns.instant(d.getOpensAt());
        Instant closesAt = JsonColumns.instant(d.getClosesAt());
        if (!"open".equals(status)) {
            return new PublicForm(status, target.survey().getTitle(), null, null, null, opensAt, closesAt, false, null, null);
        }
        VersionRow version = versions.selectById(continuing ? session.getVersionId() : target.survey().getPublishedVersionId());
        Map<String, Object> definition = json.map(version.getDefinition());
        Map<String, Object> compiled = json.map(version.getCompiled());
        boolean interviewEnabled = interviews.available(definition);
        boolean anonymous = rosters.anonymous(version);
        if (invitee != null) {
            rosters.markOpened(invitee, anonymous, gate.now());
        }
        return new PublicForm(status, target.survey().getTitle(), version.getId(),
                FormSanitizer.forRespondent(definition), compiled, opensAt, closesAt, interviewEnabled,
                quotas.checkpoint(target.survey().getId(), compiled), roster ? (anonymous ? "anonymous" : "linked") : null);
    }

    /** 公开链接不看个人码；名单链接按名单上的记录判断。 */
    private static DistributionAccess.Invite inviteState(boolean roster, RosterService.Invitee invitee) {
        if (!roster) {
            return DistributionAccess.Invite.NOT_REQUIRED;
        }
        return InviteProgress.access(invitee != null, invitee == null ? null : invitee.revokedAt(), invitee == null ? null : invitee.finishedAt());
    }

    /** DST-07：密码正确时发短期通行令牌。这个接口按 IP 限流，见 PublicWebConfig。 */
    public Verified verify(String code, String password) {
        DistributionRow d = target(code).distribution();
        if (d.getPasswordHash() == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "PASSWORD_NOT_REQUIRED", "这个链接不需要密码");
        }
        if (!AccessPassword.matches(password, d.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "PASSWORD_WRONG", "密码不对，请再试一次");
        }
        DistributionGate.Pass pass = gate.issuePass(d);
        return new Verified(pass.token(), pass.expiresAt());
    }

    private record Target(DistributionRow distribution, SurveyRow survey) {}

    private Target target(String code) {
        DistributionRow distribution = distributions.selectOne(Wrappers.<DistributionRow>lambdaQuery().eq(DistributionRow::getCode, code));
        SurveyRow survey = distribution == null ? null : surveys.selectById(distribution.getSurveyId());
        if (survey == null || survey.getDeletedAt() != null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "FORM_NOT_FOUND", "找不到这份问卷");
        }
        return new Target(distribution, survey);
    }

    /** 填写端拒绝新的作答或提交时的错误。details 里带上状态，前端按它显示文案。 */
    static BusinessException closed(Status status) {
        if (status == Status.PASSWORD_REQUIRED) {
            return new BusinessException(HttpStatus.FORBIDDEN, "PASSWORD_REQUIRED", "请先输入访问密码");
        }
        String message = switch (status) {
            case INVITE_REQUIRED -> "这份问卷只请名单里的人填写，请打开发给你的个人链接";
            case INVITE_USED -> "你已经填过这份问卷了，感谢参与";
            case NOT_PUBLISHED -> "这份问卷还没有发布";
            case NOT_STARTED -> "这份问卷还没有开始收集";
            case FULL -> "这份问卷已经收满了，感谢关注";
            case PAUSED -> "这份问卷暂停收集了，请稍后再来";
            default -> "这份问卷已经结束收集";
        };
        return new BusinessException(HttpStatus.CONFLICT, "FORM_CLOSED", message, List.of(Map.of("status", status.wire())));
    }

    @Transactional(noRollbackFor = QuotaFullException.class)
    public SessionView start(String code, String clientToken, Map<String, Object> hidden, String deviceId, String passToken) {
        return start(code, clientToken, hidden, deviceId, passToken, null);
    }

    /** 入口被配额筛掉时抛 QuotaFullException，事务不回滚：筛掉的记录和名单状态要留下（DST-10）。 */
    @Transactional(noRollbackFor = QuotaFullException.class)
    public SessionView start(String code, String clientToken, Map<String, Object> hidden, String deviceId, String passToken, String inviteCode) {
        Target target = target(code);
        ResponseRow existing = byToken(clientToken);
        if (existing != null && ABANDONED.equals(existing.getState()) && existing.getScreenedBy() != null) {
            // 同一个令牌重试：上次已经因名额已满结束。
            throw new QuotaFullException();
        }
        if (existing != null) {
            // 续答已有会话：不受回收上限和密码限制。
            return resume(existing, target);
        }
        boolean roster = RosterService.ROSTER.equals(target.distribution().getChannel());
        RosterService.Invitee invitee = roster ? rosters.byCode(target.distribution().getId(), inviteCode) : null;
        Status status = gate.entry(target.distribution(), target.survey(), passToken, inviteState(roster, invitee));
        if (status != Status.OPEN) {
            throw closed(status);
        }
        if (invitee != null) {
            // 一人一码：这个人在别的设备上开始过，就接着那一份填。
            String open = rosters.openSession(invitee.id());
            if (open != null) {
                return view(byToken(open));
            }
        }
        Long surveyId = target.survey().getId();
        VersionRow version = versions.selectById(target.survey().getPublishedVersionId());
        Map<String, Object> definition = json.map(version.getDefinition());
        Map<String, Object> compiled = json.map(version.getCompiled());
        String deviceHash = deviceHash(definition, surveyId, deviceId);
        if (alreadySubmittedHere(target.distribution(), deviceHash)) {
            throw new BusinessException(HttpStatus.CONFLICT, "ALREADY_SUBMITTED", "这台设备已经提交过这份问卷了，感谢参与");
        }
        boolean anonymous = rosters.anonymous(version);
        // 匿名问卷只带进名单里至少 MIN_GROUP 人共有的取值，像学号这样一人一个的值不进答卷，免得凭它认出是谁（DST-11）。
        Map<String, Object> inviteValues = invitee == null ? Map.of()
                : anonymous ? rosters.sharedAttributes(invitee, RosterService.MIN_GROUP) : invitee.attributes();
        Map<String, Object> hiddenValues = declaredHidden(definition, hidden, inviteValues, target.distribution().getName());
        // 配额（DST-10）：开始时只判断全部用隐藏字段（比如来源）的条件，用到题目的等答了再判断。
        Set<String> hiddenNames = hiddenFieldNames(compiled);
        QuotaCheck.Decision quota = QuotaCheck.decide(quotas.forFilling(surveyId), ResponseScope.of(compiled, Map.of(), Map.of(), hiddenValues), List.of(),
                hiddenNames::contains);
        if (quota.screened()) {
            screenAtEntry(target, version, invitee, anonymous, clientToken, quota.screenedBy());
            throw new QuotaFullException();
        }

        ResponseRow row = new ResponseRow();
        row.setSurveyId(surveyId);
        row.setVersionId(version.getId());
        row.setDistributionId(target.distribution().getId());
        row.setInviteeId(invitee == null ? null : invitee.id());
        row.setQuotaAdmitted(quota.admitted().isEmpty() ? null : json.write(quota.admitted()));
        row.setClientToken(clientToken);
        row.setState(IN_PROGRESS);
        row.setIsTest(false);
        row.setAnswers("{}");
        // 只定下打乱顺序；分组留到填写者走到随机分组时再分配（assign），没走到的人不占名额（LOG-15）。
        row.setAssignments(json.write(new RandomAssigner(new SecureRandom()).assignShuffles(compiled)));
        row.setHiddenFields(json.write(hiddenValues));
        row.setDeviceHash(deviceHash);
        try {
            responses.insert(row);
        } catch (DuplicateKeyException e) {
            // 同一个 token 的并发请求，用先写入的那一份。普通读取在可重复读下可能还看不到它，用加锁读取拿最新的。
            ResponseRow winner = responses.selectOne(Wrappers.<ResponseRow>lambdaQuery()
                    .eq(ResponseRow::getClientToken, clientToken)
                    .last("for share"));
            if (winner == null) {
                throw new BusinessException(HttpStatus.CONFLICT, "SESSION_CONFLICT", "网络有点忙，请再点一次开始");
            }
            return resume(winner, target);
        }
        if (invitee != null) {
            rosters.markStarted(invitee, anonymous, gate.now());
        }
        return view(row);
    }

    static BusinessException quotaFull() {
        return new QuotaFullException();
    }

    @SuppressWarnings("unchecked")
    private static Set<String> hiddenFieldNames(Map<String, Object> compiled) {
        Set<String> names = new java.util.HashSet<>();
        ((Map<String, Map<String, Object>>) compiled.getOrDefault("symbols", Map.of())).forEach((name, symbol) -> {
            if ("hidden".equals(symbol.get("kind"))) {
                names.add(name);
            }
        });
        return names;
    }

    /**
     * 入口就被配额筛掉：留一条最小的记录（不含答案、隐藏字段和设备标识，只有配额），概览、水流图和渠道对比才算得到这个人；
     * 名单链接的人记为已完成，不能再进来，也不会再被提醒。匿名问卷不在记录上留名单关联。
     */
    private void screenAtEntry(Target target, VersionRow version, RosterService.Invitee invitee, boolean anonymous, String clientToken,
                               QuotaCheck.Quota quota) {
        ResponseRow row = new ResponseRow();
        row.setSurveyId(target.survey().getId());
        row.setVersionId(version.getId());
        row.setDistributionId(target.distribution().getId());
        row.setInviteeId(invitee == null || anonymous ? null : invitee.id());
        row.setClientToken(clientToken);
        row.setState(ABANDONED);
        row.setIsTest(false);
        row.setAnswers("{}");
        row.setAssignments("{}");
        row.setScreenedBy(quota.id());
        try {
            responses.insert(row);
        } catch (DuplicateKeyException e) {
            // 同一个令牌的并发请求已经记过了。
        }
        if (invitee != null) {
            rosters.markFinished(invitee.id(), anonymous, "screened", gate.now());
        }
    }

    /** screened 为 true 时这次作答已经结束（名额已满），答案不保留。 */
    public record QuotaResult(boolean screened, String message) {}

    /**
     * 配额（DST-10）：填写端翻过有配额题的页之前来问。answers 是当前的答案，只用来判断，不保存。
     * 落进已满的配额就结束这次作答；落进没满的配额就记下“已放行”，之后不再因为它被拦。
     */
    @Transactional
    public QuotaResult checkQuota(String sessionId, Map<String, Object> answers) {
        ResponseRow row = requireSession(responses.selectOne(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getClientToken, sessionId)
                .last("for update")));
        if (!IN_PROGRESS.equals(row.getState())) {
            throw new BusinessException(HttpStatus.CONFLICT, "SESSION_CLOSED", "这次作答已经结束");
        }
        VersionRow version = versions.selectById(row.getVersionId());
        Map<String, Object> compiled = json.map(version.getCompiled());
        SurveyWalker.Result walk = SurveyWalker.walk(compiled, new SurveyWalker.Input(answers, json.map(row.getHiddenFields()),
                json.map(row.getAssignments())), true);
        // 翻页时只判断用到的变量都有值的配额；还没答、跳过的题留到提交时按最终答案判断。
        Map<String, Object> values = walk.values();
        QuotaCheck.Decision decision = QuotaCheck.decide(quotas.forFilling(row.getSurveyId()), values, admitted(row),
                name -> values.get(name) != null);
        if (decision.screened()) {
            saveScreened(row, decision.screenedBy(), walk.path(), null);
            return new QuotaResult(true, quotaFull().getMessage());
        }
        rememberAdmitted(row, decision);
        return new QuotaResult(false, null);
    }

    private List<Long> admitted(ResponseRow row) {
        if (row.getQuotaAdmitted() == null) {
            return List.of();
        }
        return json.list(row.getQuotaAdmitted()).stream().map(id -> ((Number) id).longValue()).toList();
    }

    private void rememberAdmitted(ResponseRow row, QuotaCheck.Decision decision) {
        if (!decision.admitted().equals(admitted(row))) {
            String admitted = json.write(decision.admitted());
            responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                    .eq(ResponseRow::getId, row.getId())
                    .set(ResponseRow::getQuotaAdmitted, admitted));
            row.setQuotaAdmitted(admitted);
        }
    }

    /** 名额已满：和不同意参与一样，答案、计算结果、隐藏字段、设备标识都不保留，只记下是哪个配额。 */
    private void saveScreened(ResponseRow row, QuotaCheck.Quota quota, List<String> path, Long durationMs) {
        responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                .eq(ResponseRow::getId, row.getId())
                .eq(ResponseRow::getState, IN_PROGRESS)
                .set(ResponseRow::getState, ABANDONED)
                .set(ResponseRow::getAnswers, "{}")
                .set(ResponseRow::getComputed, null)
                .set(ResponseRow::getHiddenFields, null)
                .set(ResponseRow::getDeviceHash, null)
                .set(ResponseRow::getReceiptHash, null)
                .set(ResponseRow::getPath, json.write(path))
                .set(ResponseRow::getEnding, null)
                .set(ResponseRow::getScreenedBy, quota.id())
                .set(ResponseRow::getDurationMs, durationMs));
        finishInvitee(row, "screened");
    }

    /**
     * 名单链接的人填完了（提交、不同意参与、名额已满都算）。匿名问卷：名单上只记到天、不记结局，
     * 并断开答卷和名单的关联，作者只能看到“谁填完了”，看不到哪份答卷是谁的。
     */
    private void finishInvitee(ResponseRow row, String outcome) {
        if (row.getInviteeId() == null) {
            return;
        }
        boolean anonymous = rosters.anonymous(versions.selectById(row.getVersionId()));
        // 锁住名单行再写：同一个人另一份会话已经交了（或已结束）时不覆盖它的结局，只关掉这一份的关联。
        if (rosters.forUpdate(row.getInviteeId()).finishedAt() == null) {
            rosters.markFinished(row.getInviteeId(), anonymous, outcome, gate.now());
        }
        if (anonymous) {
            responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                    .eq(ResponseRow::getId, row.getId())
                    .set(ResponseRow::getInviteeId, null));
        }
    }

    /** 一人一次：同一个人在两台设备上各开了一份，先交的算数。 */
    private void requireInviteOpen(ResponseRow row) {
        if (row.getInviteeId() == null) {
            return;
        }
        RosterService.Invitee invitee = rosters.forUpdate(row.getInviteeId());
        if (invitee.finishedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVITE_USED", "这个个人链接已经提交过了，感谢参与");
        }
    }

    /**
     * DST-08 按设备限制：同一个投放里，这台设备已经有已提交或可疑的答卷。
     * 匿名问卷不记录设备（deviceHash 为空），没传设备标记时也无法判断，这两种情况放行；作者端已禁止匿名问卷选按设备限制。
     */
    private boolean alreadySubmittedHere(DistributionRow distribution, String deviceHash) {
        return "device".equals(distribution.getRepeatLimit()) && deviceHash != null
                && responses.exists(Wrappers.<ResponseRow>lambdaQuery()
                        .eq(ResponseRow::getDistributionId, distribution.getId())
                        .eq(ResponseRow::getDeviceHash, deviceHash)
                        .eq(ResponseRow::getIsTest, false)
                        .in(ResponseRow::getState, COLLECTED));
    }

    private SessionView resume(ResponseRow existing, Target target) {
        if (!existing.getSurveyId().equals(target.survey().getId())) {
            throw new BusinessException(HttpStatus.CONFLICT, "CLIENT_TOKEN_CONFLICT", "这个会话属于另一份问卷");
        }
        return view(existing);
    }

    /** 按需读取一次当前版本的分组人数。shuffle 和按权重分组用不到。 */
    private final class VersionCounts implements RandomAssigner.Counts {
        private final Long versionId;
        private Map<String, Map<String, Long>> counts;

        VersionCounts(Long versionId) {
            this.versionId = versionId;
        }

        @Override
        public long of(String randomizerId, String armValue) {
            if (counts == null) {
                counts = load();
            }
            return counts.getOrDefault(randomizerId, Map.of()).getOrDefault(armValue, 0L);
        }

        private Map<String, Map<String, Long>> load() {
            Map<String, Map<String, Long>> result = new HashMap<>();
            responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                            .select(ResponseRow::getAssignments)
                            .eq(ResponseRow::getVersionId, versionId)
                            .notIn(ResponseRow::getState, NOT_COUNTED))
                    .forEach(row -> json.map(row.getAssignments()).forEach((id, arm) -> {
                        if (arm instanceof String value) {
                            result.computeIfAbsent(id, key -> new HashMap<>()).merge(value, 1L, Long::sum);
                        }
                    }));
            return result;
        }
    }

    /**
     * 只留下问卷声明过的字段。没传时写入默认值，和重放时看到的取值一致。按字段的来源取值：
     * url 来自链接参数；invite 来自名单上这个人的同名列（DST-11），不信链接参数；distribution 是投放链接的名称。
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> declaredHidden(Map<String, Object> definition, Map<String, Object> given, Map<String, Object> invite,
                                                      String distributionName) {
        Map<String, Object> kept = new LinkedHashMap<>();
        if (definition.get("hiddenFields") instanceof List<?> fields) {
            for (Object element : fields) {
                Map<String, Object> field = (Map<String, Object>) element;
                String name = (String) field.get("name");
                Object source = field.get("source");
                Object value = "invite".equals(source) ? invite.get(name)
                        : "distribution".equals(source) ? distributionName
                        : given == null ? null : given.get(name);
                if (!(value instanceof String || value instanceof Number || value instanceof Boolean)) {
                    value = field.get("default");
                }
                if (value != null) {
                    kept.put(name, value);
                }
            }
        }
        return kept;
    }

    private static String deviceHash(Map<String, Object> definition, Long surveyId, String deviceId) {
        boolean anonymous = definition.get("settings") instanceof Map<?, ?> settings && "anonymous".equals(settings.get("anonymity"));
        if (anonymous || deviceId == null || deviceId.isEmpty()) {
            return null;
        }
        return sha256(surveyId + ":" + deviceId);
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JDK 缺少 SHA-256", e);
        }
    }

    public SessionView session(String sessionId) {
        return view(requireSession(byToken(sessionId)));
    }

    @Transactional
    public void autosave(String sessionId, Map<String, Object> answers) {
        requireSession(byToken(sessionId));
        int updated = responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                .eq(ResponseRow::getClientToken, sessionId)
                .eq(ResponseRow::getState, IN_PROGRESS)
                .set(ResponseRow::getAnswers, json.write(answers)));
        if (updated == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "SESSION_CLOSED", "这次作答已经结束");
        }
    }

    /**
     * 填写者走到随机分组时分配（LOG-15）。answers 是填写端当前的答案，只用来判断走到了哪里，不保存；
     * 已经分配的不再改。连着走到几个随机分组（比如一组的开头又是随机分组）时一次分完。
     */
    @Transactional
    public Map<String, Object> assign(String sessionId, Map<String, Object> answers) {
        ResponseRow row = requireSession(responses.selectOne(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getClientToken, sessionId)
                .last("for update")));
        if (!IN_PROGRESS.equals(row.getState())) {
            throw new BusinessException(HttpStatus.CONFLICT, "SESSION_CLOSED", "这次作答已经结束");
        }
        VersionRow version = versions.selectById(row.getVersionId());
        return resolvePending(row, json.map(version.getCompiled()), answers);
    }

    /** 按当前答案走，遇到还没分配的随机分组就分配，直到走得过去。分配结果写回这份答卷。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> resolvePending(ResponseRow row, Map<String, Object> compiled, Map<String, Object> answers) {
        Map<String, Object> assignments = new LinkedHashMap<>(json.map(row.getAssignments()));
        Map<String, Object> hidden = json.map(row.getHiddenFields());
        RandomAssigner assigner = new RandomAssigner(new SecureRandom());
        VersionCounts counts = new VersionCounts(row.getVersionId());
        int limit = ((Map<String, Object>) compiled.get("nodes")).size();
        boolean changed = false;
        for (int round = 0; round < limit; round++) {
            String pending = SurveyWalker.walk(compiled, new SurveyWalker.Input(answers, hidden, assignments), true).pending();
            if (pending == null) {
                break;
            }
            assignments.put(pending, assigner.assignOne(compiled, pending, counts));
            changed = true;
        }
        if (changed) {
            responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                    .eq(ResponseRow::getId, row.getId())
                    .set(ResponseRow::getAssignments, json.write(assignments)));
            row.setAssignments(json.write(assignments));
        }
        return assignments;
    }

    /** SEC-02：人机验证的签名密钥，每次启动随机生成；重启后旧题目作废，填写端会重新领一道。 */
    private final byte[] humanCheckKey = randomKey();
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        return key;
    }

    /** required 为 false 时不用验证，challenge 为 null。 */
    public record HumanChallenge(boolean required, String challenge, int difficulty) {}

    /** SEC-02：给这个会话发一道工作量证明题；问卷没开人机验证时返回 required = false。 */
    public HumanChallenge challenge(String sessionId) {
        ResponseRow row = requireSession(responses.selectOne(Wrappers.<ResponseRow>lambdaQuery().eq(ResponseRow::getClientToken, sessionId)));
        if (!humanCheckRequired(versions.selectById(row.getVersionId()))) {
            return new HumanChallenge(false, null, 0);
        }
        return new HumanChallenge(true, com.wenqu.core.runtime.ProofOfWork.issue(humanCheckKey, sessionId, java.time.Instant.now(),
                com.wenqu.core.runtime.ProofOfWork.DEFAULT_DIFFICULTY, RANDOM), com.wenqu.core.runtime.ProofOfWork.DEFAULT_DIFFICULTY);
    }

    private boolean humanCheckRequired(VersionRow version) {
        return json.map(version.getDefinition()).get("settings") instanceof Map<?, ?> settings && Boolean.TRUE.equals(settings.get("humanCheck"));
    }

    private void requireHuman(String sessionId, VersionRow version, String challenge, String nonce) {
        if (!humanCheckRequired(version)) {
            return;
        }
        com.wenqu.core.runtime.ProofOfWork.Verdict verdict = com.wenqu.core.runtime.ProofOfWork.verify(humanCheckKey, sessionId, challenge, nonce, java.time.Instant.now());
        if (verdict != com.wenqu.core.runtime.ProofOfWork.Verdict.OK) {
            String message = verdict == com.wenqu.core.runtime.ProofOfWork.Verdict.EXPIRED || verdict == com.wenqu.core.runtime.ProofOfWork.Verdict.BAD_SIGNATURE
                    ? "人机验证已过期，页面会重新验证后再提交" : "没有通过人机验证，请刷新页面后再提交";
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "HUMAN_CHECK_FAILED", message);
        }
    }

    @Transactional
    public SubmitResult submit(String sessionId, Map<String, Object> answers, List<String> path, Long durationMs) {
        return submit(sessionId, answers, path, durationMs, null, null);
    }

    @Transactional
    public SubmitResult submit(String sessionId, Map<String, Object> answers, List<String> path, Long durationMs, String challenge, String nonce) {
        // 锁住这一行，并发的重复提交排队后会读到第一次的结果（FIL-06）。
        ResponseRow row = requireSession(responses.selectOne(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getClientToken, sessionId)
                .last("for update")));
        if (!IN_PROGRESS.equals(row.getState())) {
            // 网络重试的重复提交：返回第一次的结果，结果页照样给。
            return new SubmitResult(row.getEnding(), row.getState(), null, row.getReceiptHash() != null, results.forResponse(row).orElse(null),
                    echoes.forResponse(row).orElse(null), row.getScreenedBy() != null);
        }
        requireCollecting(row);
        requireInviteOpen(row);
        VersionRow version = versions.selectById(row.getVersionId());
        requireHuman(sessionId, version, challenge, nonce);
        Map<String, Object> compiled = json.map(version.getCompiled());
        SurveyDefinition survey = SurveyReader.read(json.map(version.getDefinition()));

        // 填写端正常会在走到随机分组时先请求分配；没请求过的（比如直接调接口）在这里补上。
        Map<String, Object> assignments = resolvePending(row, compiled, answers);
        SurveyWalker.Result walk = SurveyWalker.walk(compiled, new SurveyWalker.Input(answers, json.map(row.getHiddenFields()), assignments));
        if (!walk.finished()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "ANSWER_INVALID", "问卷还没有填完");
        }
        if (path != null && !path.equals(walk.path())) {
            throw new BusinessException(HttpStatus.CONFLICT, "LOGIC_MISMATCH", "提交的路径和问卷逻辑不一致，请刷新后重试");
        }
        AnswerValidator.Result checked = validator.validate(survey, compiled, walk, answers);
        if (!checked.valid()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "ANSWER_INVALID", "有 " + checked.problems().size() + " 道题需要修改", checked.problems());
        }
        if (declinedConsent(survey, walk)) {
            return saveDeclined(row, walk, durationMs);
        }
        // AI-13：访谈题里的追问必须是服务端发出过的，核对签名后去掉签名再保存。
        List<AnswerValidator.Problem> forged = interviews.unverified(sessionId, survey, checked.cleaned());
        if (!forged.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "ANSWER_INVALID", "有 " + forged.size() + " 道题需要修改", forged);
        }
        // DST-10：作答中放行过的配额不再拦；没问过的（配额题在最后一页、直接调接口）在这里判断。
        QuotaCheck.Decision quota = QuotaCheck.decide(quotas.forFilling(row.getSurveyId()), walk.values(), admitted(row));
        if (quota.screened()) {
            saveScreened(row, quota.screenedBy(), walk.path(), durationMs);
            return new SubmitResult(null, ABANDONED, null, false, null, null, true);
        }
        SubmitResult result = saveCompleted(row, survey, walk, interviews.forStorage(survey, checked.cleaned()), durationMs);
        quotas.addMembers(row.getId(), quota.matched());
        return result;
    }

    /**
     * 提交时只看这个投放有没有暂停、关闭、截止；不看回收上限（见类注释）。
     * 问卷整体暂停或结束时已经开始的会话仍能提交，这是原有行为。答案已经暂存，投放恢复后可以接着提交。
     */
    private void requireCollecting(ResponseRow row) {
        if (row.getDistributionId() == null) {
            return;
        }
        DistributionRow distribution = distributions.selectById(row.getDistributionId());
        SurveyRow survey = surveys.selectById(row.getSurveyId());
        Status status = gate.submission(distribution, survey);
        if (status != Status.OPEN) {
            BusinessException closed = closed(status);
            throw new BusinessException(closed.status(), "FORM_CLOSED", closed.getMessage() + "，答案已经暂存", closed.details());
        }
    }

    private static boolean declinedConsent(SurveyDefinition survey, SurveyWalker.Result walk) {
        Map<String, Item> items = new HashMap<>();
        survey.blocks().forEach(block -> block.items().forEach(item -> items.put(item.id(), item)));
        return walk.items().stream()
                .map(visible -> items.get(visible.id()))
                .anyMatch(item -> "consent".equals(item.type()) && Boolean.FALSE.equals(walk.values().get(item.code())));
    }

    /** 不同意参与的人，答案、计算结果、隐藏字段和设备标识都不保留，这是对填写者的承诺。 */
    private SubmitResult saveDeclined(ResponseRow row, SurveyWalker.Result walk, Long durationMs) {
        responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                .eq(ResponseRow::getId, row.getId())
                .eq(ResponseRow::getState, IN_PROGRESS)
                .set(ResponseRow::getState, ABANDONED)
                .set(ResponseRow::getAnswers, "{}")
                .set(ResponseRow::getComputed, null)
                .set(ResponseRow::getHiddenFields, null)
                .set(ResponseRow::getDeviceHash, null)
                .set(ResponseRow::getReceiptHash, null)
                .set(ResponseRow::getPath, json.write(walk.path()))
                .set(ResponseRow::getEnding, walk.ending())
                .set(ResponseRow::getDurationMs, durationMs));
        events.publish(row.getSurveyId(), SurveyEvents.RESPONSE_DECLINED, Map.of("responseId", row.getId()));
        finishInvitee(row, "declined");
        return new SubmitResult(walk.ending(), ABANDONED, null, false, null, null, false);
    }

    /** 发布时编译报告里核对为完整原题的量表（SCL-05），反向题矛盾（SEC-06）只看这些。 */
    @SuppressWarnings("unchecked")
    private List<ScaleDefinition> intactScales(Long versionId) {
        VersionRow version = versions.selectById(versionId);
        if (version == null || version.getCheckReport() == null) {
            return List.of();
        }
        List<ScaleDefinition> intact = new ArrayList<>();
        for (Object use : (List<Object>) json.map(version.getCheckReport()).getOrDefault("scales", List.of())) {
            if (use instanceof Map<?, ?> map && "intact".equals(map.get("status"))) {
                scales.find(String.valueOf(map.get("scaleId")), String.valueOf(map.get("version"))).ifPresent(intact::add);
            }
        }
        return intact;
    }

    private SubmitResult saveCompleted(ResponseRow row, SurveyDefinition survey, SurveyWalker.Result walk, Map<String, Object> cleaned, Long durationMs) {
        List<QualityChecker.Flag> flags = new ArrayList<>(quality.check(survey, walk, cleaned, durationMs));
        flags.addAll(ContradictionCheck.check(survey, intactScales(row.getVersionId()), cleaned));
        if (repeatedDevice(row)) {
            flags.add(new QualityChecker.Flag("SEC-12", "同一设备已经提交过答卷"));
        }
        String state = flags.isEmpty() ? "submitted" : "flagged";
        responses.update(Wrappers.<ResponseRow>lambdaUpdate()
                .eq(ResponseRow::getId, row.getId())
                .eq(ResponseRow::getState, IN_PROGRESS)
                .set(ResponseRow::getState, state)
                .set(ResponseRow::getAnswers, json.write(cleaned))
                .set(ResponseRow::getComputed, json.write(walk.computed()))
                .set(ResponseRow::getPath, json.write(walk.path()))
                .set(ResponseRow::getEnding, walk.ending())
                .set(ResponseRow::getDurationMs, durationMs)
                .set(ResponseRow::getQualityFlags, json.write(flags))
                .set(ResponseRow::getSubmittedAt, LocalDateTime.now()));
        events.publish(row.getSurveyId(), SurveyEvents.RESPONSE_SUBMITTED, Map.of("responseId", row.getId(), "state", state));
        announceIfFull(row);
        finishInvitee(row, "submitted");
        // 结果页（PKG-06）按刚保存的答案和计算结果算。
        ResponseRow saved = responses.selectById(row.getId());
        ResultBuilder.Result result = results.forResponse(saved).orElse(null);
        // 回声（FIL-16）：同辈的汇总，算上刚提交的这一份。
        EchoBuilder.Echo echo = echoes.forResponse(saved).orElse(null);
        if (!receipts.policy(row.getVersionId()).enabled()) {
            return new SubmitResult(walk.ending(), state, null, false, result, echo, false);
        }
        // FIL-14：作答中已经领过码的不再发新码，免得填写者手里的码失效。
        return new SubmitResult(walk.ending(), state, receipts.issueOnSubmit(row, state), true, result, echo, false);
    }

    /** 投放的回收数刚好到达上限时发一次“投放已收满”（EXT-05 的“配额满”）。 */
    private void announceIfFull(ResponseRow row) {
        if (row.getDistributionId() == null) {
            return;
        }
        DistributionRow distribution = distributions.selectById(row.getDistributionId());
        if (distribution == null || distribution.getMaxResponses() == null) {
            return;
        }
        // 和填写入口判断“收满”用同一个计数。
        if (gate.collected(distribution.getId()) == distribution.getMaxResponses()) {
            events.publish(row.getSurveyId(), SurveyEvents.DISTRIBUTION_FULL, null,
                    Map.of("distributionId", distribution.getId(), "name", distribution.getName(), "maxResponses", distribution.getMaxResponses()));
        }
    }

    private boolean repeatedDevice(ResponseRow row) {
        return row.getDeviceHash() != null && responses.exists(Wrappers.<ResponseRow>lambdaQuery()
                .eq(ResponseRow::getSurveyId, row.getSurveyId())
                .eq(ResponseRow::getDeviceHash, row.getDeviceHash())
                .ne(ResponseRow::getId, row.getId())
                .in(ResponseRow::getState, COLLECTED));
    }

    private ResponseRow byToken(String token) {
        return responses.selectOne(Wrappers.<ResponseRow>lambdaQuery().eq(ResponseRow::getClientToken, token));
    }

    /** 回收站里的问卷按不存在处理，它的会话也一样。 */
    private ResponseRow requireSession(ResponseRow row) {
        SurveyRow survey = row == null ? null : surveys.selectById(row.getSurveyId());
        if (survey == null || survey.getDeletedAt() != null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "找不到这次作答");
        }
        return row;
    }

    private SessionView view(ResponseRow row) {
        return new SessionView(row.getClientToken(), json.map(row.getAssignments()), json.map(row.getAnswers()), row.getState(),
                json.map(row.getHiddenFields()), row.getVersionId());
    }

    /**
     * opensAt、closesAt 是投放的起止时间（DST-04），没设时为空。
     * interviewEnabled：AI 访谈追问可用（全局开启、模型可用、问卷没关 AI），为 false 时访谈题按普通文本题填写（AI-11）。
     */
    /**
     * quota：配额检查点（DST-10），没有启用的配额时为 null。
     * roster：名单链接时告诉填写者名单记了什么（透明声明 FIL-17）：anonymous 只记是否填完，linked 答卷和名单对应；公开链接为 null。
     */
    public record PublicForm(String status, String title, Long versionId, Map<String, Object> definition, Map<String, Object> compiled,
                             Instant opensAt, Instant closesAt, boolean interviewEnabled, QuotaService.Checkpoint quota, String roster) {}

    public record Verified(String token, Instant expiresAt) {}

    /**
     * hidden 是开始作答时服务端定下的隐藏字段（链接参数、名单列、链接名称），填写端按它走流程，
     * 和服务端重放用同一组值，否则用名单或链接名称做分支的问卷会出现 LOGIC_MISMATCH。
     */
    public record SessionView(String sessionId, Map<String, Object> assignments, Map<String, Object> answers, String state,
                              Map<String, Object> hidden, Long versionId) {}

    /** receipt 只在这次新发了回执码时有值；receiptIssued 表示这份答卷有回执码（可能是之前发的）。 */
    /** result 是结果页（PKG-06），只有测评之类打开了结果反馈的问卷才有。 */
    /** screened：名额已满（DST-10），这次作答没有收下。 */
    public record SubmitResult(String ending, String state, String receipt, boolean receiptIssued, ResultBuilder.Result result, EchoBuilder.Echo echo,
                               boolean screened) {}
}
