package com.wenqu.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.ai.InterviewAnswer;
import com.wenqu.core.ai.InterviewFollowUp;
import com.wenqu.core.ai.InterviewSigner;
import com.wenqu.core.ai.ModelGateway;
import com.wenqu.core.ai.ModelGateway.Effort;
import com.wenqu.core.ai.ModelGateway.ModelRequest;
import com.wenqu.core.ai.ModelGateway.ModelResponse;
import com.wenqu.core.runtime.AnswerValidator.Problem;
import com.wenqu.core.runtime.RateLimiter;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.fill.RateLimitedException;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import com.wenqu.survey.SurveyService;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * AI 访谈题的实时追问（AI-11）、注入防护（AI-12）、追问审计（AI-13）。
 *
 * <p>模型只给建议：追问要过 {@link InterviewFollowUp#accept} 才发给填写者。AI 关闭（全局或问卷）、模型不可用、
 * 超时或失败时一律返回 {@code {followUp: null, done: true}}，不报错，这道题退回普通文本题，问卷照常能交。
 *
 * <p>防伪造：每条追问用 HMAC 签名（{@link InterviewSigner}），签名随这一轮存在答案里，下一次追问和提交时都核对。
 * 密钥的来源见 {@link InterviewKey}：配置项、密钥文件（默认 config/interview.key，重启后沿用），都没有时用内存里的随机密钥。
 */
@Service
public class InterviewService {

    static final String TYPE = "ai.interview";
    private static final Logger log = LoggerFactory.getLogger(InterviewService.class);
    private static final String IN_PROGRESS = "in_progress";
    private static final int MAX_TOKENS = 1000;

    /** turn 是这次发出的追问；预览时没有签名（sig 为 null）。 */
    public record Reply(String followUp, boolean done, IssuedTurn turn) {
        static Reply finished() {
            return new Reply(null, true, null);
        }
    }

    public record IssuedTurn(String question, String model, String promptVersion, String sig) {}

    /** 当前对话。turns 的元素是 {question, answer, model, promptVersion, sig}。 */
    public record Conversation(String itemId, String text, List<Map<String, Object>> turns) {}

    private final ModelGateway gateway;
    private final boolean enabled;
    private final JsonColumns json;
    private final ResponseMapper responses;
    private final VersionMapper versions;
    private final SurveyMapper surveys;
    private final SurveyService drafts;
    private final InterviewSigner signer;
    private final RateLimiter perSession;
    /** 从发请求到拿到追问的总时限，超过就不追问。 */
    private final Duration timeout;
    /** 首选模型的时限，剩下的时间留给备用模型。 */
    private final Duration firstAttemptTimeout;
    private final ThreadPoolExecutor calls;

    public InterviewService(ModelGateway gateway, @Value("${wenqu.ai.enabled:true}") boolean enabled, JsonColumns json,
            ResponseMapper responses, VersionMapper versions, SurveyMapper surveys, SurveyService drafts,
            @Value("${wenqu.public.interview-key:}") String key,
            @Value("${wenqu.public.interview-key-file:}") String keyFile,
            @Value("${wenqu.ai.interview-timeout-seconds:40}") int timeoutSeconds,
            @Value("${wenqu.ai.interview-first-attempt-seconds:12}") int firstAttemptSeconds,
            @Value("${wenqu.public.rate-limit.interview-session.max-attempts:30}") int sessionMax,
            @Value("${wenqu.public.rate-limit.interview-session.window:1h}") Duration sessionWindow,
            @Value("${wenqu.public.rate-limit.max-keys:10000}") int maxKeys) {
        this.gateway = gateway;
        this.enabled = enabled;
        this.json = json;
        this.responses = responses;
        this.versions = versions;
        this.surveys = surveys;
        this.drafts = drafts;
        this.signer = new InterviewSigner(InterviewKey.resolve(key, keyFile));
        this.perSession = new RateLimiter(sessionMax, sessionWindow, maxKeys, Clock.systemUTC());
        this.timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        this.firstAttemptTimeout = Duration.ofSeconds(Math.max(1, Math.min(firstAttemptSeconds, timeoutSeconds)));
        AtomicInteger next = new AtomicInteger();
        this.calls = new ThreadPoolExecutor(4, 8, 60, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32), task -> {
            Thread thread = new Thread(task, "interview-" + next.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @PreDestroy
    void shutdown() {
        calls.shutdownNow();
    }

    /** 全局开启、模型可用、问卷没关 AI，三者都满足时追问可用。 */
    @SuppressWarnings("unchecked")
    public boolean available(Map<String, Object> definition) {
        boolean surveyAllows = !(definition != null && definition.get("settings") instanceof Map<?, ?> settings
                && Boolean.FALSE.equals(((Map<String, Object>) settings).get("aiEnabled")));
        return enabled && gateway.available() && surveyAllows;
    }

    /** 填写端：会话必须在填，题目必须是这个发布版本里的访谈题，已有的追问必须是服务端发出的。 */
    public Reply ask(String sessionId, Conversation conversation) {
        ResponseRow row = responses.selectOne(Wrappers.<ResponseRow>lambdaQuery().eq(ResponseRow::getClientToken, sessionId));
        SurveyRow survey = row == null ? null : surveys.selectById(row.getSurveyId());
        if (survey == null || survey.getDeletedAt() != null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "找不到这次作答");
        }
        if (!IN_PROGRESS.equals(row.getState())) {
            throw new BusinessException(HttpStatus.CONFLICT, "SESSION_CLOSED", "这次作答已经结束");
        }
        VersionRow version = versions.selectById(row.getVersionId());
        Map<String, Object> definition = json.map(version.getDefinition());
        Map<String, Object> item = interviewItem(definition, conversation.itemId());
        InterviewAnswer.Parsed parsed = parse(conversation, item);
        if (!signer.verify(sessionId, conversation.itemId(), parsed)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INTERVIEW_TURN_INVALID", "追问记录对不上，请刷新后重试");
        }
        if (!available(definition) || finished(item, parsed)) {
            return Reply.finished();
        }
        RateLimiter.Decision decision = perSession.tryAcquire(sessionId);
        if (!decision.allowed()) {
            throw new RateLimitedException(decision.retryAfterSeconds(), "追问太频繁了，可以直接继续作答");
        }
        Asked asked = call(item, parsed);
        if (asked == null) {
            return Reply.finished();
        }
        String sig = signer.sign(sessionId, conversation.itemId(), parsed.turns().size(), asked.question(), asked.model(), Prompts.INTERVIEW_VERSION,
                parsed.text(), parsed.turns());
        return new Reply(asked.question(), false, new IssuedTurn(asked.question(), asked.model(), Prompts.INTERVIEW_VERSION, sig));
    }

    /** 创建者在预览里试追问：读草稿，权限同其他 AI 接口（SurveyService.draft 检查归属），追问不签名。 */
    public Reply preview(Long surveyId, Conversation conversation) {
        Map<String, Object> definition = json.toMap(drafts.draft(surveyId).definition());
        Map<String, Object> item = interviewItem(definition, conversation.itemId());
        InterviewAnswer.Parsed parsed = parse(conversation, item);
        if (!available(definition) || finished(item, parsed)) {
            return Reply.finished();
        }
        Asked asked = call(item, parsed);
        if (asked == null) {
            return Reply.finished();
        }
        return new Reply(asked.question(), false, new IssuedTurn(asked.question(), asked.model(), Prompts.INTERVIEW_VERSION, null));
    }

    /**
     * 提交时核对每道访谈题的追问签名，返回对不上的题。只看实际保存的答案（cleaned）。
     */
    public List<Problem> unverified(String sessionId, SurveyDefinition survey, Map<String, Object> cleaned) {
        List<Problem> problems = new ArrayList<>();
        for (Item item : interviewItems(survey)) {
            InterviewAnswer.Parsed parsed = InterviewAnswer.parse(cleaned.get(item.code()));
            if (parsed != null && !signer.verify(sessionId, item.id(), parsed)) {
                problems.add(new Problem(item.id(), "追问记录对不上，可能被改动过，请重新回答这道题"));
            }
        }
        return problems;
    }

    /** 保存用的答案：访谈题统一成 {text, turns}，去掉签名。 */
    public Map<String, Object> forStorage(SurveyDefinition survey, Map<String, Object> cleaned) {
        Map<String, Object> stored = new LinkedHashMap<>(cleaned);
        for (Item item : interviewItems(survey)) {
            if (stored.containsKey(item.code())) {
                stored.put(item.code(), InterviewAnswer.stored(stored.get(item.code())));
            }
        }
        return stored;
    }

    private static List<Item> interviewItems(SurveyDefinition survey) {
        List<Item> items = new ArrayList<>();
        survey.blocks().forEach(block -> block.items().forEach(item -> {
            if (TYPE.equals(item.type()) && item.code() != null) {
                items.add(item);
            }
        }));
        return items;
    }

    private InterviewAnswer.Parsed parse(Conversation conversation, Map<String, Object> item) {
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("text", conversation.text() == null ? "" : conversation.text());
        answer.put("turns", conversation.turns() == null ? List.of() : conversation.turns());
        String problem = InterviewAnswer.check(answer, props(item));
        if (problem != null) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "ANSWER_INVALID", problem);
        }
        return InterviewAnswer.parse(answer);
    }

    private static boolean finished(Map<String, Object> item, InterviewAnswer.Parsed parsed) {
        return InterviewFollowUp.finished(parsed.text(), parsed.turns(), InterviewAnswer.maxFollowUps(props(item)));
    }

    private record Asked(String question, String model) {}

    /** 只发题干、访谈目标、禁止话题和这道题的对话。失败、超时、不合格都返回 null，写日志。 */
    private Asked call(Map<String, Object> item, InterviewAnswer.Parsed parsed) {
        Map<String, Object> props = props(item);
        List<String> topics = InterviewAnswer.forbiddenTopics(props);
        Map<String, Object> payload = InterviewFollowUp.payload(String.valueOf(item.get("title")), props.get("goal") instanceof String goal ? goal : "",
                topics, InterviewAnswer.maxFollowUps(props), parsed.text(), parsed.turns());
        // 主模型有单独的上限：它卡住时（免费配额用完时 Google 要十几秒才拒绝）还有时间切到备用模型。
        ModelRequest request = new ModelRequest("interview", Prompts.INTERVIEW_VERSION, Prompts.INTERVIEW_SYSTEM,
                "这道题的材料（JSON）：\n" + json.write(payload), Prompts.INTERVIEW_SCHEMA, Effort.LOW, MAX_TOKENS, firstAttemptTimeout);
        ModelResponse response;
        Future<ModelResponse> future;
        try {
            future = calls.submit(() -> gateway.complete(request));
        } catch (RejectedExecutionException e) {
            log.warn("访谈追问排队已满，这次不追问");
            return null;
        }
        try {
            response = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("访谈追问超时（{} 秒），这次不追问", timeout.toSeconds());
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            log.warn("访谈追问失败，这次不追问：{}", e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
            return null;
        }
        Map<String, Object> reply;
        try {
            reply = json.map(response.text());
        } catch (RuntimeException e) {
            log.warn("访谈追问的返回无法解析，这次不追问");
            return null;
        }
        String question = InterviewFollowUp.fromReply(reply, topics);
        if (question == null) {
            if (!Boolean.TRUE.equals(reply == null ? null : reply.get("done"))) {
                log.info("访谈追问没有通过输出校验，这次不追问");
            }
            return null;
        }
        return new Asked(question, response.model());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> interviewItem(Map<String, Object> definition, String itemId) {
        if (definition.get("blocks") instanceof List<?> blocks) {
            for (Object block : blocks) {
                if (block instanceof Map<?, ?> b && b.get("items") instanceof List<?> items) {
                    for (Object element : items) {
                        if (element instanceof Map<?, ?> item && itemId != null && itemId.equals(item.get("id")) && TYPE.equals(item.get("type"))) {
                            return (Map<String, Object>) item;
                        }
                    }
                }
            }
        }
        throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INTERVIEW_ITEM_INVALID", "这道题不是 AI 访谈题");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> props(Map<String, Object> item) {
        return item.get("props") instanceof Map<?, ?> props ? (Map<String, Object>) props : Map.of();
    }
}
