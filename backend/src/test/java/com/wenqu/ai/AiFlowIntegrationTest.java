package com.wenqu.ai;

import static com.wenqu.ai.IntegrationApi.API;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.wenqu.core.ai.ModelGateway;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** AI 接口的端到端测试，模型换成假网关，需要真实 MySQL，用法同 SurveyFlowIntegrationTest。 */
@SpringBootTest(properties = "wenqu.ai.enabled=true")
@AutoConfigureMockMvc
@Import(AiFlowIntegrationTest.FakeConfig.class)
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class AiFlowIntegrationTest {

    @TestConfiguration
    static class FakeConfig {
        @Bean
        @Primary
        FakeGateway fakeGateway() {
            return new FakeGateway();
        }
    }

    /** 回复里报告的实际模型，故意和 modelName() 不同：来源记录必须写实际回答的模型。 */
    static final String ANSWERED_BY = "fake-model-answered";

    /**
     * 按 feature 依次返回预设的回复，只剩最后一条时一直重复；回复是异常时抛出。
     * 回复的 model 默认是 ANSWERED_BY，answeredBy() 可以给每次调用指定（模拟中途切到备用模型）。
     */
    static class FakeGateway implements ModelGateway {
        final List<ModelRequest> requests = new ArrayList<>();
        private final Map<String, Deque<Object>> scripts = new HashMap<>();
        private final Deque<String> answeredBy = new ArrayDeque<>();

        void reset() {
            requests.clear();
            scripts.clear();
            answeredBy.clear();
        }

        void answeredBy(String... models) {
            answeredBy.clear();
            answeredBy.addAll(List.of(models));
        }

        void script(String feature, Object... replies) {
            scripts.put(feature, new ArrayDeque<>(List.of(replies)));
        }

        List<ModelRequest> of(String feature) {
            return requests.stream().filter(request -> feature.equals(request.feature())).toList();
        }

        @Override
        public ModelResponse complete(ModelRequest request) {
            requests.add(request);
            Deque<Object> script = scripts.get(request.feature());
            if (script == null || script.isEmpty()) {
                throw new IllegalStateException("没有预设 " + request.feature() + " 的回复");
            }
            Object reply = script.size() > 1 ? script.poll() : script.peek();
            if (reply instanceof RuntimeException failure) {
                throw failure;
            }
            String answered = answeredBy.isEmpty() ? ANSWERED_BY : answeredBy.poll();
            return new ModelResponse((String) reply, answered, 10, 20);
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public String modelName() {
            return "fake-model";
        }
    }

    private static final String GOOD_DRAFT = draft("{用过} = true");
    /** visibleIf 引用了不存在的变量，编译器报错。 */
    private static final String BAD_DRAFT = draft("{不存在的变量} = true");

    private static String draft(String condition) {
        return """
                {"title": "使用情况调查", "description": "", "kind": "survey", "researchQuestions": [], "pages": [
                  {"title": "第一页", "items": [
                    {"code": "用过", "type": "yes_no", "title": "你用过这个工具吗？", "required": true, "options": [], "rows": [], "visibleIf": "", "rq": [], "whyAsked": ""},
                    {"code": "次数", "type": "number", "title": "你每周使用几次？", "required": true, "options": [], "rows": [], "visibleIf": "%s", "rq": [], "whyAsked": ""}
                  ]}
                ]}""".formatted(condition.replace("\"", "\\\""));
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private FakeGateway model;

    private IntegrationApi api;

    @BeforeEach
    void setUp() {
        api = new IntegrationApi(mvc, json);
        model.reset();
    }

    /** classify 的缓存按题干算，题干带 suffix 避免不同用例互相命中。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> survey(boolean aiEnabled, String suffix) {
        return json.readValue("""
                {"protocolVersion": "1.0",
                 "meta": {"title": "集成测试问卷", "kind": "survey", "language": "zh-CN"},
                 "settings": {"anonymity": "anonymous", "aiEnabled": %s},
                 "blocks": [{"id": "b1", "title": "第一页", "items": [
                   {"id": "i1", "code": "题一", "type": "likert", "title": "老师讲得清楚%s", "required": true, "props": {"levels": 5, "minLabel": "完全不同意", "maxLabel": "完全同意"}},
                   {"id": "i2", "code": "题二", "type": "likert", "title": "作业量合适%s", "required": true, "props": {"levels": 5, "minLabel": "完全不同意", "maxLabel": "完全同意"}},
                   {"id": "i3", "code": "题三", "type": "likert", "title": "内容有用%s", "required": true, "props": {"levels": 5, "minLabel": "完全不同意", "maxLabel": "完全同意"}},
                   {"id": "i4", "code": "题四", "type": "single_choice", "title": "总体感受%s", "required": true, "props": {"choices": [{"value": "1", "label": "非常好"}, {"value": "2", "label": "一般般"}]}},
                   {"id": "i5", "code": "建议", "type": "short_text", "title": "请写下你的建议%s"}
                 ]}],
                 "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_done"}],
                 "endings": [{"id": "end_done", "title": "感谢参与"}]}"""
                .formatted(aiEnabled, suffix, suffix, suffix, suffix, suffix), Map.class);
    }

    private Map<String, Object> survey() {
        return survey(true, UUID.randomUUID().toString());
    }

    private long publishedWithResponse(String openAnswer) throws Exception {
        long id = api.published(survey());
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("题一", 4);
        answers.put("题二", 3);
        answers.put("题三", 5);
        answers.put("题四", "1");
        answers.put("建议", openAnswer);
        api.submit(api.start(api.fillCode(id)), answers, List.of("b1"));
        return id;
    }

    private static String claims(String... claims) {
        return "{\"claims\": [" + String.join(", ", claims) + "]}";
    }

    private static String claim(String text, String evidence) {
        return "{\"text\": \"" + text + "\", \"evidence\": [\"" + evidence + "\"]}";
    }

    private ResultActions generate() throws Exception {
        return api.send(post(API + "/ai/surveys/generate"), Map.of("goal", "了解学生使用工具的情况", "kind", "survey"));
    }

    private ResultActions review(long id) throws Exception {
        return api.send(post(API + "/ai/surveys/" + id + "/review"));
    }

    private ResultActions classify(long id, String framework) throws Exception {
        return api.send(post(API + "/ai/surveys/" + id + "/classify"), Map.of("framework", framework));
    }

    private ResultActions insights(long id) throws Exception {
        return api.send(post(API + "/ai/surveys/" + id + "/insights"), Map.of());
    }

    // ---------- 状态 ----------

    @Test
    void statusReportsTheGateway() throws Exception {
        api.send(get(API + "/ai/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.model").value("fake-model"))
                .andExpect(jsonPath("$.fallbackModel").value(nullValue()));
    }

    // ---------- generate ----------

    @Test
    void generateRepairsCompileErrors() throws Exception {
        model.script("generate", BAD_DRAFT, GOOD_DRAFT);
        // 第一次由主模型回答，修复那次由备用模型回答，结果和来源都写最终那次的模型。
        model.answeredBy("primary-model", "backup-model");

        generate()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts").value(2))
                .andExpect(jsonPath("$.report.canPublish").value(true))
                .andExpect(jsonPath("$.model").value("backup-model"))
                .andExpect(jsonPath("$.definition.blocks[0].items[0].origin.model").value("backup-model"))
                .andExpect(jsonPath("$.definition.blocks[0].items[1].origin.type").value("ai_draft"))
                .andExpect(jsonPath("$.definition.blocks[0].items[1].visibleIf").value("{用过} = true"));

        List<ModelGateway.ModelRequest> requests = model.of("generate");
        assertThat(requests).hasSize(2);
        // 第二次要把上一版草稿和编译错误发回去。
        assertThat(requests.get(1).user()).contains("上一版草稿", "不存在的变量", "CHK-");
    }

    @Test
    void generateStopsAfterTwoRepairs() throws Exception {
        model.script("generate", BAD_DRAFT);

        generate()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts").value(3))
                .andExpect(jsonPath("$.report.canPublish").value(false));

        assertThat(model.of("generate")).hasSize(3);
    }

    @Test
    void generateSucceedsFirstTime() throws Exception {
        model.script("generate", GOOD_DRAFT);

        generate().andExpect(status().isOk()).andExpect(jsonPath("$.attempts").value(1)).andExpect(jsonPath("$.report.canPublish").value(true));
    }

    // ---------- review ----------

    @Test
    void reviewDropsInventedExcerpts() throws Exception {
        long id = api.draft(survey());
        model.script("review", """
                {"issues": [
                  {"code": "题一", "type": "leading", "evidence": "老师讲得", "suggestion": "改成中性表述"},
                  {"code": "题四", "type": "ambiguous", "evidence": "一般般", "suggestion": "换一个选项"},
                  {"code": "题二", "type": "leading", "evidence": "题目里根本没有这句话", "suggestion": "编造的问题"},
                  {"code": "题三", "type": "other", "evidence": "", "suggestion": "空摘录"},
                  {"code": "不存在的题", "type": "other", "evidence": "老师讲得", "suggestion": "题不存在"}
                ]}""");

        review(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues", hasSize(2)))
                .andExpect(jsonPath("$.issues[0].itemId").value("i1"))
                .andExpect(jsonPath("$.issues[0].code").value("题一"))
                .andExpect(jsonPath("$.issues[0].type").value("leading"))
                .andExpect(jsonPath("$.issues[0].evidence").value("老师讲得"))
                .andExpect(jsonPath("$.issues[1].itemId").value("i4"))
                .andExpect(jsonPath("$.model").value(ANSWERED_BY));
    }

    // ---------- classify ----------

    private static final String CLASSIFIED = """
            {"results": [
              {"code": "题一", "dimension": "organization", "direction": "positive", "confidence": 0.69, "reason": "把握不够"},
              {"code": "题二", "dimension": "workload", "direction": "reverse", "confidence": 0.7, "reason": "刚好达标"},
              {"code": "题三", "dimension": "no_such_dimension", "direction": "positive", "confidence": 0.95, "reason": "维度不存在"},
              {"code": "题四", "dimension": "", "direction": "positive", "confidence": 0.8, "reason": "都不合适"},
              {"code": "建议", "dimension": "learning", "direction": "positive", "confidence": 0.9, "reason": "能归类"}
            ]}""";

    @Test
    void classifyAppliesThresholdAndDimensionCheck() throws Exception {
        long id = api.draft(survey());
        model.script("classify", CLASSIFIED);

        classify(id, "framework-seeq")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[?(@.code == '题一')].status").value(hasItem("unclassified")))
                .andExpect(jsonPath("$[?(@.code == '题一')].confidence").value(hasItem(0.69)))
                .andExpect(jsonPath("$[0].dimension").value(nullValue()))
                .andExpect(jsonPath("$[0].direction").value(nullValue()))
                .andExpect(jsonPath("$[?(@.code == '题二')].status").value(hasItem("suggested")))
                .andExpect(jsonPath("$[?(@.code == '题二')].dimension").value(hasItem("workload")))
                .andExpect(jsonPath("$[?(@.code == '题二')].direction").value(hasItem("reverse")))
                .andExpect(jsonPath("$[?(@.code == '题三')].status").value(hasItem("unclassified")))
                .andExpect(jsonPath("$[?(@.code == '题四')].status").value(hasItem("unclassified")))
                .andExpect(jsonPath("$[?(@.code == '建议')].status").value(hasItem("suggested")))
                .andExpect(jsonPath("$[0].model").value(ANSWERED_BY));
        assertThat(model.of("classify")).hasSize(1);
    }

    @Test
    void classifyCachesByFrameworkAndTitle() throws Exception {
        long id = api.draft(survey());
        model.script("classify", CLASSIFIED);

        classify(id, "framework-seeq").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(5)));
        classify(id, "framework-seeq")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[?(@.code == '题二')].status").value(hasItem("suggested")));
        assertThat(model.of("classify")).hasSize(1);

        // 换一个框架要重新请求。
        classify(id, "framework-servqual").andExpect(status().isOk());
        assertThat(model.of("classify")).hasSize(2);
    }

    @Test
    void classifyRejectsNonFrameworks() throws Exception {
        long id = api.draft(survey());

        for (String slug : List.of("sus", "scenario-canteen")) {
            classify(id, slug)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("NOT_A_FRAMEWORK"));
        }
        assertThat(model.requests).isEmpty();
    }

    // ---------- insights ----------

    @Test
    void insightsNeverSendRawAnswers() throws Exception {
        String marker = "独一无二的开放题答案" + UUID.randomUUID();
        long id = publishedWithResponse(marker);
        model.script("insights",
                claims(claim("题一的均值为 9.9。", "summary:题一")),
                claims(claim("题一的均值为 4.0。", "summary:题一")));

        insights(id).andExpect(status().isOk()).andExpect(jsonPath("$.attempts").value(2));

        List<ModelGateway.ModelRequest> requests = model.of("insights");
        assertThat(requests).hasSize(2);
        for (ModelGateway.ModelRequest request : requests) {
            assertThat(request.user()).contains("统计结果").doesNotContain(marker);
            assertThat(request.system()).doesNotContain(marker);
        }
    }

    @Test
    void failedClaimIsRewrittenOnce() throws Exception {
        long id = publishedWithResponse("随便写点什么");
        model.script("insights",
                claims(claim("题一的均值为 4.0。", "summary:题一"), claim("题二的均值为 9.9。", "summary:题二")),
                claims(claim("题二的均值为 3.0。", "summary:题二")));

        insights(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(1))
                .andExpect(jsonPath("$.attempts").value(2))
                .andExpect(jsonPath("$.notice").value("AI 解读，仅供参考"))
                .andExpect(jsonPath("$.claims", hasSize(2)))
                .andExpect(jsonPath("$.claims[0].text").value("题一的均值为 4.0。"))
                .andExpect(jsonPath("$.claims[0].status").value("verified"))
                .andExpect(jsonPath("$.claims[1].text").value("题二的均值为 3.0。"))
                .andExpect(jsonPath("$.claims[1].status").value("verified"))
                .andExpect(jsonPath("$.claims[1].problems", hasSize(0)))
                .andExpect(jsonPath("$.model").value(ANSWERED_BY));

        // 重写时告诉模型哪条没过、为什么，通过的结论不重发。
        String retry = model.of("insights").get(1).user();
        assertThat(retry).contains("题二的均值为 9.9", "数字 9.9").doesNotContain("题一的均值为 4.0");
    }

    @Test
    void insightsNameBothModelsWhenTheRewriteSwitched() throws Exception {
        long id = publishedWithResponse("随便写点什么");
        model.script("insights",
                claims(claim("题一的均值为 4.0。", "summary:题一"), claim("题二的均值为 9.9。", "summary:题二")),
                claims(claim("题二的均值为 3.0。", "summary:题二")));
        model.answeredBy("primary-model", "backup-model");

        insights(id).andExpect(status().isOk()).andExpect(jsonPath("$.attempts").value(2)).andExpect(jsonPath("$.model").value("primary-model、backup-model"));
    }

    @Test
    void claimThatStaysWrongIsRejected() throws Exception {
        long id = publishedWithResponse("随便写点什么");
        model.script("insights", claims(claim("题一的均值为 9.9。", "summary:题一")));

        insights(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts").value(2))
                .andExpect(jsonPath("$.claims", hasSize(1)))
                .andExpect(jsonPath("$.claims[0].status").value("rejected"))
                .andExpect(jsonPath("$.claims[0].problems[0]").value("数字 9.9 在所引证据里找不到"));
        assertThat(model.of("insights")).hasSize(2);
    }

    @Test
    void strongWordOnSmallSampleIsRejected() throws Exception {
        long id = publishedWithResponse("随便写点什么");
        // 只有 1 份答卷，样本少于 30。
        model.script("insights", claims(claim("题一的得分显著偏高。", "summary:题一")));

        insights(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claims[0].status").value("rejected"))
                .andExpect(jsonPath("$.claims[0].problems[0]").value("证据不显著或样本少于 30，不能用“显著”"));
    }

    @Test
    void allGoodClaimsNeedOneCall() throws Exception {
        long id = publishedWithResponse("随便写点什么");
        model.script("insights", claims(claim("题一的均值为 4.0。", "summary:题一")));

        insights(id).andExpect(status().isOk()).andExpect(jsonPath("$.attempts").value(1)).andExpect(jsonPath("$.claims[0].status").value("verified"))
                .andExpect(jsonPath("$.model").value(ANSWERED_BY));
        assertThat(model.of("insights")).hasSize(1);
    }

    /**
     * 相关分析进证据（ANA-13）：每一对一条，编号 correlation:甲~乙。题一和题二答得一模一样，斯皮尔曼 ρ = 1.0。
     * 数字对得上的结论通过；相关不是随机分组，因果措辞被拦下。
     */
    @Test
    void correlationPairsAreEvidenceAndCausalWordingIsRejected() throws Exception {
        long id = api.published(survey());
        String code = api.fillCode(id);
        for (int i = 0; i < 10; i++) {
            int value = i % 5 + 1;
            Map<String, Object> answers = new LinkedHashMap<>();
            answers.put("题一", value);
            answers.put("题二", value);
            answers.put("题三", 3);
            answers.put("题四", "1");
            api.submit(api.start(code), answers, List.of("b1"));
        }
        String evidence = "correlation:题一~题二";
        model.script("insights",
                claims(claim("题一和题二正相关，r 为 1.0。", evidence), claim("题一提高了题二。", evidence)),
                claims(claim("题一提高了题二。", evidence)));

        api.send(post(API + "/ai/surveys/" + id + "/insights"), Map.of("correlation", Map.of("variables", List.of("题一", "题二"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claims[0].status").value("verified"))
                .andExpect(jsonPath("$.claims[1].status").value("rejected"))
                .andExpect(jsonPath("$.claims[1].problems[0]").value("这不是随机分组的比较，不能用因果措辞“提高了”"))
                // 体检也带上了这一对
                .andExpect(jsonPath("$.robustness['" + evidence + "'].overall").exists());
        String sent = model.of("insights").get(0).user();
        assertThat(sent).contains("\"id\":\"" + evidence + "\"", "\"type\":\"correlation\"", "\"method\":\"spearman\"");

        api.send(post(API + "/ai/surveys/" + id + "/insights"), Map.of("correlation", Map.of("variables", List.of("题一", "建议"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CORRELATION_INVALID"));
    }

    @Test
    void insightsNeedResponses() throws Exception {
        long id = api.published(survey());

        insights(id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_RESPONSES"));
        assertThat(model.requests).isEmpty();
    }

    // ---------- 起草的背景题 ----------

    @Test
    void generateTagsBackgroundItems() throws Exception {
        model.script("generate", """
                {"title": "学习情况", "description": "", "kind": "survey", "researchQuestions": [], "pages": [
                  {"title": "第一页", "items": [
                    {"code": "年级", "type": "single_choice", "title": "你现在读几年级？", "required": true, "options": ["大一", "大二"], "rows": [], "visibleIf": "", "rq": [], "whyAsked": "", "background": true},
                    {"code": "时长", "type": "number", "title": "你每周学习几小时？", "required": true, "options": [], "rows": [], "visibleIf": "", "rq": [], "whyAsked": "", "background": false}
                  ]}
                ]}""");

        generate()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.definition.blocks[0].items[0].tags", hasSize(1)))
                .andExpect(jsonPath("$.definition.blocks[0].items[0].tags[0]").value("background"))
                .andExpect(jsonPath("$.definition.blocks[0].items[0].origin.promptVersion").value("survey-draft-2"))
                .andExpect(jsonPath("$.definition.blocks[0].items[1].tags").doesNotExist());
        assertThat(model.of("generate").get(0).promptVersion()).isEqualTo("survey-draft-2");
        assertThat(model.of("generate").get(0).jsonSchema()).contains("\"background\"");
    }

    // ---------- suggest-items ----------

    private static final String SCALE_MARKER = "量表原题不能发给模型";

    /** 研究问卷：两页，第一页有一道自编题和两道量表原题，有一个隐藏字段“渠道”。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> researchSurvey() {
        return json.readValue("""
                {"protocolVersion": "1.0",
                 "meta": {"title": "学习投入研究", "description": "了解学习时长", "kind": "research", "language": "zh-CN"},
                 "settings": {"anonymity": "anonymous", "aiEnabled": true},
                 "researchQuestions": [
                   {"id": "rq1", "text": "学习时长和满意度有关吗", "analysisPlan": "相关分析"},
                   {"id": "rq2", "text": "学生如何获取学习资料"}],
                 "hiddenFields": [{"name": "渠道", "source": "url"}],
                 "blocks": [
                   {"id": "b1", "title": "第一页", "items": [
                     {"id": "i1", "code": "时长", "type": "number", "title": "你每周学习几小时？", "rq": ["rq1"]},
                     {"id": "i2", "code": "SUS1", "type": "likert", "title": "%s 一", "props": {"levels": 5, "minLabel": "完全不同意", "maxLabel": "完全同意"},
                      "origin": {"type": "scale", "scaleId": "sus", "scaleVersion": "1", "itemId": "1", "textHash": "x"}},
                     {"id": "i3", "code": "SUS2", "type": "likert", "title": "%s 二", "props": {"levels": 5, "minLabel": "完全不同意", "maxLabel": "完全同意"},
                      "origin": {"type": "scale", "scaleId": "sus", "scaleVersion": "1", "itemId": "2", "textHash": "x"}}]},
                   {"id": "b2", "title": "第二页", "items": [
                     {"id": "s_1", "code": "满意", "type": "likert", "title": "我对自己的学习状态满意", "rq": ["rq1"], "tags": ["background"],
                      "props": {"levels": 5, "minLabel": "完全不同意", "maxLabel": "完全同意"}}]}],
                 "flow": [{"type": "block", "block": "b1"}, {"type": "block", "block": "b2"}, {"type": "end", "ending": "end_done"}],
                 "endings": [{"id": "end_done", "title": "感谢参与"}]}""".formatted(SCALE_MARKER, SCALE_MARKER), Map.class);
    }

    private static String suggestion(String code, String type, String title, String options, String rq, boolean background) {
        return """
                {"code": "%s", "type": "%s", "title": "%s", "required": false, "options": %s, "rows": [], "rq": %s, "whyAsked": "", "background": %s, "reason": "补上缺口"}"""
                .formatted(code, type, title, options, rq, background);
    }

    private static String suggestions(String... items) {
        return "{\"items\": [" + String.join(", ", items) + "]}";
    }

    private ResultActions suggest(long id, Map<String, Object> body) throws Exception {
        return api.send(post(API + "/ai/surveys/" + id + "/suggest-items"), body);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sentPayload(String feature) {
        String user = model.of(feature).get(0).user();
        return json.readValue(user.substring(user.indexOf('\n') + 1), Map.class);
    }

    private static String sha256(String text) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void suggestValidatesTheTarget() throws Exception {
        long id = api.draft(researchSurvey());

        suggest(id, Map.of()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SUGGEST_NEEDS_TARGET"));
        suggest(id, Map.of("hint", "   ")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SUGGEST_NEEDS_TARGET"));
        suggest(id, Map.of("rq", "rq9")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RQ_NOT_FOUND"));
        suggest(id, Map.of("rq", "rq1", "blockId", "b9")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BLOCK_NOT_FOUND"));
        assertThat(model.requests).isEmpty();
    }

    @Test
    void suggestDropsBrokenCandidatesAndKeepsWarnings() throws Exception {
        long id = api.draft(researchSurvey());
        model.script("suggest", suggestions(
                suggestion("时段", "single_choice", "你通常在什么时段学习？", "[\"上午\", \"下午\", \"晚上\"]", "[]", false),
                // 选项为空，编译器报错。
                suggestion("方式", "single_choice", "你最常用的学习方式是什么？", "[]", "[]", false),
                // whyAsked 超过 200 字，协议校验报错（位置是 JSON 路径）。
                suggestion("设备", "single_choice", "你用什么设备学习？", "[\"电脑\", \"手机\"]", "[]", false)
                        .replace("\"whyAsked\": \"\"", "\"whyAsked\": \"" + "长".repeat(201) + "\""),
                // 选项文字全是空白，转换后没有选项，编译器报错。
                suggestion("环境", "single_choice", "你在哪里学习？", "[\" \", \"\"]", "[]", false),
                // 匿名问卷收集微信号，编译器给警告。
                suggestion("联系", "short_text", "请留下你的微信号", "[]", "[\"rq2\"]", false),
                // 和已有题干只差空白。
                suggestion("时长", "number", "你每周 学习几小时？", "[]", "[]", false),
                suggestion("同意", "consent", "我同意参与", "[]", "[]", false),
                // 变量名和隐藏字段冲突；背景题不补 rq。
                suggestion("渠道", "single_choice", "你是几年级学生？", "[\"大一\", \"大二\"]", "[]", true)));

        suggest(id, Map.of("rq", "rq1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value(ANSWERED_BY))
                .andExpect(jsonPath("$.dropped").value(5))
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[0].item.id").doesNotExist())
                .andExpect(jsonPath("$.items[0].item.code").value("时段"))
                .andExpect(jsonPath("$.items[0].item.rq[0]").value("rq1"))
                .andExpect(jsonPath("$.items[0].item.props.choices[2].value").value("3"))
                .andExpect(jsonPath("$.items[0].item.origin.type").value("ai_draft"))
                .andExpect(jsonPath("$.items[0].item.origin.model").value(ANSWERED_BY))
                .andExpect(jsonPath("$.items[0].item.origin.promptVersion").value("item-suggest-1"))
                .andExpect(jsonPath("$.items[0].item.origin.draftHash").value(sha256("你通常在什么时段学习？")))
                .andExpect(jsonPath("$.items[0].reason").value("补上缺口"))
                .andExpect(jsonPath("$.items[0].warnings", hasSize(0)))
                .andExpect(jsonPath("$.items[1].item.code").value("联系"))
                .andExpect(jsonPath("$.items[1].item.rq[0]").value("rq2"))
                .andExpect(jsonPath("$.items[1].warnings", hasItem("问卷声明匿名，但这道题在收集“微信号”")))
                .andExpect(jsonPath("$.items[2].item.code").value("渠道_2"))
                .andExpect(jsonPath("$.items[2].item.tags[0]").value("background"))
                .andExpect(jsonPath("$.items[2].item.rq").doesNotExist());
    }

    @Test
    @SuppressWarnings("unchecked")
    void suggestSendsStructureButNotScaleText() throws Exception {
        long id = api.draft(researchSurvey());
        model.script("suggest", suggestions());

        suggest(id, Map.of("rq", "rq1", "hint", "补充学习环境的题", "count", 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.dropped").value(0));

        ModelGateway.ModelRequest request = model.of("suggest").get(0);
        assertThat(request.promptVersion()).isEqualTo("item-suggest-1");
        assertThat(request.user()).doesNotContain(SCALE_MARKER);
        Map<String, Object> payload = sentPayload("suggest");
        assertThat(payload.get("survey")).isEqualTo(Map.of("title", "学习投入研究", "description", "了解学习时长", "kind", "research"));
        assertThat(payload.get("target")).isEqualTo(Map.of(
                "rq", Map.of("id", "rq1", "text", "学习时长和满意度有关吗", "analysisPlan", "相关分析"),
                "blockTitle", "第二页",
                "hint", "补充学习环境的题"));
        assertThat(payload.get("scaleItems")).isEqualTo(List.of(Map.of("scaleId", "sus", "count", 2)));
        assertThat(payload.get("count")).isEqualTo(3);
        assertThat((List<Map<String, Object>>) payload.get("existingItems")).containsExactly(
                Map.of("code", "时长", "type", "number", "title", "你每周学习几小时？", "options", List.of(), "rq", List.of("rq1"), "background", false),
                Map.of("code", "满意", "type", "likert", "title", "我对自己的学习状态满意", "options", List.of(), "rq", List.of("rq1"), "background", true));
        assertThat((List<Map<String, Object>>) payload.get("researchQuestions")).hasSize(2);
    }

    @Test
    void suggestUsesTheGivenBlockAndCutsToCount() throws Exception {
        long id = api.draft(researchSurvey());
        model.script("suggest", suggestions(
                suggestion("甲", "short_text", "题一", "[]", "[]", false),
                suggestion("乙", "short_text", "题二", "[]", "[]", false),
                suggestion("丙", "short_text", "题三", "[]", "[]", false)));

        suggest(id, Map.of("hint", "随便补几道", "blockId", "b1", "count", 2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.dropped").value(0))
                .andExpect(jsonPath("$.items[1].item.code").value("乙"))
                // 没指定研究问题，题目也没写，编译器提示它没有挂靠研究问题。
                .andExpect(jsonPath("$.items[0].warnings[0]").value("这道题没有挂靠任何研究问题。如果它回答不了研究问题，可以考虑删掉"));
        assertThat(sentPayload("suggest").get("target")).isEqualTo(Map.of("blockTitle", "第一页", "hint", "随便补几道"));
    }

    @Test
    void suggestRejectsOutOfRangeCount() throws Exception {
        long id = api.draft(researchSurvey());

        suggest(id, Map.of("hint", "补题", "count", 7)).andExpect(status().isBadRequest());
        suggest(id, Map.of("hint", "补题", "count", 0)).andExpect(status().isBadRequest());
        suggest(id, Map.of("hint", "字".repeat(501))).andExpect(status().isBadRequest());
        assertThat(model.requests).isEmpty();
    }

    // ---------- review 的改写和语境 ----------

    @Test
    void reviewValidatesRewrites() throws Exception {
        long id = api.draft(survey());
        String longTitle = "字".repeat(301);
        model.script("review", """
                {"issues": [
                  {"code": "题四", "type": "incomplete_options", "evidence": "一般般", "suggestion": "补全选项",
                   "rewrite": {"title": "你对这门课的总体感受是？", "options": ["很好", "一般", "较差"]}},
                  {"code": "题四", "type": "ambiguous", "evidence": "非常好", "suggestion": "选项重复",
                   "rewrite": {"title": "你对这门课的整体评价是？", "options": ["很好", "很好"]}},
                  {"code": "题四", "type": "ambiguous", "evidence": "非常好", "suggestion": "只有一个选项",
                   "rewrite": {"title": "你怎么评价这门课？", "options": ["很好"]}},
                  {"code": "题一", "type": "leading", "evidence": "老师讲得", "suggestion": "空题干",
                   "rewrite": {"title": "   ", "options": []}},
                  {"code": "题三", "type": "ambiguous", "evidence": "内容有用", "suggestion": "太长",
                   "rewrite": {"title": "%s", "options": []}},
                  {"code": "建议", "type": "ambiguous", "evidence": "建议", "suggestion": "非选项题不改选项",
                   "rewrite": {"title": "请写下你对课程的建议", "options": ["甲", "乙"]}}
                ]}""".formatted(longTitle));

        review(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues", hasSize(6)))
                .andExpect(jsonPath("$.issues[0].rewrite.title").value("你对这门课的总体感受是？"))
                .andExpect(jsonPath("$.issues[0].rewrite.options", hasSize(3)))
                .andExpect(jsonPath("$.issues[0].rewrite.options[2]").value("较差"))
                .andExpect(jsonPath("$.issues[0].origin.type").value("ai_draft"))
                .andExpect(jsonPath("$.issues[0].origin.model").value(ANSWERED_BY))
                .andExpect(jsonPath("$.issues[0].origin.promptVersion").value("wording-review-2"))
                .andExpect(jsonPath("$.issues[0].origin.draftHash").value(sha256("你对这门课的总体感受是？")))
                .andExpect(jsonPath("$.issues[1].rewrite.title").value("你对这门课的整体评价是？"))
                .andExpect(jsonPath("$.issues[1].rewrite.options", hasSize(0)))
                .andExpect(jsonPath("$.issues[2].rewrite.options", hasSize(0)))
                .andExpect(jsonPath("$.issues[3].rewrite").value(nullValue()))
                .andExpect(jsonPath("$.issues[3].origin").value(nullValue()))
                .andExpect(jsonPath("$.issues[4].rewrite").value(nullValue()))
                .andExpect(jsonPath("$.issues[5].rewrite.title").value("请写下你对课程的建议"))
                .andExpect(jsonPath("$.issues[5].rewrite.options", hasSize(0)))
                .andExpect(jsonPath("$.issues[5].origin.draftHash").value(sha256("请写下你对课程的建议")));
    }

    @Test
    void reviewRewriteSameAsOriginalBecomesNull() throws Exception {
        String suffix = UUID.randomUUID().toString();
        long id = api.draft(survey(true, suffix));
        model.script("review", """
                {"issues": [
                  {"code": "题二", "type": "ambiguous", "evidence": "作业量", "suggestion": "原样",
                   "rewrite": {"title": " 作业量合适%s ", "options": ["甲", "乙"]}},
                  {"code": "题四", "type": "ambiguous", "evidence": "一般般", "suggestion": "原样",
                   "rewrite": {"title": "总体感受%s", "options": ["非常好", "一般般"]}}
                ]}""".formatted(suffix, suffix));

        review(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues", hasSize(2)))
                .andExpect(jsonPath("$.issues[0].rewrite").value(nullValue()))
                .andExpect(jsonPath("$.issues[0].origin").value(nullValue()))
                .andExpect(jsonPath("$.issues[1].rewrite").value(nullValue()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void reviewSendsShownWhenAndRandomGroups() throws Exception {
        Map<String, Object> definition = json.readValue("""
                {"protocolVersion": "1.0",
                 "meta": {"title": "措辞实验", "kind": "research", "language": "zh-CN"},
                 "settings": {"anonymity": "anonymous", "aiEnabled": true},
                 "blocks": [
                   {"id": "b1", "title": "开始", "items": [{"id": "i1", "code": "用过", "type": "yes_no", "title": "你用过这个工具吗？"}]},
                   {"id": "b2", "title": "使用", "items": [{"id": "i2", "code": "次数", "type": "number", "title": "你每周使用几次？", "visibleIf": "{用过} = true"}]},
                   {"id": "bA", "title": "A", "items": [{"id": "iA", "code": "感受A", "type": "likert", "title": "这个工具让学习变轻松了", "props": {"levels": 5, "minLabel": "完全不同意", "maxLabel": "完全同意"}}]},
                   {"id": "bB", "title": "B", "items": [{"id": "iB", "code": "感受B", "type": "likert", "title": "这个工具让学习变复杂了", "props": {"levels": 5, "minLabel": "完全不同意", "maxLabel": "完全同意"}}]},
                   {"id": "bX", "title": "X", "items": [{"id": "iX", "code": "图片", "type": "short_text", "title": "看完图片你想到什么？"}]},
                   {"id": "bY", "title": "Y", "items": [{"id": "iY", "code": "文字", "type": "short_text", "title": "看完文字你想到什么？"}]}],
                 "flow": [
                   {"type": "block", "block": "b1"},
                   {"type": "block", "block": "b2"},
                   {"type": "branch", "id": "br", "when": "{用过} = true", "then": [
                     {"type": "randomizer", "id": "r_outer", "mode": "assign", "saveAs": "场景", "arms": [
                       {"value": "a", "label": "场景 A", "flow": [
                         {"type": "block", "block": "bA"},
                         {"type": "randomizer", "id": "r_inner", "mode": "assign", "arms": [
                           {"value": "x", "label": "图片版", "flow": [{"type": "block", "block": "bX"}]},
                           {"value": "y", "label": "文字版", "flow": [{"type": "block", "block": "bY"}]}]}]},
                       {"value": "b", "label": "场景 B", "flow": [{"type": "block", "block": "bB"}]}]}]},
                   {"type": "end", "ending": "end_done"}],
                 "endings": [{"id": "end_done", "title": "感谢参与"}]}""", Map.class);
        long id = api.draft(definition);
        model.script("review", "{\"issues\": []}");

        review(id).andExpect(status().isOk()).andExpect(jsonPath("$.issues", hasSize(0)));

        ModelGateway.ModelRequest request = model.of("review").get(0);
        assertThat(request.promptVersion()).isEqualTo("wording-review-2");
        assertThat(request.system()).contains("group", "shownWhen");
        String user = request.user();
        List<Map<String, Object>> sent = json.readValue(user.substring(user.indexOf('\n') + 1), List.class);
        assertThat(sent).containsExactly(
                Map.of("code", "用过", "title", "你用过这个工具吗？", "options", List.of()),
                Map.of("code", "次数", "title", "你每周使用几次？", "options", List.of(), "shownWhen", "{用过} = true"),
                Map.of("code", "感受A", "title", "这个工具让学习变轻松了", "options", List.of(), "group", "随机分组「场景」的「场景 A」组"),
                Map.of("code", "感受B", "title", "这个工具让学习变复杂了", "options", List.of(), "group", "随机分组「场景」的「场景 B」组"),
                Map.of("code", "图片", "title", "看完图片你想到什么？", "options", List.of(),
                        "group", "随机分组「场景」的「场景 A」组，随机分组「r_inner」的「图片版」组"),
                Map.of("code", "文字", "title", "看完文字你想到什么？", "options", List.of(),
                        "group", "随机分组「场景」的「场景 A」组，随机分组「r_inner」的「文字版」组"));
    }

    // ---------- 关闭和失败 ----------

    @Test
    void surveyLevelAiSwitchIsRespected() throws Exception {
        Map<String, Object> disabled = survey(false, UUID.randomUUID().toString());
        long id = api.draft(disabled);

        for (ResultActions result : List.of(review(id), classify(id, "framework-seeq"), insights(id), suggest(id, Map.of("hint", "补题")))) {
            result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AI_DISABLED"));
        }
        assertThat(model.requests).isEmpty();
    }

    @Test
    void gatewayFailureBecomes503() throws Exception {
        long draft = api.draft(survey());
        long published = publishedWithResponse("随便写点什么");
        for (String feature : List.of("generate", "review", "classify", "insights", "suggest")) {
            model.script(feature, new ModelGateway.ModelUnavailableException("网络错误"));
        }

        for (ResultActions result : List.of(generate(), review(draft), classify(draft, "framework-seeq"), insights(published), suggest(draft, Map.of("hint", "补题")))) {
            result.andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        }
    }

    @Test
    void nonJsonReplyBecomes503() throws Exception {
        long draft = api.draft(survey());
        long published = publishedWithResponse("随便写点什么");
        for (String feature : List.of("generate", "review", "classify", "insights", "suggest")) {
            model.script(feature, "这不是 JSON");
        }

        for (ResultActions result : List.of(generate(), review(draft), classify(draft, "framework-seeq"), insights(published), suggest(draft, Map.of("hint", "补题")))) {
            result.andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
        }
    }
}
