package com.wenqu.ai;

import static com.wenqu.ai.IntegrationApi.API;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** SCL-03、SCL-05、SCL-06、SCL-04。题目文字全部从接口取，测试代码里不写量表原文。需要真实 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ScaleLibraryIntegrationTest {

    private static final List<String> PATH = List.of("b1");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    private IntegrationApi api;

    @BeforeEach
    void setUp() {
        api = new IntegrationApi(mvc, json);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> detail() throws Exception {
        return json.readValue(IntegrationApi.text(api.send(get(API + "/scales/sus")).andExpect(status().isOk())), Map.class);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object value) {
        return (List<Map<String, Object>>) value;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private static String text(Object localized) {
        Map<String, Object> text = map(localized);
        return (String) text.getOrDefault("zh", text.get("en"));
    }

    /** 按接口返回的内容，把 SUS 原样放进一份问卷。 */
    private Map<String, Object> susSurvey() throws Exception {
        Map<String, Object> detail = detail();
        Map<String, Object> definition = map(detail.get("definition"));
        Map<String, Object> hashes = map(detail.get("textHashes"));
        List<Map<String, Object>> choices = new ArrayList<>();
        for (Map<String, Object> option : list(list(definition.get("responseScales")).get(0).get("options"))) {
            choices.add(Map.of("value", String.valueOf(option.get("value")), "label", text(option.get("label"))));
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> scaleItem : list(definition.get("items"))) {
            String itemId = (String) scaleItem.get("id");
            Map<String, Object> origin = Map.of("type", "scale", "scaleId", "sus", "scaleVersion", definition.get("version"), "itemId", itemId, "textHash", hashes.get(itemId));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", "i_" + itemId);
            item.put("code", "sus_" + itemId);
            item.put("type", "single_choice");
            item.put("title", text(scaleItem.get("text")));
            item.put("required", true);
            item.put("props", Map.of("choices", choices));
            item.put("origin", origin);
            items.add(item);
        }
        Map<String, Object> survey = new LinkedHashMap<>();
        survey.put("protocolVersion", "1.0");
        survey.put("meta", Map.of("title", "量表集成测试", "kind", "survey", "language", "zh-CN"));
        survey.put("settings", Map.of("anonymity", "anonymous"));
        survey.put("blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", items)));
        survey.put("flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_done")));
        survey.put("endings", List.of(Map.of("id", "end_done", "title", "感谢参与")));
        return survey;
    }

    private static void changeFirstTitle(Map<String, Object> survey) {
        Map<String, Object> first = list(list(survey.get("blocks")).get(0).get("items")).get(0);
        first.put("title", first.get("title") + "（改）");
    }

    private void submitAllThrees(long id) throws Exception {
        Map<String, Object> answers = new LinkedHashMap<>();
        for (int i = 1; i <= 10; i++) {
            answers.put("sus_q" + i, "3");
        }
        api.submit(api.start(api.fillCode(id)), answers, PATH);
    }

    /**
     * 随仓库提供的量表必须全部导入；restricted/ 被 Git 排除，干净检出里没有，有哪份就核对哪份。
     * 不把 UWES、RAND 这些写死在断言里，否则干净环境跑不全绿。
     */
    @Test
    void seederImportsTheLibrary() throws Exception {
        api.send(get(API + "/scales"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].slug", hasItems("ipip-bfm-50", "sus", "framework-seeq", "framework-dineserv", "framework-servqual",
                        "scenario-course-evaluation", "scenario-canteen", "scenario-product-usability")));
        List<String> restricted = restrictedIds();
        if (!restricted.isEmpty()) {
            api.send(get(API + "/scales")).andExpect(jsonPath("$[*].slug", hasItems(restricted.toArray(String[]::new))));
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> restrictedIds() throws Exception {
        Path folder = Path.of("../data/scales/restricted");
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.filter(candidate -> candidate.toString().endsWith(".json")).toList()) {
                ids.add((String) json.readValue(Files.readString(file, StandardCharsets.UTF_8), Map.class).get("id"));
            }
        }
        return ids;
    }

    @Test
    void detailHasDefinitionAndTenHashes() throws Exception {
        api.send(get(API + "/scales/sus"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.definition.id").value("sus"))
                .andExpect(jsonPath("$.definition.items.length()").value(10))
                .andExpect(jsonPath("$.textHashes.length()").value(10))
                .andExpect(jsonPath("$.textHashes.q1").isString());
        api.send(get(API + "/scales/no-such-scale"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SCALE_NOT_FOUND"));
    }

    @Test
    void untouchedScaleIsIntact() throws Exception {
        long id = api.draft(susSurvey());

        api.send(post(API + "/surveys/" + id + "/check"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canPublish").value(true))
                .andExpect(jsonPath("$.scales.length()").value(1))
                .andExpect(jsonPath("$.scales[0].scaleId").value("sus"))
                .andExpect(jsonPath("$.scales[0].status").value("intact"))
                .andExpect(jsonPath("$.scales[0].issues.length()").value(0))
                .andExpect(jsonPath("$.diagnostics[?(@.code == 'SCL-05')]").isEmpty());
    }

    @Test
    void changedTitleDegradesTheScale() throws Exception {
        Map<String, Object> survey = susSurvey();
        changeFirstTitle(survey);
        long id = api.draft(survey);

        api.send(post(API + "/surveys/" + id + "/check"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canPublish").value(true))
                .andExpect(jsonPath("$.scales[0].status").value("degraded"))
                .andExpect(jsonPath("$.scales[0].issues[0]").value("题目 q1 的题干被修改了"))
                .andExpect(jsonPath("$.diagnostics[?(@.code == 'SCL-05' && @.severity == 'warning')]").isNotEmpty());
    }

    @Test
    void scoresAreComputedFromResponses() throws Exception {
        long id = api.published(susSurvey());
        submitAllThrees(id);

        // 奇数题得 3，偶数题反向后 1 + 5 - 3 = 3，总分 30；理论范围 10～50，(30 - 10) / 40 × 100 = 50。
        api.send(get(API + "/surveys/" + id + "/analysis/scales"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("scale:sus"))
                .andExpect(jsonPath("$[0].status").value("intact"))
                .andExpect(jsonPath("$[0].n").value(1))
                .andExpect(jsonPath("$[0].scores[0].n").value(1))
                .andExpect(jsonPath("$[0].scores[0].mean").value(50.0))
                .andExpect(jsonPath("$[0].scores[0].rangeMin").value(0.0))
                .andExpect(jsonPath("$[0].scores[0].rangeMax").value(100.0))
                .andExpect(jsonPath("$[0].scores[0].midpoint").value(50.0))
                .andExpect(jsonPath("$[0].postCheck.comparableToLiterature").value(true));
    }

    @Test
    void degradedScaleIsNotComparable() throws Exception {
        Map<String, Object> survey = susSurvey();
        changeFirstTitle(survey);
        long id = api.published(survey);
        submitAllThrees(id);

        api.send(get(API + "/surveys/" + id + "/analysis/scales"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("degraded"))
                .andExpect(jsonPath("$[0].scores[0].mean").value(50.0))
                .andExpect(jsonPath("$[0].scores[0].literatureAlpha").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$[0].postCheck.comparableToLiterature").value(false));
    }
}
