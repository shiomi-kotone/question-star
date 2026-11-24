package com.wenqu.ai;

import com.wenqu.analysis.AnalysisService;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.ai.InsightVerifier;
import com.wenqu.core.ai.InsightVerifier.Claim;
import com.wenqu.core.ai.InsightVerifier.Verdict;
import com.wenqu.core.ai.ItemSuggestions;
import com.wenqu.core.ai.ModelGateway;
import com.wenqu.core.ai.ModelGateway.Effort;
import com.wenqu.core.ai.ModelGateway.ModelRequest;
import com.wenqu.core.ai.ModelGateway.ModelResponse;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException;
import com.wenqu.core.ai.RandomGroups;
import com.wenqu.core.ai.ReviewRewrite;
import com.wenqu.core.ai.SurveyDraftConverter;
import com.wenqu.coding.CodingService;
import com.wenqu.core.coding.CodingSuggestions;
import com.wenqu.core.stats.Robustness;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.scale.ScaleLibraryService;
import com.wenqu.survey.DraftCompiler;
import com.wenqu.survey.SurveyService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;

/**
 * AI 功能都在这里，模型只给建议，用户确认后才生效。
 * 关闭 AI 时这些接口返回 AI_DISABLED，问卷的设计、发布、回收和分析都不经过这个类（NFR-09）。
 * <p>对应功能：AI-02 AI 总开关、AI-09 问卷质检。
 */
@Service
public class AiService {

    private static final int MAX_REPAIRS = 2;
    private static final double CLASSIFY_THRESHOLD = 0.7;
    private static final int CACHE_LIMIT = 2000;
    private static final int DEFAULT_SUGGEST_COUNT = 4;
    private static final int MAX_SUGGEST_COUNT = 6;
    /** 协议校验错误的位置是 JSON 路径，按题组和题目下标找回是哪道题。 */
    private static final Pattern SCHEMA_ITEM_PATH = Pattern.compile("blocks(?:/|\\[)(\\d+)\\]?(?:/|\\.)items(?:/|\\[)(\\d+)");

    /** fallbackModel：主模型失败时自动改用的备用模型，没有备用时为 null。 */
    public record Status(boolean enabled, boolean available, String model, String fallbackModel) {}

    public record GenerateResult(Map<String, Object> definition, Map<String, Object> report, int attempts, String model) {}

    /** rewrite 为 null 时 origin 也为 null（AI-10）。 */
    public record ReviewIssue(String itemId, String code, String type, String evidence, String suggestion, ReviewRewrite.Rewrite rewrite,
            Map<String, Object> origin) {}

    public record ReviewResult(List<ReviewIssue> issues, String model) {}

    public record SuggestRequest(String rq, String blockId, String hint, Integer count) {}

    /** item 是不带 id 的协议题目，由前端分配 id 后插入。 */
    public record SuggestedItem(Map<String, Object> item, String reason, List<String> warnings) {}

    /** dropped：模型给了但被服务端丢掉的候选（题型不允许、题干为空或重复、编译有错误），不含超出 count 截掉的。 */
    public record SuggestResult(List<SuggestedItem> items, int dropped, String model) {}

    public record Suggestion(String itemId, String code, String framework, String dimension, String direction, double confidence, String reason, String status, String model) {}

    public record ClaimView(String text, List<String> evidence, String status, List<String> problems) {}

    /** robustness：证据编号 → 结论体检的 {overall, scenarios: [{label, verdict}]}（ANA-19）。 */
    public record InsightResult(int n, List<ClaimView> claims, int attempts, String model, String notice, Map<String, Map<String, Object>> robustness) {}

    private record Cached(String dimension, String direction, double confidence, String reason, String model) {}

