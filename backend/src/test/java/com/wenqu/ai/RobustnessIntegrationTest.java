package com.wenqu.ai;

import static com.wenqu.ai.IntegrationApi.API;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.wenqu.core.ai.ModelGateway;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/**
 * 结论体检（ANA-19）的接口测试，以及它怎么接进 AI 解读。模型换成 AiFlowIntegrationTest 的假网关，需要真实 MySQL。
 *
 * <pre>
 * 每个用例新建一份问卷，答卷是：
 *   12 份 来源=微信，满意 4，组 1           正常
 *   10 份 来源=QQ，  满意 2，组 2           正常
 *    3 份 来源=微信，满意 1，组 2，用时 1ms  SEC-03 过快，可疑
 *    2 份 来源=QQ，  满意 5，组 1，注意力题答错 SEC-05，可疑但不算过快
 * 满意的基线：(12×4 + 10×2 + 3×1 + 2×5) / 27 = 81/27 = 3.00，
 *   离差平方和 12×1 + 10×1 + 3×4 + 2×4 = 42，sd = sqrt(42/26) = 1.27。
 * 排除可疑：68/22 = 3.09，d = 0.09/1.27 = 0.07 → stable。
 * 排除过快：78/24 = 3.25，d = 0.25/1.27 = 0.197 → stable。
 * 渠道微信：(48+3)/15 = 3.40，d = 0.40/1.27 = 0.31 → shifted；QQ：(20+10)/12 = 2.50，d = -0.39 → shifted。
 * </pre>
 */
