package com.wenqu.core.pack;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.compiler.CompileReport;
import com.wenqu.core.compiler.Diagnostic;
import com.wenqu.core.compiler.SurveyCompiler;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 场景包（PKG-01、EXT-04）：起始内容能编译，包的能力和规则只对自己的问卷生效，新注册的包不改主流程就能用。 */
class ScenarioPacksTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ScenarioPacks PACKS = ScenarioPacks.builtIn();

    private static CompileReport compile(Map<String, Object> definition, CompileOptions options) {
        return new SurveyCompiler().compile(SurveyReader.read(definition), options).report();
    }

    private static CompileReport compile(Map<String, Object> definition) {
        return compile(definition, CompileOptions.defaults());
    }

    private static List<String> codes(CompileReport report) {
        return report.diagnostics().stream().map(Diagnostic::code).toList();
    }

    /** 起始内容是不可变的集合，改动前先深拷贝。 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> copy(Map<String, Object> definition) {
        return JSON.readValue(JSON.writeValueAsString(definition), LinkedHashMap.class);
    }

    @Test
    void builtInPacksAreRegisteredInOrderAndUnknownKindsFallBackToSurvey() {
        assertThat(PACKS.all()).extracting(ScenarioPack::kind).containsExactly("survey", "research", "assessment");
        assertThat(PACKS.find("research")).isInstanceOf(ResearchPack.class);
        assertThat(PACKS.find("no-such-kind")).isInstanceOf(SurveyPack.class);
        assertThat(PACKS.find(null)).isInstanceOf(SurveyPack.class);
        assertThat(PACKS.contains("general")).isFalse();
    }

    @Test
    void everyStarterCompilesWithoutErrors() {
        for (ScenarioPack pack : PACKS.all()) {
            Map<String, Object> starter = pack.starter("测试问卷");
            CompileReport report = compile(starter);
            assertThat(report.canPublish()).as("%s：%s", pack.kind(), report.diagnostics()).isTrue();
            assertThat(((Map<?, ?>) starter.get("meta")).get("kind")).isEqualTo(pack.kind());
        }
    }

    @Test
    void researchStarterOnlyAsksForTheResearchQuestionToBeAnswered() {
        CompileReport report = compile(PACKS.find("research").starter("研究"));
        // 起始内容里的研究问题还没有题，RES-03 提醒；知情同意已经在最前面，不报 PKG-04。
        assertThat(codes(report)).contains("RES-03").doesNotContain("PKG-04", "RES-01");
    }

    @Test
    void researchRulesOnlyApplyToResearchSurveys() {
        Map<String, Object> research = copy(PACKS.find("research").starter("研究"));
        research.put("researchQuestions", List.of());
        // 把知情同意页挪到普通题之后：第一道要回答的题不再是知情同意。
        Map<String, Object> question = new LinkedHashMap<>(Map.of("id", "i_age", "code", "年龄", "type", "number", "title", "年龄"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> blocks = (List<Map<String, Object>>) research.get("blocks");
        @SuppressWarnings("unchecked")
        List<Object> firstPage = (List<Object>) blocks.get(1).get("items");
        firstPage.add(question);
        research.put("flow", List.of(Map.of("type", "block", "block", "b_1"), Map.of("type", "block", "block", "b_consent"), Map.of("type", "end", "ending", "end_done")));

        CompileReport report = compile(research);
        assertThat(codes(report)).contains("PKG-04", "RES-01");
        assertThat(report.diagnostics()).filteredOn(diagnostic -> diagnostic.code().equals("PKG-04"))
                .extracting(diagnostic -> diagnostic.location().id()).containsExactly("i_age");

        // 同一份问卷标成普通调查：研究包的规则和 RES-03 都不再检查。
        Map<String, Object> survey = copy(research);
        ((Map<String, Object>) survey.get("meta")).put("kind", "survey");
        assertThat(codes(compile(survey))).doesNotContain("PKG-04", "RES-01", "RES-03");
    }

    @Test
    void researchWithoutConsentIsWarned() {
        Map<String, Object> research = copy(PACKS.find("survey").starter("研究"));
        ((Map<String, Object>) research.get("meta")).put("kind", "research");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> blocks = (List<Map<String, Object>>) research.get("blocks");
        ((List<Object>) blocks.get(0).get("items")).add(Map.of("id", "i_age", "code", "年龄", "type", "number", "title", "年龄"));
        assertThat(compile(research).diagnostics()).filteredOn(diagnostic -> diagnostic.code().equals("PKG-04"))
                .extracting(Diagnostic::message).singleElement().asString().contains("还没有知情同意题");
    }

    /** PKG-05：配对码要单行文本、必答、只放一道；配对码不用挂靠研究问题（不报 RES-03 的“没有对应研究问题”）。 */
    @Test
    @SuppressWarnings("unchecked")
    void pairCodeRules() {
        Map<String, Object> research = copy(PACKS.find("research").starter("研究"));
        List<Map<String, Object>> blocks = (List<Map<String, Object>>) research.get("blocks");
        List<Object> page = (List<Object>) blocks.get(1).get("items");
        page.add(Map.of("id", "i_code", "code", "code", "type", "short_text", "title", "配对码", "required", true, "tags", List.of("pair-code")));
        CompileReport good = compile(research);
        assertThat(codes(good)).doesNotContain("PKG-05");
        assertThat(good.diagnostics()).noneMatch(diagnostic -> diagnostic.code().equals("RES-03") && diagnostic.message().contains("配对码"));

        page.set(0, Map.of("id", "i_code", "code", "code", "type", "short_text", "title", "配对码", "tags", List.of("pair-code")));
        page.add(Map.of("id", "i_code2", "code", "code2", "type", "number", "title", "学号后四位", "required", true, "tags", List.of("pair-code")));
        assertThat(compile(research).diagnostics()).filteredOn(diagnostic -> diagnostic.code().equals("PKG-05")).extracting(Diagnostic::message)
                .anySatisfy(message -> assertThat(message).contains("不是必答"))
                .anySatisfy(message -> assertThat(message).contains("单行文本题"))
                .anySatisfy(message -> assertThat(message).contains("标了 2 道"));
    }

    @Test
    void assessmentRefusesResultFeedbackForRestrictedScales() {
        ScaleDefinition clinical = scale("t-clinical", false);
        ScaleDefinition open = scale("t-open", true);
        ScaleCatalog catalog = new ScaleCatalog() {
            @Override
            public Optional<ScaleDefinition> find(String id, String version) {
                return Optional.ofNullable(id.equals(clinical.id()) ? clinical : id.equals(open.id()) ? open : null);
            }
        };
        Map<String, Object> assessment = copy(PACKS.find("assessment").starter("测评"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) ((List<Map<String, Object>>) assessment.get("blocks")).get(1).get("items");
        items.get(0).put("origin", Map.of("type", "scale", "scaleId", "t-clinical", "scaleVersion", "1", "itemId", "c1", "textHash", "x"));
        items.get(1).put("origin", Map.of("type", "scale", "scaleId", "t-clinical", "scaleVersion", "1", "itemId", "c2", "textHash", "x"));
        items.get(2).put("origin", Map.of("type", "scale", "scaleId", "t-open", "scaleVersion", "1", "itemId", "o1", "textHash", "x"));

        CompileReport report = compile(assessment, CompileOptions.defaults().withScales(catalog));
        List<Diagnostic> refused = report.diagnostics().stream().filter(diagnostic -> diagnostic.code().equals("PKG-13")).toList();
        assertThat(refused).hasSize(1);
        assertThat(refused.get(0).severity()).isEqualTo(Diagnostic.Severity.ERROR);
        assertThat(refused.get(0).message()).contains("临床测试量表");
        assertThat(report.canPublish()).isFalse();

        // 同样的题放在研究问卷里不做结果反馈，不报 PKG-13。
        ((Map<String, Object>) assessment.get("meta")).put("kind", "research");
        assertThat(codes(compile(assessment, CompileOptions.defaults().withScales(catalog)))).doesNotContain("PKG-13");
    }

    @Test
    void assessmentWithASingleEndingIsWarned() {
        Map<String, Object> assessment = copy(PACKS.find("survey").starter("测评"));
        ((Map<String, Object>) assessment.get("meta")).put("kind", "assessment");
        assertThat(codes(compile(assessment))).contains("PKG-06");
    }

    /** EXT-04：注册一个新的场景包，编译器、注册表都不用改，它的规则就会对自己的问卷生效。 */
    @Test
    void newPackPlugsInWithoutTouchingTheMainFlow() {
        ScenarioPack vote = new ScenarioPack() {
            @Override
            public String kind() {
                return "classroom-vote";
            }

            @Override
            public String label() {
                return "课堂投票";
            }

            @Override
            public String summary() {
                return "测试用的场景包";
            }

            @Override
            public Set<String> features() {
                return Set.of();
            }

            @Override
            public Map<String, Object> starter(String title) {
                Map<String, Object> starter = copy(new SurveyPack().starter(title));
                ((Map<String, Object>) starter.get("meta")).put("kind", kind());
                return starter;
            }

            @Override
            public List<PackRule> rules() {
                return List.of(check -> {
                    List<String> titles = new ArrayList<>();
                    check.itemsInFlowOrder().forEach(item -> titles.add(item.title()));
                    if (titles.isEmpty()) {
                        check.warning("VOTE-01", "投票至少要有一道题", "survey", null, null);
                    }
                });
            }
        };
        ScenarioPacks registry = PACKS.with(vote);
        assertThat(registry.find("classroom-vote")).isSameAs(vote);
        assertThat(PACKS.contains("classroom-vote")).as("原来的注册表不受影响").isFalse();

        CompileReport report = compile(vote.starter("投票"), CompileOptions.defaults().withPacks(registry));
        assertThat(codes(report)).contains("VOTE-01");
        assertThat(codes(compile(vote.starter("投票")))).as("没注册时按调查包处理").doesNotContain("VOTE-01");
    }

    @Test
    void registryRejectsBadOrDuplicateKinds() {
        assertThatThrownBy(() -> PACKS.with(new SurveyPack())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("重复");
        SurveyPack base = new SurveyPack();
        ScenarioPack bad = new ScenarioPack() {
            @Override
            public String kind() {
                return "Bad Kind";
            }

            @Override
            public String label() {
                return base.label();
            }

            @Override
            public String summary() {
                return base.summary();
            }

            @Override
            public Set<String> features() {
                return base.features();
            }

            @Override
            public Map<String, Object> starter(String title) {
                return base.starter(title);
            }
        };
        assertThatThrownBy(() -> PACKS.with(bad)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("不合规");
    }

    private static ScaleDefinition scale(String id, boolean feedbackAllowed) {
        return new ScaleDefinition("1.0", id, "1", "instrument", true, Map.of("zh", feedbackAllowed ? "开放测试量表" : "临床测试量表"), null,
                null, new ScaleDefinition.Audience(feedbackAllowed ? "neutral" : "clinical", feedbackAllowed), null, List.of(), List.of(), List.of(), null, null);
    }
}
