package com.wenqu.core.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.compiler.ProvenanceRule;
import com.wenqu.core.report.ResearchReport.Chapter;
import com.wenqu.core.report.ResearchReport.Entry;
import com.wenqu.core.report.ResearchReport.ScaleState;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 研究报告（RES-04）的分章和题目来源。 */
class ResearchReportTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static SurveyDefinition survey() {
        String source = """
                {"meta": {"title": "报告测试", "kind": "research"}, "settings": {},
                 "researchQuestions": [{"id": "rq1", "text": "依赖程度和年级有关吗"}, {"id": "rq2", "text": "用在哪些场景"}, {"id": "rq3", "text": "还没有题的问题"}],
                 "blocks": [{"id": "b1", "title": "第一页", "items": [
                   {"id": "i0", "code": "同意", "type": "consent", "title": "我同意参加"},
                   {"id": "i1", "code": "年级", "type": "single_choice", "title": "年级", "tags": ["background"], "props": {"choices": [{"value": "1", "label": "大一"}]}},
                   {"id": "i2", "code": "依赖", "type": "likert", "title": "你依赖 AI 吗", "rq": ["rq1"], "props": {"levels": 5},
                    "origin": {"type": "ai_draft", "draftHash": "%s"}},
                   {"id": "i3", "code": "场景", "type": "multiple_choice", "title": "你在哪些场景用 AI", "rq": ["rq1", "rq2"],
                    "props": {"choices": [{"value": "a", "label": "写作业"}]}, "origin": {"type": "ai_draft", "draftHash": "%s"}},
                   {"id": "i4", "code": "S1", "type": "single_choice", "title": "我愿意经常使用这个系统", "rq": ["rq2"],
                    "props": {"choices": [{"value": "1", "label": "非常不同意"}]}, "origin": {"type": "scale", "scaleId": "sus", "scaleVersion": "1.0", "itemId": "sus1"}},
                   {"id": "i5", "code": "N1", "type": "likert", "title": "改过的题", "rq": ["rq2"], "props": {"levels": 5},
                    "origin": {"type": "scale", "scaleId": "ipip", "scaleVersion": "1.0", "itemId": "n1"}},
                   {"id": "i6", "code": "注意", "type": "single_choice", "title": "请选第二项", "tags": ["attention-check"], "props": {"choices": [{"value": "1", "label": "一"}]}},
                   {"id": "i7", "code": "备注", "type": "short_text", "title": "还有什么想说的"},
                   {"id": "i8", "code": "投入", "type": "likert", "title": "我学习时很专注", "rq": ["rq1"], "props": {"levels": 5},
                    "origin": {"type": "framework", "scaleId": "uwes", "scaleVersion": "1.0"}}
                 ]}]}""".formatted(ProvenanceRule.hash("你依赖 AI 吗"), ProvenanceRule.hash("草拟时的另一种说法"));
        @SuppressWarnings("unchecked")
        Map<String, Object> tree = JSON.readValue(source, Map.class);
        return SurveyReader.read(tree);
    }

    private static ResearchReport.Report report() {
        List<ScaleState> scales = List.of(new ScaleState("sus", "1.0", "系统可用性量表", "intact"), new ScaleState("ipip", "1.0", "IPIP 大五", "degraded"));
        return ResearchReport.build(new ResearchReport.Inputs(survey(), Map.of("rq1", "卡方检验：年级 × 依赖"), Map.of("依赖", "了解依赖程度"), scales,
                Set.of("summary:年级", "summary:依赖", "summary:场景", "summary:S1", "summary:N1", "summary:投入")));
    }

    private static List<String> codes(List<Entry> entries) {
        return entries.stream().map(Entry::code).toList();
    }

    @Test
    void itemsAreGroupedByResearchQuestion() {
        ResearchReport.Report report = report();
        assertThat(report.chapters()).extracting(Chapter::id).containsExactly("rq1", "rq2");
        Chapter first = report.chapters().get(0);
        assertThat(first.analysisPlan()).isEqualTo("卡方检验：年级 × 依赖");
        // 挂靠两个研究问题的“场景”在两章都出现
        assertThat(codes(first.items())).containsExactly("依赖", "场景", "投入");
        assertThat(codes(report.chapters().get(1).items())).containsExactly("场景", "S1", "N1");
        // 没有题的研究问题单列；背景题、未挂靠的题单列；知情同意和注意力题不进报告
        assertThat(report.empty()).extracting(Chapter::id).containsExactly("rq3");
        assertThat(codes(report.background())).containsExactly("年级");
        assertThat(codes(report.unlinked())).containsExactly("备注");
        assertThat(first.items().get(0).whyAsked()).isEqualTo("了解依赖程度");
        // 没有统计结果的题 resultId 为空
        assertThat(report.unlinked().get(0).resultId()).isNull();
        assertThat(first.items().get(0).resultId()).isEqualTo("summary:依赖");
    }

    @Test
    void everyItemNamesItsSource() {
        ResearchReport.Report report = report();
        Map<String, Entry> byCode = new java.util.HashMap<>();
        report.chapters().forEach(chapter -> chapter.items().forEach(entry -> byCode.put(entry.code(), entry)));
        report.background().forEach(entry -> byCode.put(entry.code(), entry));
        report.unlinked().forEach(entry -> byCode.put(entry.code(), entry));

        assertThat(byCode.get("依赖").origin()).isEqualTo(ResearchReport.AI_UNTOUCHED);
        assertThat(byCode.get("依赖").originLabel()).isEqualTo("AI 草拟，研究者没有改过");
        assertThat(byCode.get("场景").origin()).isEqualTo(ResearchReport.AI_EDITED);
        assertThat(byCode.get("S1").originLabel()).isEqualTo("量表原题：系统可用性量表");
        assertThat(byCode.get("N1").originLabel()).isEqualTo("改自IPIP 大五，已降级为参照框架");
        // 量表库里查不到名字时用编号
        assertThat(byCode.get("投入").originLabel()).isEqualTo("参照uwes的框架自编");
        assertThat(byCode.get("年级").originLabel()).isEqualTo("自编");

        // 每道题只算一次（场景挂靠两章）
        assertThat(report.provenance()).containsExactly(Map.entry("scale", 1), Map.entry("scale_degraded", 1), Map.entry("framework", 1),
                Map.entry("ai_untouched", 1), Map.entry("ai_edited", 1), Map.entry("self", 2));
    }
}