    private final ModelGateway gateway;
    private final boolean enabled;
    private final JsonColumns json;
    private final DraftCompiler compiler;
    private final SurveyService surveys;
    private final AnalysisService analysis;
    private final ScaleLibraryService library;
    private final CodingService coding;
    private final InsightVerifier verifier = new InsightVerifier();
    private final Map<String, Cached> classifyCache = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
            return size() > CACHE_LIMIT;
        }
    });

    public AiService(ModelGateway gateway, @Value("${wenqu.ai.enabled:true}") boolean enabled, JsonColumns json, DraftCompiler compiler,
            SurveyService surveys, AnalysisService analysis, ScaleLibraryService library, CodingService coding) {
        this.coding = coding;
        this.gateway = gateway;
        this.enabled = enabled;
        this.json = json;
        this.compiler = compiler;
        this.surveys = surveys;
        this.analysis = analysis;
        this.library = library;
    }

    public Status status() {
        return new Status(enabled, gateway.available(), gateway.modelName(), gateway.fallbackModelName());
    }

    /** AI-04、AI-05：生成的草稿必须过编译器，有错误就把诊断发回去修，最多修两次。只返回建议，不落库。 */
    public GenerateResult generate(String goal, String kind) {
        requireGlobal();
        String user = "研究目标：\n" + goal + "\n\n问卷类型偏好：" + ("research".equals(kind) ? "研究问卷" : "普通调查");
        Answer answer = callJson("generate", Prompts.SURVEY_VERSION, Prompts.SURVEY_SYSTEM, user, Prompts.SURVEY_SCHEMA, Effort.HIGH, 16000);
        Map<String, Object> draft = answer.data();
        Map<String, Object> definition = SurveyDraftConverter.toDefinition(draft, answer.model(), Prompts.SURVEY_VERSION);
        DraftCompiler.Outcome outcome = compiler.compile(null, json.write(definition));
        int attempts = 1;
        while (!outcome.errors().isEmpty() && attempts <= MAX_REPAIRS) {
            String repair = user + "\n\n上一版草稿：\n" + json.write(draft) + "\n\n编译器发现了这些错误，请修复后返回完整的问卷：\n" + describe(outcome.errors());
            answer = callJson("generate", Prompts.SURVEY_VERSION, Prompts.SURVEY_SYSTEM, repair, Prompts.SURVEY_SCHEMA, Effort.HIGH, 16000);
            draft = answer.data();
            definition = SurveyDraftConverter.toDefinition(draft, answer.model(), Prompts.SURVEY_VERSION);
            outcome = compiler.compile(null, json.write(definition));
            attempts++;
        }
        return new GenerateResult(definition, outcome.report(), attempts, answer.model());
    }

    private static String describe(List<Map<String, Object>> errors) {
        StringBuilder text = new StringBuilder();
        for (Map<String, Object> error : errors) {
            text.append("- ").append(error.get("code")).append(' ').append(error.get("message")).append("（位置：").append(error.get("location")).append("）\n");
        }
        return text.toString();
    }

    /**
     * AI-22：规则层查不出的语义问题。摘录必须真实存在于题目里，否则丢弃，防止模型编造问题。
     * AI-10：每个问题带一份可采纳的改写，校验后附上 AI 草拟的来源，采纳后来源检查（CHK-20）能统计到。
     */
    public ReviewResult review(Long surveyId) {
        Map<String, Object> definition = draftTree(surveyId);
        requireSurvey(definition);
        Map<String, Map<String, Object>> items = answerableItems(definition);
        if (items.isEmpty()) {
            return new ReviewResult(List.of(), gateway.modelName());
        }
        String user = "待审阅的题目：\n" + json.write(new ArrayList<>(reviewPayload(definition, items).values()));
        Answer answer = callJson("review", Prompts.REVIEW_VERSION, Prompts.REVIEW_SYSTEM, user, Prompts.REVIEW_SCHEMA, Effort.MEDIUM, 8000);
        Map<String, Object> result = answer.data();
        List<ReviewIssue> issues = new ArrayList<>();
        for (Map<String, Object> issue : maps(result.get("issues"))) {
            String code = String.valueOf(issue.get("code"));
            Map<String, Object> item = items.get(code);
            String evidence = String.valueOf(issue.get("evidence"));
            if (item != null && !evidence.isBlank() && searchableText(item).contains(evidence)) {
                ReviewRewrite.Rewrite rewrite = ReviewRewrite.check(issue.get("rewrite"), String.valueOf(item.get("title")), choiceLabels(item));
                issues.add(new ReviewIssue(String.valueOf(item.get("id")), code, String.valueOf(issue.get("type")), evidence, String.valueOf(issue.get("suggestion")),
                        rewrite, rewrite == null ? null : aiOrigin(answer.model(), Prompts.REVIEW_VERSION, rewrite.title())));
            }
        }
        return new ReviewResult(issues, answer.model());
    }

    private static Map<String, Object> aiOrigin(String model, String promptVersion, String title) {
        Map<String, Object> origin = new LinkedHashMap<>();
        origin.put("type", "ai_draft");
        origin.put("model", model);
        origin.put("promptVersion", promptVersion);
        origin.put("draftHash", SurveyDraftConverter.hash(title));
        return origin;
    }

    /** 每题带上显示条件和所在的随机分组，模型才不会把对照版本的措辞差异当成诱导（AI-22）。 */
    private static Map<String, Map<String, Object>> reviewPayload(Map<String, Object> definition, Map<String, Map<String, Object>> items) {
        Map<String, String> groups = RandomGroups.byBlock(definition);
        Map<String, String> blockOf = blockOfItem(definition);
        Map<String, Map<String, Object>> payload = new LinkedHashMap<>();
        items.forEach((code, item) -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("code", code);
            entry.put("title", item.get("title"));
            entry.put("options", optionLabels(item));
            if (item.get("visibleIf") instanceof String shownWhen && !shownWhen.isBlank()) {
                entry.put("shownWhen", shownWhen);
            }
            String group = groups.get(blockOf.get(String.valueOf(item.get("id"))));
            if (group != null) {
                entry.put("group", group);
            }
            payload.put(code, entry);
        });
        return payload;
    }

    private static Map<String, String> blockOfItem(Map<String, Object> definition) {
        Map<String, String> blockOf = new LinkedHashMap<>();
        for (Map<String, Object> block : maps(definition.get("blocks"))) {
            for (Map<String, Object> item : maps(block.get("items"))) {
                blockOf.put(String.valueOf(item.get("id")), String.valueOf(block.get("id")));
            }
        }
        return blockOf;
    }

    /** 选项题（props 里有 choices）的选项文字，其他题返回 null。 */
    @SuppressWarnings("unchecked")
    private static List<String> choiceLabels(Map<String, Object> item) {
        if (!(item.get("props") instanceof Map<?, ?> props) || !(((Map<String, Object>) props).get("choices") instanceof List<?>)) {
            return null;
        }
        List<String> labels = new ArrayList<>();
        for (Map<String, Object> choice : maps(((Map<String, Object>) props).get("choices"))) {
            labels.add(String.valueOf(choice.get("label")));
        }
        return labels;
    }

    private static String searchableText(Map<String, Object> item) {
        return item.get("title") + "\n" + String.join("\n", optionLabels(item));
    }

    @SuppressWarnings("unchecked")
    private static List<String> optionLabels(Map<String, Object> item) {
        List<String> labels = new ArrayList<>();
        if (item.get("props") instanceof Map<?, ?> props) {
            for (String key : List.of("choices", "rows")) {
                for (Map<String, Object> option : maps(((Map<String, Object>) props).get(key))) {
                    labels.add(String.valueOf(option.get("label")));
                }
            }
        }
        return labels;
    }

    /**
     * AI-26：按研究问题或一句提示补题。模型只看到问卷的结构和已有题干（成熟量表原题只给题数），
     * 候选题经过去重、变量名去重，再插进目标题组的草稿副本编译，有错误的丢掉，警告随候选返回。
     */
    public SuggestResult suggestItems(Long surveyId, SuggestRequest request) {
        Map<String, Object> definition = draftTree(surveyId);
        requireSurvey(definition);
        String rq = blankToNull(request.rq());
        String hint = blankToNull(request.hint());
        if (rq == null && hint == null) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "SUGGEST_NEEDS_TARGET", "请选择研究问题，或写一句想补什么");
        }
        Map<String, Map<String, Object>> questions = new LinkedHashMap<>();
        maps(definition.get("researchQuestions")).forEach(question -> questions.put(String.valueOf(question.get("id")), question));
        if (rq != null && !questions.containsKey(rq)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "RQ_NOT_FOUND", "研究问题“" + rq + "”不存在");
        }
        Map<String, Object> block = targetBlock(definition, blankToNull(request.blockId()));
        int count = request.count() == null ? DEFAULT_SUGGEST_COUNT : Math.max(1, Math.min(MAX_SUGGEST_COUNT, request.count()));

        String user = "待补题的问卷：\n" + json.write(suggestPayload(definition, questions, rq, block, hint, count));
        Answer answer = callJson("suggest", Prompts.ITEM_SUGGEST_VERSION, Prompts.ITEM_SUGGEST_SYSTEM, user, Prompts.ITEM_SUGGEST_SCHEMA, Effort.MEDIUM, 8000);
        Map<String, Object> result = answer.data();

        List<String> titles = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        Set<String> ids = new HashSet<>();
        for (Map<String, Object> existing : maps(definition.get("blocks"))) {
            for (Map<String, Object> item : maps(existing.get("items"))) {
                titles.add(String.valueOf(item.get("title")));
                ids.add(String.valueOf(item.get("id")));
                if (item.get("code") instanceof String code) {
                    codes.add(code);
                }
            }
        }
        maps(definition.get("variables")).forEach(variable -> codes.add(String.valueOf(variable.get("name"))));
        maps(definition.get("hiddenFields")).forEach(field -> codes.add(String.valueOf(field.get("name"))));
        ItemSuggestions.Prepared prepared = ItemSuggestions.prepare(maps(result.get("items")), titles, codes, questions.keySet(), rq,
                answer.model(), Prompts.ITEM_SUGGEST_VERSION);

        Map<String, ItemSuggestions.Candidate> candidates = new LinkedHashMap<>();
        int next = 1;
        for (ItemSuggestions.Candidate candidate : prepared.kept()) {
            while (ids.contains("s_" + next)) {
                next++;
            }
            candidates.put("s_" + next++, candidate);
        }
        int dropped = prepared.rejected();
        Map<String, List<String>> warnings = new LinkedHashMap<>();
        while (!candidates.isEmpty()) {
            Checked checked = compileWith(surveyId, definition, String.valueOf(block.get("id")), candidates);
            if (checked.failed().isEmpty()) {
                warnings = checked.warnings();
                break;
            }
            checked.failed().forEach(candidates::remove);
            dropped += checked.failed().size();
        }
        List<SuggestedItem> items = new ArrayList<>();
        for (Map.Entry<String, ItemSuggestions.Candidate> entry : candidates.entrySet()) {
            if (items.size() == count) {
                break;
            }
            items.add(new SuggestedItem(entry.getValue().item(), entry.getValue().reason(), warnings.getOrDefault(entry.getKey(), List.of())));
        }
        return new SuggestResult(items, dropped, answer.model());
    }

    private record Checked(Set<String> failed, Map<String, List<String>> warnings) {}

    /** 把候选（临时 id）追加到目标题组的副本里编译，按诊断位置归到候选上。 */
    private Checked compileWith(Long surveyId, Map<String, Object> definition, String blockId, Map<String, ItemSuggestions.Candidate> candidates) {
        Map<String, Object> copy = json.map(json.write(definition));
        int blockIndex = 0;
        List<Map<String, Object>> blocks = maps(copy.get("blocks"));
        for (int i = 0; i < blocks.size(); i++) {
            if (blockId.equals(String.valueOf(blocks.get(i).get("id")))) {
                blockIndex = i;
            }
        }
        List<Object> items = new ArrayList<>(maps(blocks.get(blockIndex).get("items")));
        Map<Integer, String> positions = new LinkedHashMap<>();
        candidates.forEach((id, candidate) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", id);
            item.putAll(candidate.item());
            positions.put(items.size(), id);
            items.add(item);
        });
        blocks.get(blockIndex).put("items", items);
        DraftCompiler.Outcome outcome = compiler.compile(surveyId, json.write(copy));
        Set<String> failed = new HashSet<>();
        for (Map<String, Object> error : outcome.errors()) {
            String id = candidateAt(error, candidates.keySet(), blockIndex, positions);
            if (id != null) {
                failed.add(id);
            }
        }
        Map<String, List<String>> warnings = new LinkedHashMap<>();
        for (Map<String, Object> warning : outcome.warnings()) {
            String id = candidateAt(warning, candidates.keySet(), blockIndex, positions);
            if (id != null) {
                warnings.computeIfAbsent(id, key -> new ArrayList<>()).add(String.valueOf(warning.get("message")));
            }
        }
        return new Checked(failed, warnings);
    }

    @SuppressWarnings("unchecked")
    private static String candidateAt(Map<String, Object> diagnostic, Set<String> ids, int blockIndex, Map<Integer, String> positions) {
        if (!(diagnostic.get("location") instanceof Map<?, ?> raw)) {
            return null;
        }
        Map<String, Object> location = (Map<String, Object>) raw;
        String id = String.valueOf(location.get("id"));
        if ("item".equals(location.get("kind")) && ids.contains(id)) {
            return id;
        }
        if ("CHK-01".equals(diagnostic.get("code")) && "survey".equals(location.get("kind"))) {
            Matcher matcher = SCHEMA_ITEM_PATH.matcher(id);
            if (matcher.find() && Integer.parseInt(matcher.group(1)) == blockIndex) {
                return positions.get(Integer.parseInt(matcher.group(2)));
            }
        }
        return null;
    }

    /** 指定了 blockId 就用它，否则用流程里最后出现的题组；流程里没有题组时用最后一个题组。 */
    private static Map<String, Object> targetBlock(Map<String, Object> definition, String blockId) {
        Map<String, Map<String, Object>> blocks = new LinkedHashMap<>();
        maps(definition.get("blocks")).forEach(block -> blocks.put(String.valueOf(block.get("id")), block));
        if (blockId != null) {
            Map<String, Object> block = blocks.get(blockId);
            if (block == null) {
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "BLOCK_NOT_FOUND", "题组“" + blockId + "”不存在");
            }
            return block;
        }
        List<String> order = new ArrayList<>();
        flowBlocks(definition.get("flow"), order);
        for (int i = order.size() - 1; i >= 0; i--) {
            if (blocks.containsKey(order.get(i))) {
                return blocks.get(order.get(i));
            }
        }
        if (blocks.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "BLOCK_NOT_FOUND", "问卷还没有题组");
        }
        return new ArrayList<>(blocks.values()).get(blocks.size() - 1);
    }

    private static void flowBlocks(Object flow, List<String> order) {
        for (Map<String, Object> node : maps(flow)) {
            switch (String.valueOf(node.get("type"))) {
                case "block" -> order.add(String.valueOf(node.get("block")));
                case "branch" -> {
                    flowBlocks(node.get("then"), order);
                    flowBlocks(node.get("else"), order);
                }
                case "randomizer" -> maps(node.get("arms")).forEach(arm -> flowBlocks(arm.get("flow"), order));
                default -> {
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> suggestPayload(Map<String, Object> definition, Map<String, Map<String, Object>> questions, String rq,
            Map<String, Object> block, String hint, int count) {
        Map<String, Object> payload = new LinkedHashMap<>();
        Map<String, Object> meta = definition.get("meta") instanceof Map<?, ?> raw ? (Map<String, Object>) raw : Map.of();
        Map<String, Object> survey = new LinkedHashMap<>();
        survey.put("title", meta.get("title"));
        survey.put("description", meta.getOrDefault("description", ""));
        survey.put("kind", meta.getOrDefault("kind", "survey"));
        payload.put("survey", survey);
        List<Map<String, Object>> questionList = new ArrayList<>();
        questions.values().forEach(question -> questionList.add(questionEntry(question)));
        payload.put("researchQuestions", questionList);
        Map<String, Object> target = new LinkedHashMap<>();
        if (rq != null) {
            target.put("rq", questionEntry(questions.get(rq)));
        }
        if (block.get("title") instanceof String title && !title.isBlank()) {
            target.put("blockTitle", title);
        }
        if (hint != null) {
            target.put("hint", hint);
        }
        payload.put("target", target);
        List<Map<String, Object>> existing = new ArrayList<>();
        answerableItems(definition).forEach((code, item) -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("code", code);
            entry.put("type", item.get("type"));
            entry.put("title", item.get("title"));
            entry.put("options", optionLabels(item));
            entry.put("rq", item.get("rq") instanceof List<?> list ? list : List.of());
            entry.put("background", item.get("tags") instanceof List<?> tags && tags.contains(SurveyDraftConverter.BACKGROUND_TAG));
            existing.add(entry);
        });
        payload.put("existingItems", existing);
        Map<String, Integer> scaleCounts = new LinkedHashMap<>();
        for (Map<String, Object> each : maps(definition.get("blocks"))) {
            for (Map<String, Object> item : maps(each.get("items"))) {
                if (item.get("origin") instanceof Map<?, ?> origin && "scale".equals(origin.get("type"))) {
                    scaleCounts.merge(String.valueOf(origin.get("scaleId")), 1, Integer::sum);
                }
            }
        }
        List<Map<String, Object>> scaleItems = new ArrayList<>();
        scaleCounts.forEach((scaleId, total) -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("scaleId", scaleId);
            entry.put("count", total);
            scaleItems.add(entry);
        });
        payload.put("scaleItems", scaleItems);
        payload.put("count", count);
        return payload;
    }

    private static Map<String, Object> questionEntry(Map<String, Object> question) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", question.get("id"));
        entry.put("text", question.get("text"));
        if (question.get("analysisPlan") != null) {
            entry.put("analysisPlan", question.get("analysisPlan"));
        }
        return entry;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** AI-23：只给建议。把握低于 0.7 标为未归类，确认后才写进问卷（由前端保存草稿完成）。 */
    public List<Suggestion> classify(Long surveyId, String framework) {
        Map<String, Object> definition = draftTree(surveyId);
        requireSurvey(definition);
        ScaleDefinition scale = library.require(framework);
        if (!"framework".equals(scale.kind())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "NOT_A_FRAMEWORK", "只有框架模板才能用于自动归类");
        }
        Map<String, Map<String, Object>> items = answerableItems(definition);
        Set<String> dimensions = new java.util.HashSet<>();
        scale.dimensionsOrEmpty().forEach(dimension -> dimensions.add(dimension.id()));
        fillClassifyCache(framework, scale, items);
        List<Suggestion> suggestions = new ArrayList<>();
        items.forEach((code, item) -> {
            Cached cached = classifyCache.get(cacheKey(framework, item));
            if (cached == null) {
                return;
            }
            boolean usable = dimensions.contains(cached.dimension()) && cached.confidence() >= CLASSIFY_THRESHOLD;
            suggestions.add(new Suggestion(String.valueOf(item.get("id")), code, framework, usable ? cached.dimension() : null, usable ? cached.direction() : null,
                    cached.confidence(), cached.reason(), usable ? "suggested" : "unclassified", cached.model()));
        });
        return suggestions;
    }

    private static String cacheKey(String framework, Map<String, Object> item) {
        return framework + ":" + SurveyDraftConverter.hash(String.valueOf(item.get("title")));
    }

    private void fillClassifyCache(String framework, ScaleDefinition scale, Map<String, Map<String, Object>> items) {
        Map<String, Map<String, Object>> missing = new LinkedHashMap<>();
        items.forEach((code, item) -> {
            if (!classifyCache.containsKey(cacheKey(framework, item))) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("code", code);
                entry.put("title", item.get("title"));
                missing.put(code, entry);
            }
        });
        if (missing.isEmpty()) {
            return;
        }
        String user = "框架的维度：\n" + json.write(scale.dimensionsOrEmpty()) + "\n\n待归类的题目：\n" + json.write(new ArrayList<>(missing.values()));
        Answer answer = callJson("classify", Prompts.CLASSIFY_VERSION, Prompts.CLASSIFY_SYSTEM, user, Prompts.CLASSIFY_SCHEMA, Effort.LOW, 8000);
        for (Map<String, Object> entry : maps(answer.data().get("results"))) {
            Map<String, Object> item = items.get(String.valueOf(entry.get("code")));
            if (item != null && entry.get("confidence") instanceof Number confidence) {
                classifyCache.put(cacheKey(framework, item), new Cached(String.valueOf(entry.get("dimension")), String.valueOf(entry.get("direction")),
                        confidence.doubleValue(), String.valueOf(entry.get("reason")), answer.model()));
            }
        }
    }

    public record CodebookSuggestion(List<CodingSuggestions.Theme> themes, String model) {}

    /** sent 发给模型的回答数，coded 模型返回了的回答数（没返回的下次再试），remaining 还没让 AI 看过的回答数。 */
    public record CodingRun(int sent, int coded, int remaining, String model) {}

    /**
     * AI-15：为一道开放题建议编码表。只发这道题的回答文字（AI-08 脱敏），不发答卷编号和其他题的答案；
     * 返回的是建议，研究者选中的才加进编码表。
     */
    public CodebookSuggestion suggestCodebook(Long surveyId, String itemCode) {
        requireSurvey(draftTree(surveyId));
        List<CodingService.Text> texts = coding.texts(surveyId, itemCode);
        String title = coding.title(surveyId, itemCode);
        if (texts.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, "NO_RESPONSES", "这道题还没有文字回答");
        }
        Set<String> existing = coding.labels(surveyId, itemCode).keySet();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("question", title);
        payload.put("existingCodes", existing);
        payload.put("answers", CodingSuggestions.payload(texts.stream().map(CodingService.Text::text).toList()));
        Answer answer = callJson("coding-codebook", Prompts.CODING_VERSION, Prompts.CODEBOOK_SYSTEM, "这道开放题和它的回答（JSON）：\n" + json.write(payload),
                Prompts.CODEBOOK_SCHEMA, Effort.MEDIUM, 4000);
        return new CodebookSuggestion(CodingSuggestions.themes(answer.data(), existing), answer.model());
    }

    /** AI-15：按编码表给还没让 AI 看过的回答一批建议。建议单独存，研究者的编码不动。 */
    public CodingRun suggestCodes(Long surveyId, String itemCode) {
        requireSurvey(draftTree(surveyId));
        Map<String, Long> labels = coding.labels(surveyId, itemCode);
        if (labels.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, "CODING_NO_CODES", "先建立编码表，再让 AI 归类");
        }
        List<CodingService.Text> pending = coding.pendingForAi(surveyId, itemCode);
        if (pending.isEmpty()) {
            return new CodingRun(0, 0, 0, null);
        }
        List<Map<String, Object>> codebook = new ArrayList<>();
        labels.keySet().forEach(label -> codebook.add(Map.of("label", label)));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("question", coding.title(surveyId, itemCode));
        payload.put("codebook", codebook);
        payload.put("answers", CodingSuggestions.payload(pending.stream().map(CodingService.Text::text).toList()));
        Answer answer = callJson("coding-assign", Prompts.CODING_VERSION, Prompts.CODING_ASSIGN_SYSTEM, "编码表和回答（JSON）：\n" + json.write(payload),
                Prompts.CODING_ASSIGN_SCHEMA, Effort.MEDIUM, 8000);
        Map<Integer, Set<String>> assigned = CodingSuggestions.assignments(answer.data(), pending.size(), labels.keySet());
        Map<Long, Set<Long>> suggestions = new LinkedHashMap<>();
        assigned.forEach((index, chosen) -> {
            Set<Long> ids = new HashSet<>();
            chosen.forEach(label -> ids.add(labels.get(label)));
            suggestions.put(pending.get(index).responseId(), ids);
        });
        coding.saveAiSuggestions(itemCode, suggestions, answer.model());
        return new CodingRun(pending.size(), suggestions.size(), coding.remainingForAi(surveyId, itemCode), answer.model());
    }

    /** AI-16、AI-24、AI-25：模型只拿到统计结果，不接触答卷。没通过校验的结论打回重写一次，仍不通过就标红。 */
    public InsightResult insights(Long surveyId, List<AnalysisService.CrosstabRequest> crosstabs, List<AnalysisService.CompareRequest> comparisons,
            AnalysisService.CorrelationSelection correlation, Long versionId, String filter, boolean excludeFlagged) {
        requireSurvey(draftTree(surveyId));
        AnalysisService.Evidence evidence = analysis.evidence(surveyId, versionId, crosstabs, comparisons, correlation, filter, excludeFlagged);
        if (evidence.n() == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "NO_RESPONSES", "还没有答卷，无法生成解读");
        }
        Map<String, Map<String, Object>> robustness = attachRobustness(surveyId, versionId, crosstabs, comparisons, correlation, filter, evidence);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("evidence", evidence.items().values());
        payload.put("randomizedEvidence", evidence.randomized());
        payload.put("researchQuestions", evidence.researchQuestions());
        String user = "统计结果：\n" + json.write(payload);
        Answer answer = callJson("insights", Prompts.INSIGHT_VERSION, Prompts.INSIGHT_SYSTEM, user, Prompts.INSIGHT_SCHEMA, Effort.MEDIUM, 8000);
        String model = answer.model();
        List<Verdict> verdicts = verifier.verify(claims(answer.data()), evidence.items(), evidence.randomized());
        int attempts = 1;
        if (verdicts.stream().anyMatch(verdict -> !verdict.passed())) {
            String retry = user + "\n\n上一版结论中，这些没有通过校验，请重写这些结论，其他结论不用返回：\n" + json.write(failures(verdicts));
            Answer rewritten = callJson("insights", Prompts.INSIGHT_VERSION, Prompts.INSIGHT_SYSTEM, retry, Prompts.INSIGHT_SCHEMA, Effort.MEDIUM, 8000);
            attempts++;
            // 两次可能由不同的模型回答（主模型失败后改用备用），结论来自两次，名字都写上。
            if (rewritten.model() != null && !rewritten.model().equals(model)) {
                model = model == null ? rewritten.model() : model + "、" + rewritten.model();
            }
            List<Verdict> merged = new ArrayList<>(verdicts.stream().filter(Verdict::passed).toList());
            merged.addAll(verifier.verify(claims(rewritten.data()), evidence.items(), evidence.randomized()));
            verdicts = merged;
        }
        List<ClaimView> views = verdicts.stream()
                .map(verdict -> new ClaimView(verdict.claim().text(), verdict.claim().evidence(), verdict.passed() ? "verified" : "rejected", verdict.problems()))
                .toList();
        return new InsightResult(evidence.n(), views, attempts, model, "AI 解读，仅供参考", robustness);
    }

    /**
     * ANA-19：用同一筛选和同一批交叉表跑一次体检（不分渠道），把每项结果稳不稳写进证据，
     * 提示词要求模型引用不稳定的结果时说明在哪个条件下变化。体检只有判定，不带新的数字。
     */
    private Map<String, Map<String, Object>> attachRobustness(Long surveyId, Long versionId, List<AnalysisService.CrosstabRequest> crosstabs,
            List<AnalysisService.CompareRequest> comparisons, AnalysisService.CorrelationSelection correlation, String filter, AnalysisService.Evidence evidence) {
        // 和证据同一个版本范围：解读里说的稳不稳，指的是模型看到的那批数字。
        Map<String, Map<String, Object>> digest = Robustness.digest(analysis.robustness(surveyId, versionId, filter, crosstabs, comparisons, correlation, null));
        Map<String, Map<String, Object>> attached = new LinkedHashMap<>();
        evidence.items().forEach((id, entry) -> {
            Map<String, Object> check = digest.get(id);
            if (check != null) {
                entry.put("robustness", check);
                attached.put(id, check);
            }
        });
        return attached;
    }

    private static List<Map<String, Object>> failures(List<Verdict> verdicts) {
        List<Map<String, Object>> failures = new ArrayList<>();
        for (Verdict verdict : verdicts) {
            if (!verdict.passed()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("text", verdict.claim().text());
                entry.put("problems", verdict.problems());
                failures.add(entry);
            }
        }
        return failures;
    }

    @SuppressWarnings("unchecked")
    private static List<Claim> claims(Map<String, Object> result) {
        List<Claim> claims = new ArrayList<>();
        for (Map<String, Object> claim : maps(result.get("claims"))) {
            List<String> evidence = new ArrayList<>();
            if (claim.get("evidence") instanceof List<?> list) {
                list.forEach(entry -> evidence.add(String.valueOf(entry)));
            }
            claims.add(new Claim(String.valueOf(claim.get("text")), evidence));
        }
        return claims;
    }

    /** 一次模型调用解析出的 JSON，和实际回答的模型（主模型失败后可能是备用模型），来源记录写后者。 */
    private record Answer(Map<String, Object> data, String model) {}

    private Answer callJson(String feature, String version, String system, String user, String schema, Effort effort, int maxTokens) {
        ModelResponse response;
        try {
            response = gateway.complete(new ModelRequest(feature, version, system, user, schema, effort, maxTokens));
        } catch (ModelUnavailableException e) {
            throw unavailable(e.getMessage());
        }
        try {
            return new Answer(json.map(response.text()), response.model());
        } catch (JacksonException | IllegalArgumentException e) {
            throw unavailable("模型返回的内容无法解析");
        }
    }

    private void requireGlobal() {
        if (!enabled) {
            throw new BusinessException(HttpStatus.CONFLICT, "AI_DISABLED", "AI 功能已关闭");
        }
        if (!gateway.available()) {
            throw unavailable("还没有配置模型密钥");
        }
    }

    @SuppressWarnings("unchecked")
    private void requireSurvey(Map<String, Object> definition) {
        requireGlobal();
        if (definition.get("settings") instanceof Map<?, ?> settings && Boolean.FALSE.equals(((Map<String, Object>) settings).get("aiEnabled"))) {
            throw new BusinessException(HttpStatus.CONFLICT, "AI_DISABLED", "这份问卷关闭了 AI 功能");
        }
    }

    private static BusinessException unavailable(String message) {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI 暂时不可用：" + message + "。问卷的其他功能不受影响。");
    }

    private Map<String, Object> draftTree(Long surveyId) {
        return json.toMap(surveys.draft(surveyId).definition());
    }

    /** 作答题，按变量名索引。说明文字和量表原题不参与（量表原题不能改，也不用归类）。 */
    private static Map<String, Map<String, Object>> answerableItems(Map<String, Object> definition) {
        Map<String, Map<String, Object>> items = new LinkedHashMap<>();
        for (Map<String, Object> block : maps(definition.get("blocks"))) {
            for (Map<String, Object> item : maps(block.get("items"))) {
                boolean scaleItem = item.get("origin") instanceof Map<?, ?> origin && "scale".equals(origin.get("type"));
                if (item.get("code") instanceof String code && !"note".equals(item.get("type")) && !scaleItem) {
                    items.put(code, item);
                }
            }
        }
        return items;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        return value instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }
}