@SpringBootTest(properties = "wenqu.ai.enabled=true")
@AutoConfigureMockMvc
@Import(AiFlowIntegrationTest.FakeConfig.class)
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class RobustnessIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @Autowired
    private AiFlowIntegrationTest.FakeGateway model;

    private IntegrationApi api;

    @BeforeEach
    void setUp() {
        api = new IntegrationApi(mvc, json);
        model.reset();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> survey() {
        return json.readValue("""
                {"protocolVersion": "1.0",
                 "meta": {"title": "体检集成测试", "kind": "survey", "language": "zh-CN"},
                 "settings": {"anonymity": "anonymous", "aiEnabled": true},
                 "hiddenFields": [{"name": "来源", "source": "url"}],
                 "blocks": [{"id": "b1", "title": "第一页", "items": [
                   {"id": "i1", "code": "满意", "type": "likert", "title": "我对课程满意%s", "required": true, "props": {"levels": 5, "minLabel": "完全不同意", "maxLabel": "完全同意"}},
                   {"id": "i2", "code": "组", "type": "single_choice", "title": "你在哪个组", "required": true, "props": {"choices": [{"value": "1", "label": "甲组"}, {"value": "2", "label": "乙组"}]}},
                   {"id": "i3", "code": "注意", "type": "single_choice", "title": "这一题请选“二”", "required": true, "tags": ["attention-check"],
                    "props": {"expected": "2", "choices": [{"value": "1", "label": "一"}, {"value": "2", "label": "二"}, {"value": "3", "label": "三"}]}}
                 ]}],
                 "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_done"}],
                 "endings": [{"id": "end_done", "title": "感谢参与"}]}"""
                .formatted(UUID.randomUUID()), Map.class);
    }

    private void respond(String code, int count, String source, int satisfied, String group, String attention, long durationMs) throws Exception {
        for (int i = 0; i < count; i++) {
            Map<String, Object> start = Map.of("clientToken", UUID.randomUUID().toString(), "hidden", Map.of("来源", source));
            Map<String, Object> session = com.jayway.jsonpath.JsonPath.read(IntegrationApi.text(
                    api.send(post(API + "/public/f/" + code + "/sessions"), start).andExpect(status().isOk())), "$");
            Map<String, Object> answers = new LinkedHashMap<>();
            answers.put("满意", satisfied);
            answers.put("组", group);
            answers.put("注意", attention);
            api.send(post(API + "/public/sessions/" + session.get("sessionId") + "/submit"), Map.of("answers", answers, "path", List.of("b1"), "durationMs", durationMs))
                    .andExpect(status().isOk());
        }
    }

    private long publishedWithResponses() throws Exception {
        long id = api.published(survey());
        String code = api.fillCode(id);
        respond(code, 12, "微信", 4, "1", "2", 600000);
        respond(code, 10, "QQ", 2, "2", "2", 600000);
        respond(code, 3, "微信", 1, "2", "2", 1);
        respond(code, 2, "QQ", 5, "1", "1", 600000);
        return id;
    }

    private ResultActions robustness(long id, Map<String, Object> body) throws Exception {
        return api.send(post(API + "/surveys/" + id + "/analysis/robustness"), body);
    }

    @Test
    void checksScenariosAgainstTheFullBaseline() throws Exception {
        long id = publishedWithResponses();

        robustness(id, Map.of("crosstabs", List.of(Map.of("row", "组", "column", "满意"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baseline.n").value(27))
                .andExpect(jsonPath("$.channel").value(nullValue()))
                .andExpect(jsonPath("$.scenarios", hasSize(2)))
                .andExpect(jsonPath("$.scenarios[0].id").value("exclude_flagged"))
                .andExpect(jsonPath("$.scenarios[0].n").value(22))
                .andExpect(jsonPath("$.scenarios[0].excluded").value(5))
                .andExpect(jsonPath("$.scenarios[1].id").value("exclude_speeding"))
                .andExpect(jsonPath("$.scenarios[1].n").value(24))
                .andExpect(jsonPath("$.scenarios[1].excluded").value(3))
                // 注意力题不体检，剩下满意、组和一张交叉表。
                .andExpect(jsonPath("$.summary.total").value(3))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:注意')]", hasSize(0)))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].baseline.mean").value(3.0))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].baseline.sd").value(1.27))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].results[0].mean").value(3.09))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].results[0].d").value(0.07))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].results[1].mean").value(3.25))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].overall").value("stable"))
                .andExpect(jsonPath("$.findings[?(@.id == 'crosstab:组:满意')].baseline.n").value(27));
    }

    @Test
    void hiddenFieldSplitsChannels() throws Exception {
        long id = publishedWithResponses();

        robustness(id, Map.of("crosstabs", List.of(), "channel", "来源"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel").value("来源"))
                .andExpect(jsonPath("$.scenarios", hasSize(4)))
                .andExpect(jsonPath("$.scenarios[2].id").value("channel:微信"))
                .andExpect(jsonPath("$.scenarios[2].n").value(15))
                .andExpect(jsonPath("$.scenarios[3].id").value("channel:QQ"))
                .andExpect(jsonPath("$.scenarios[3].n").value(12))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].results[2].mean").value(3.4))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].results[2].verdict").value("shifted"))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].results[3].mean").value(2.5))
                .andExpect(jsonPath("$.findings[?(@.id == 'summary:满意')].overall").value("shifted"));
    }

    @Test
    void singleDistributionGivesAReason() throws Exception {
        long id = publishedWithResponses();

        robustness(id, Map.of("channel", "distribution"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scenarios", hasSize(2)))
                .andExpect(jsonPath("$.notes[0]").value("没有按投放链接分组比较：只有一个渠道。"));
        api.send(get(API + "/surveys/" + id + "/analysis/robustness/channels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].value").value("distribution"))
                .andExpect(jsonPath("$[1].value").value("来源"));
    }

    @Test
    void filterAppliesToTheBaseline() throws Exception {
        long id = publishedWithResponses();

        // 组 = 1：12 份正常 + 2 份注意力题答错。
        robustness(id, Map.of("filter", "{组} = \"1\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baseline.n").value(14))
                .andExpect(jsonPath("$.scenarios[0].n").value(12))
                .andExpect(jsonPath("$.scenarios[1].status").value("not_applicable"));
    }

    @Test
    void invalidChannelAndCrosstabAreRejected() throws Exception {
        long id = publishedWithResponses();

        robustness(id, Map.of("channel", "没有声明"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CHANNEL_INVALID"));
        robustness(id, Map.of("crosstabs", List.of(Map.of("row", "组", "column", "不存在"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CROSSTAB_INVALID"));
    }

    @Test
    void insightsCarryRobustnessIntoEvidence() throws Exception {
        long id = publishedWithResponses();
        model.script("insights", "{\"claims\": [{\"text\": \"满意的均值为 3.0。\", \"evidence\": [\"summary:满意\"]}]}");

        api.send(post(API + "/ai/surveys/" + id + "/insights"), Map.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claims[0].status").value("verified"))
                .andExpect(jsonPath("$.robustness['summary:满意'].overall").value("stable"))
                .andExpect(jsonPath("$.robustness['summary:满意'].scenarios[0].label").value("排除可疑答卷"))
                .andExpect(jsonPath("$.robustness['summary:满意'].scenarios[0].verdict").value("stable"));

        ModelGateway.ModelRequest request = model.of("insights").get(0);
        assertThat(request.promptVersion()).isEqualTo("insight-4");
        assertThat(request.user()).contains("\"robustness\"", "排除答题过快");
        assertThat(request.system()).contains("不能只报稳定的好消息");
    }

    /** 体检不经过模型：模型出错时解读返回 503，体检照常。 */
    @Test
    void robustnessWorksWhenTheModelFails() throws Exception {
        long id = publishedWithResponses();
        model.script("insights", new ModelGateway.ModelUnavailableException("网络错误"));

        api.send(post(API + "/ai/surveys/" + id + "/insights"), Map.of()).andExpect(status().isServiceUnavailable());
        robustness(id, new HashMap<>()).andExpect(status().isOk()).andExpect(jsonPath("$.baseline.n").value(27));
        assertThat(model.of("insights")).hasSize(1);
    }
    // ---------- 组间比较（ANA-06、ANA-08） ----------
    // 甲组（组=1）：12×4 + 2×5，n 14，均值 4.14，sd 0.36；乙组（组=2）：10×2 + 3×1，n 13，均值 1.77，sd 0.44。
    // 期望值由 src/test/resources/stats/check_group_comparison.py 的公式算出：t = 15.254，df = 23.39，
    // 乙 → 甲 差 2.37，95% CI [2.05, 2.70]，d = 5.92。排除过快后乙组是 10×2（sd 0），差 4.14 − 2.00 = 2.14，仍显著。

    @Test
    void compareVariablesListGroupsAndOutcomes() throws Exception {
        long id = publishedWithResponses();

        api.send(get(API + "/surveys/" + id + "/analysis/compare/variables"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups", hasSize(2)))
                .andExpect(jsonPath("$.groups[0].code").value("组"))
                .andExpect(jsonPath("$.groups[0].kind").value("item"))
                .andExpect(jsonPath("$.groups[1].code").value("来源"))
                .andExpect(jsonPath("$.groups[1].kind").value("hidden"))
                .andExpect(jsonPath("$.outcomes", hasSize(1)))
                .andExpect(jsonPath("$.outcomes[0].id").value("满意"));
    }

    @Test
    void compareGroupsWithWelchT() throws Exception {
        long id = publishedWithResponses();

        String body = IntegrationApi.text(api.send(post(API + "/surveys/" + id + "/analysis/compare"), Map.of("group", "组", "outcome", "满意"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("compare:组:满意"))
                .andExpect(jsonPath("$.randomized").value(false))
                .andExpect(jsonPath("$.total").value(27))
                .andExpect(jsonPath("$.n").value(27))
                .andExpect(jsonPath("$.method").value("welch_t"))
                .andExpect(jsonPath("$.statistic").value(15.254))
                .andExpect(jsonPath("$.df").value(23.39))
                .andExpect(jsonPath("$.significant").value(true))
                .andExpect(jsonPath("$.groups[0].label").value("甲组"))
                .andExpect(jsonPath("$.groups[0].mean").value(4.14))
                .andExpect(jsonPath("$.groups[0].sd").value(0.36))
                .andExpect(jsonPath("$.groups[0].ciLow").value(3.93))
                .andExpect(jsonPath("$.groups[0].ciHigh").value(4.35))
                .andExpect(jsonPath("$.groups[1].mean").value(1.77))
                .andExpect(jsonPath("$.contrast.from").value("2"))
                .andExpect(jsonPath("$.contrast.to").value("1"))
                .andExpect(jsonPath("$.contrast.difference").value(2.37))
                .andExpect(jsonPath("$.contrast.ciLow").value(2.05))
                .andExpect(jsonPath("$.contrast.ciHigh").value(2.7))
                .andExpect(jsonPath("$.effect.kind").value("d"))
                .andExpect(jsonPath("$.effect.value").value(5.92))
                .andExpect(jsonPath("$.effect.magnitude").value("large")));
        double p = ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.pValue")).doubleValue();
        assertThat(p).isLessThan(1e-9);

        // 排除可疑答卷：只剩 12 份 4 分和 10 份 2 分，组内没有差异
        api.send(post(API + "/surveys/" + id + "/analysis/compare"), Map.of("group", "组", "outcome", "满意", "excludeFlagged", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.n").value(22))
                .andExpect(jsonPath("$.method").value(nullValue()))
                .andExpect(jsonPath("$.notes[0]").value("每组内的回答都完全相同（标准差为 0），无法检验。"));
    }

    @Test
    void invalidComparisonsAreRejected() throws Exception {
        long id = publishedWithResponses();

        api.send(post(API + "/surveys/" + id + "/analysis/compare"), Map.of("group", "满意", "outcome", "满意"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPARE_INVALID"));
        api.send(post(API + "/surveys/" + id + "/analysis/compare"), Map.of("group", "组", "outcome", "注意"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPARE_INVALID"));
        robustness(id, Map.of("comparisons", List.of(Map.of("group", "组", "outcome", "不存在"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPARE_INVALID"));
    }

    @Test
    void robustnessChecksComparisons() throws Exception {
        long id = publishedWithResponses();

        robustness(id, Map.of("comparisons", List.of(Map.of("group", "组", "outcome", "满意"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.findings[?(@.id == 'compare:组:满意')].kind").value("compare"))
                .andExpect(jsonPath("$.findings[?(@.id == 'compare:组:满意')].overall").value("stable"))
                .andExpect(jsonPath("$.findings[?(@.id == 'compare:组:满意')].baseline.contrast.difference").value(2.37))
                .andExpect(jsonPath("$.findings[?(@.id == 'compare:组:满意')].results[0].verdict").value("insufficient"))
                .andExpect(jsonPath("$.findings[?(@.id == 'compare:组:满意')].results[1].difference").value(2.14))
                .andExpect(jsonPath("$.findings[?(@.id == 'compare:组:满意')].results[1].verdict").value("stable"));
    }

    /** 组间比较进解读证据；“组”是普通单选题，不是随机分组，因果措辞要被拦下。 */
    @Test
    void insightsUseComparisonsAsEvidence() throws Exception {
        long id = publishedWithResponses();
        model.script("insights",
                "{\"claims\": [{\"text\": \"甲组的满意均值为 4.14，比乙组高 2.37。\", \"evidence\": [\"compare:组:满意\"]},"
                        + " {\"text\": \"分在甲组提高了满意度。\", \"evidence\": [\"compare:组:满意\"]}]}",
                "{\"claims\": [{\"text\": \"分在甲组提高了满意度。\", \"evidence\": [\"compare:组:满意\"]}]}");

        api.send(post(API + "/ai/surveys/" + id + "/insights"), Map.of("comparisons", List.of(Map.of("group", "组", "outcome", "满意"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claims[0].status").value("verified"))
                .andExpect(jsonPath("$.claims[1].status").value("rejected"))
                .andExpect(jsonPath("$.claims[1].problems[0]").value("这不是随机分组的比较，不能用因果措辞“提高了”"))
                .andExpect(jsonPath("$.robustness['compare:组:满意'].overall").value("stable"));

        ModelGateway.ModelRequest request = model.of("insights").get(0);
        assertThat(request.user()).contains("compare:组:满意", "welch_t");
        assertThat(request.user()).contains("\"randomizedEvidence\":[]");
    }
}
