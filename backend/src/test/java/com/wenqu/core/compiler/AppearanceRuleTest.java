package com.wenqu.core.compiler;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.survey.SurveyReader;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** CHK-22：结束页跳转地址和配色主题。 */
class AppearanceRuleTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String survey(String settings, String ending) {
        return """
                {
                  "protocolVersion": "1.0",
                  "meta": {"title": "测试问卷"},
                  "settings": %s,
                  "blocks": [{"id": "b1", "title": "题组", "items": [{"id": "q1", "code": "q1", "type": "number", "title": "普通题干", "required": true}]}],
                  "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_ok"}],
                  "endings": [%s]
                }""".formatted(settings, ending);
    }

    private static String endingWith(String url) {
        return "{\"id\": \"end_ok\", \"title\": \"结束\", \"redirectUrl\": " + JSON.writeValueAsString(url) + "}";
    }

    @SuppressWarnings("unchecked")
    private static SurveyCompiler.Result compile(String source) {
        return new SurveyCompiler().compile(SurveyReader.read((Map<String, Object>) JSON.readValue(source, Map.class)), CompileOptions.defaults());
    }

    private static List<Diagnostic> chk22(SurveyCompiler.Result result) {
        return result.report().diagnostics().stream().filter(d -> d.code().equals("CHK-22")).toList();
    }

    private static SurveyCompiler.Result withUrl(String url) {
        return compile(survey("{}", endingWith(url)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/thanks?from=wenqu", "http://example.com", "HTTPS://Example.com/a", "  https://example.com/  "})
    void httpAndHttpsRedirectsPass(String url) {
        SurveyCompiler.Result result = withUrl(url);
        assertThat(chk22(result)).isEmpty();
        assertThat(result.report().canPublish()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "JavaScript:alert(document.cookie)", "data:text/html,<script>alert(1)</script>", "vbscript:msgbox", "file:///C:/Windows", "mailto:a@example.com"})
    void otherSchemesBlockPublishing(String url) {
        SurveyCompiler.Result result = withUrl(url);
        List<Diagnostic> found = chk22(result);
        assertThat(found).hasSize(1);
        Diagnostic diagnostic = found.getFirst();
        assertThat(diagnostic.severity()).isEqualTo(Diagnostic.Severity.ERROR);
        assertThat(diagnostic.location()).isEqualTo(Diagnostic.Location.of("ending", "end_ok", "redirectUrl"));
        assertThat(diagnostic.message()).contains("只能用 http 或 https").contains("执行代码");
        assertThat(result.report().canPublish()).isFalse();
        assertThat(result.compiled()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"example.com/thanks", "/thanks", "//example.com/x", "http:example.com", "https://", "https://exa mple.com"})
    void relativeOrMalformedRedirectsAreErrors(String url) {
        List<Diagnostic> found = chk22(withUrl(url));
        assertThat(found).hasSize(1);
        assertThat(found.getFirst().severity()).isEqualTo(Diagnostic.Severity.ERROR);
        assertThat(found.getFirst().message()).doesNotContain("执行代码");
    }

    @Test
    void missingOrBlankRedirectIsFine() {
        assertThat(chk22(compile(survey("{}", "{\"id\": \"end_ok\", \"title\": \"结束\"}")))).isEmpty();
        assertThat(chk22(withUrl(""))).isEmpty();
    }

    @Test
    void unknownThemeIsAWarning() {
        SurveyCompiler.Result result = compile(survey("{\"themeId\": \"neon\"}", "{\"id\": \"end_ok\", \"title\": \"结束\"}"));
        List<Diagnostic> found = chk22(result);
        assertThat(found).hasSize(1);
        assertThat(found.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(found.getFirst().location()).isEqualTo(Diagnostic.Location.of("survey", "settings.themeId"));
        assertThat(found.getFirst().message()).contains("neon");
        assertThat(result.report().canPublish()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"wenqu", "lake", "moss", "dusk"})
    void presetThemesPass(String id) {
        assertThat(chk22(compile(survey("{\"themeId\": \"" + id + "\"}", "{\"id\": \"end_ok\", \"title\": \"结束\"}")))).isEmpty();
    }

    @Test
    void missingThemeIsFine() {
        assertThat(chk22(compile(survey("{}", "{\"id\": \"end_ok\", \"title\": \"结束\"}")))).isEmpty();
    }
}
