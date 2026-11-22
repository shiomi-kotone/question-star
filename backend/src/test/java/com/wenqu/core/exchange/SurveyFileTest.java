package com.wenqu.core.exchange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wenqu.core.compiler.CompileReport.ScaleUse;
import com.wenqu.core.exchange.SurveyFile.Integrity;
import com.wenqu.core.exchange.SurveyFile.Opened;
import com.wenqu.core.exchange.SurveyFile.ScaleRef;
import com.wenqu.core.exchange.SurveyFile.Source;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * 问卷文件（MGT-15）。校验和的期望值用 Python 独立算出：
 * {@code hashlib.sha256(json.dumps(d, sort_keys=True, separators=(',', ':'), ensure_ascii=False).encode()).hexdigest()}。
 */
class SurveyFileTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** {"protocolVersion":"1.0","meta":{"title":"课程反馈","kind":"survey"},"blocks":[]} 的 SHA-256。 */
    private static final String SMALL_CHECKSUM = "sha256:a634dfdcd8befe497f0da5d0617b4cffeba21898f0a79bd3ea78753920a9d584";

    private static Map<String, Object> small() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("title", "课程反馈");
        meta.put("kind", "survey");
        Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("protocolVersion", "1.0");
        definition.put("meta", meta);
        definition.put("blocks", new ArrayList<>());
        return definition;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(String text) {
        return JSON.readValue(text, Map.class);
    }

    private static Source source() {
        return new Source("课程反馈", "survey", "第 2 版", 2, "2026-11-22T08:00:00Z");
    }

    @Test
    void canonicalFormSortsKeysAndNormalizesNumbers() {
        Map<String, Object> value = parse("{\"b\": 1, \"a\": [true, null, \"x\\\"y\\n\"], \"c\": 1.50, \"d\": 2.0, \"e\": {\"z\": 0, \"y\": -0.25}}");
        assertThat(SurveyFile.canonical(value)).isEqualTo("{\"a\":[true,null,\"x\\\"y\\n\"],\"b\":1,\"c\":1.5,\"d\":2,\"e\":{\"y\":-0.25,\"z\":0}}");
        assertThat(SurveyFile.checksum(small())).isEqualTo(SMALL_CHECKSUM);
    }

    @Test
    void envelopeRoundTripsAndSurvivesReformatting() {
        List<ScaleUse> scales = List.of(new ScaleUse("sus", "1.0", "系统可用性量表", "intact", List.of()));
        Map<String, Object> file = SurveyFile.envelope(small(), source(), scales);
        assertThat(file.get("format")).isEqualTo("wenqu.survey");
        assertThat(file.get("checksum")).isEqualTo(SMALL_CHECKSUM);

        // 写成文件再读回来
        Opened opened = SurveyFile.open(parse(JSON.writeValueAsString(file)));
        assertThat(opened.integrity()).isEqualTo(Integrity.VERIFIED);
        assertThat(opened.source()).isEqualTo(source());
        assertThat(opened.scales()).containsExactly(new ScaleRef("sus", "1.0", "系统可用性量表", "intact"));

        // 换了缩进和键的顺序，数字 1 写成 1.0：内容没变，仍然对得上
        String reformatted = """
                {
                  "definition": {"blocks": [], "meta": {"kind": "survey", "title": "课程反馈"}, "protocolVersion": "1.0"},
                  "checksum": "%s",
                  "formatVersion": 1.0,
                  "format": "wenqu.survey"
                }""".formatted(SMALL_CHECKSUM);
        assertThat(SurveyFile.open(parse(reformatted)).integrity()).isEqualTo(Integrity.VERIFIED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void editedFilesAndBareDefinitionsAreRecognized() {
        Map<String, Object> file = parse(JSON.writeValueAsString(SurveyFile.envelope(small(), source(), List.of())));
        ((Map<String, Object>) ((Map<String, Object>) file.get("definition")).get("meta")).put("title", "改过的标题");
        assertThat(SurveyFile.open(file).integrity()).isEqualTo(Integrity.MODIFIED);

        file.remove("checksum");
        assertThat(SurveyFile.open(file).integrity()).isEqualTo(Integrity.NONE);

        // 不带外壳的问卷定义（protocol/examples 里的样例）
        Map<String, Object> raw = small();
        Opened bare = SurveyFile.open(raw);
        assertThat(bare.integrity()).isEqualTo(Integrity.NONE);
        assertThat(bare.source()).isNull();
        assertThat(bare.definition()).isSameAs(raw);
    }

    @Test
    void unusableFilesAreRejectedWithReadableReasons() {
        assertThatThrownBy(() -> SurveyFile.open(List.of(1, 2))).hasMessage("文件内容不是 JSON 对象");
        assertThatThrownBy(() -> SurveyFile.open(Map.of("name", "随便什么"))).hasMessageContaining("认不出这个文件");
        assertThatThrownBy(() -> SurveyFile.open(Map.of("format", "other.app", "formatVersion", 1))).hasMessageContaining("不是问渠的问卷文件");
        assertThatThrownBy(() -> SurveyFile.open(Map.of("format", "wenqu.survey", "formatVersion", 2, "definition", small())))
                .hasMessageContaining("更新版本的问渠");
        assertThatThrownBy(() -> SurveyFile.open(Map.of("format", "wenqu.survey", "formatVersion", 1.5))).hasMessageContaining("formatVersion");
        assertThatThrownBy(() -> SurveyFile.open(Map.of("format", "wenqu.survey", "formatVersion", 1))).hasMessage("文件里没有问卷定义");
    }

    @Test
    void scaleNotesExplainWhatChangedSinceExport() {
        List<ScaleRef> exported = List.of(
                new ScaleRef("sus", "1.0", "系统可用性量表", "intact"),
                new ScaleRef("ipip", "1.0", "IPIP 大五", "degraded"));
        List<ScaleUse> here = List.of(
                new ScaleUse("sus", "1.0", "sus", "degraded", List.of("量表库里没有这份量表的 1.0 版")),
                new ScaleUse("ipip", "1.0", "IPIP 大五", "degraded", List.of("题目 N1 的题干被修改了")),
                new ScaleUse("sf36", "1.0", "SF-36", "intact", List.of()));
        assertThat(SurveyFile.scaleNotes(exported, here)).containsExactly(
                "“系统可用性量表”导出时是完整原题，在这里不是：量表库里没有这份量表的 1.0 版。这组题将按参照框架处理，报告里不能说使用了原量表",
                "“IPIP 大五”按参照框架处理：题目 N1 的题干被修改了");
    }

    @Test
    void kindAndFilename() {
        assertThat(SurveyFile.kind(small(), Set.of("survey", "assessment"))).isEqualTo("survey");
        Map<String, Object> unknown = small();
        unknown.put("meta", Map.of("title", "x", "kind", "election"));
        assertThat(SurveyFile.kind(unknown, Set.of("survey"))).isNull();

        assertThat(SurveyFile.filename("课程反馈", 3)).isEqualTo("课程反馈-v3.wenqu.json");
        assertThat(SurveyFile.filename("A/B: \"测试\"?", null)).isEqualTo("AB 测试-草稿.wenqu.json");
        assertThat(SurveyFile.filename("  ", null)).isEqualTo("问卷-草稿.wenqu.json");
    }
}
