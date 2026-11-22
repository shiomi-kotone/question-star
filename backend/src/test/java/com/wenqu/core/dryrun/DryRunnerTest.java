package com.wenqu.core.dryrun;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.compiler.SurveyCompiler;
import com.wenqu.core.dryrun.DryRunner.Run;
import com.wenqu.core.dryrun.DryRunner.Simulated;
import com.wenqu.core.runtime.AnswerValidator;
import com.wenqu.core.runtime.SurveyWalker;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.core.survey.TimingModel;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 发布前空跑（CHK-18）。模拟答卷要能原样通过服务端提交时的重放校验。 */
class DryRunnerTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final QuestionTypes TYPES = QuestionTypes.builtIn();
    private static final DryRunner RUNNER = new DryRunner(TYPES, TimingModel.DEFAULT);

    /**
     * 覆盖面尽量大的问卷：知情同意（拒绝时跳到结束页）、分支、随机分组、选项显示条件、多选上下限和互斥项、
     * 带格式和字数的文本、有范围和小数位的数字、日期范围、矩阵、注意力题、跨题校验、选答题、计算变量。
     */
    private static final String RICH = """
            {"meta": {"title": "空跑测试"}, "settings": {},
             "hiddenFields": [{"name": "来源", "source": "url", "default": "未知"}],
             "variables": [{"name": "总分", "type": "number", "expr": "{满意} + {推荐}"}],
             "researchQuestions": [{"id": "rq1", "text": "满意度和推荐意愿有关吗"}],
             "blocks": [
               {"id": "b0", "title": "知情同意", "items": [
                 {"id": "i_consent", "code": "同意", "type": "consent", "title": "我同意参加", "required": true,
                  "jumps": [{"when": "{同意} = false", "to": {"kind": "ending", "id": "end_declined"}}]}]},
               {"id": "b1", "title": "基本信息", "items": [
                 {"id": "i_used", "code": "用过", "type": "yes_no", "title": "用过吗", "required": true},
                 {"id": "i_grade", "code": "年级", "type": "single_choice", "title": "年级", "required": true,
                  "props": {"choices": [{"value": "1", "label": "大一"}, {"value": "2", "label": "大二"}, {"value": "9", "label": "其他", "allowText": true}]}},
                 {"id": "i_major", "code": "方向", "type": "dropdown", "title": "方向", "required": false,
                  "props": {"choices": [{"value": "a", "label": "理科"}, {"value": "b", "label": "只给大二", "visibleIf": "{年级} = \\"2\\""}]}},
                 {"id": "i_age", "code": "年龄", "type": "number", "title": "年龄", "required": true, "props": {"min": 16, "max": 40, "decimals": 0}},
                 {"id": "i_gpa", "code": "绩点", "type": "number", "title": "绩点", "required": false, "props": {"min": 0, "max": 4, "decimals": 2}},
                 {"id": "i_mail", "code": "邮箱", "type": "short_text", "title": "邮箱", "required": false, "props": {"format": "email"}},
                 {"id": "i_phone", "code": "手机", "type": "short_text", "title": "手机", "required": false, "props": {"format": "phone"}},
                 {"id": "i_start", "code": "开始", "type": "date", "title": "开始日期", "required": true, "props": {"min": "2024-01-01", "max": "2024-12-31"}},
                 {"id": "i_end", "code": "结束", "type": "date", "title": "结束日期", "required": true, "props": {"min": "2024-01-01", "max": "2024-12-31"},
                  "validations": [{"expr": "{结束} >= {开始}", "message": "结束日期不能早于开始日期"}]}
               ]},
               {"id": "b2", "title": "正向", "items": [
                 {"id": "i_a", "code": "感受A", "type": "likert", "title": "我学到了", "required": true, "props": {"levels": 5}}]},
               {"id": "b3", "title": "负向", "items": [
                 {"id": "i_b", "code": "感受B", "type": "likert", "title": "我担心", "required": true, "props": {"levels": 7}}]},
               {"id": "b4", "title": "使用", "items": [
                 {"id": "i_scene", "code": "场景", "type": "multiple_choice", "title": "场景", "required": true,
                  "props": {"minSelected": 1, "maxSelected": 2, "choices": [{"value": "w", "label": "写作"}, {"value": "c", "label": "编程"},
                    {"value": "r", "label": "阅读"}, {"value": "n", "label": "都没有", "exclusive": true}]}},
                 {"id": "i_rely", "code": "依赖", "type": "matrix_single", "title": "依赖", "required": true, "props": {
                   "rows": [{"value": "a", "label": "先问 AI"}, {"value": "b", "label": "离不开"}],
                   "columns": [{"value": "1", "label": "不符合", "score": 1}, {"value": "2", "label": "一般", "score": 2}, {"value": "3", "label": "符合", "score": 3}]}},
                 {"id": "i_attn", "code": "注意", "type": "single_choice", "title": "这一题请选二", "required": true, "tags": ["attention-check"],
                  "props": {"expected": "2", "choices": [{"value": "1", "label": "一"}, {"value": "2", "label": "二"}, {"value": "3", "label": "三"}]}},
                 {"id": "i_sat", "code": "满意", "type": "rating", "title": "满意度", "required": true, "rq": ["rq1"], "props": {"max": 5}},
                 {"id": "i_why", "code": "原因", "type": "multi_line_text", "title": "原因", "required": false, "props": {"minLength": 12, "maxLength": 40}}
               ]},
               {"id": "b5", "title": "没用过", "items": [
                 {"id": "i_reason", "code": "没用原因", "type": "short_text", "title": "为什么没用", "required": true}]},
               {"id": "b6", "title": "结尾", "items": [
                 {"id": "i_nps", "code": "推荐", "type": "nps", "title": "推荐", "required": true, "rq": ["rq1"]}]}
             ],
             "flow": [
               {"type": "block", "block": "b0"},
               {"type": "block", "block": "b1"},
               {"type": "branch", "id": "f_used", "when": "{用过} = true", "then": [
                 {"type": "randomizer", "id": "f_group", "mode": "assign", "saveAs": "分组", "balance": "even", "arms": [
                   {"value": "A", "label": "正向", "flow": [{"type": "block", "block": "b2"}]},
                   {"value": "B", "label": "负向", "flow": [{"type": "block", "block": "b3"}]}]},
                 {"type": "block", "block": "b4"}],
                "else": [{"type": "block", "block": "b5"}]},
               {"type": "block", "block": "b6"},
               {"type": "end", "ending": "end_done"}],
             "endings": [{"id": "end_done", "title": "谢谢"}, {"id": "end_declined", "title": "感谢阅读"}]}""";

    @SuppressWarnings("unchecked")
    private static Built build(String source) {
        SurveyDefinition survey = SurveyReader.read((Map<String, Object>) JSON.readValue(source, Map.class));
        SurveyCompiler.Result result = new SurveyCompiler().compile(survey, CompileOptions.defaults());
        assertThat(result.compiled()).as("问卷应该能编译通过：%s", result.report().diagnostics()).isNotNull();
        return new Built(survey, result.compiled());
    }

    private record Built(SurveyDefinition survey, Map<String, Object> compiled) {
    }

    @Test
    void everyCollectedResponsePassesTheServerReplay() {
        Built built = build(RICH);
        Run run = RUNNER.run(built.survey(), built.compiled(), 300, 7);

        List<Simulated> collected = run.responses().stream().filter(Simulated::collected).toList();
        assertThat(collected).hasSizeGreaterThan(250);
        AnswerValidator validator = new AnswerValidator(TYPES);
        for (Simulated response : collected) {
            SurveyWalker.Result walk = SurveyWalker.walk(built.compiled(), new SurveyWalker.Input(response.answers(), response.hidden(), response.assignments()));
            assertThat(walk.finished()).isTrue();
            assertThat(walk.path()).isEqualTo(response.path());
            assertThat(walk.ending()).isEqualTo("end_done");
            AnswerValidator.Result checked = validator.validate(built.survey(), built.compiled(), walk, response.answers());
            assertThat(checked.problems()).as("第 %d 份", response.serial()).isEmpty();
            assertThat(checked.cleaned()).isEqualTo(response.answers());
        }
        assertThat(run.responses()).noneMatch(response -> DryRunner.STUCK.equals(response.state()));
    }

    @Test
    void bothBranchesAndOptionalSkipsAreExercised() {
        Built built = build(RICH);
        Run run = RUNNER.run(built.survey(), built.compiled(), 300, 7);
        List<Simulated> collected = run.responses().stream().filter(Simulated::collected).toList();

        assertThat(collected).anyMatch(response -> response.answers().containsKey("没用原因"));
        assertThat(collected).anyMatch(response -> response.answers().containsKey("场景"));
        assertThat(collected).anyMatch(response -> !response.answers().containsKey("绩点"));
        assertThat(collected).anyMatch(response -> response.answers().containsKey("绩点"));
        // 选项显示条件：“只给大二”只出现在年级为大二的答卷里
        assertThat(collected).filteredOn(response -> "b".equals(response.answers().get("方向")))
                .isNotEmpty()
                .allMatch(response -> "2".equals(response.answers().get("年级")));
        // 跨题校验：结束日期都不早于开始日期，而且确实有被拒绝重答的
        assertThat(collected).allMatch(response -> String.valueOf(response.answers().get("结束")).compareTo(String.valueOf(response.answers().get("开始"))) >= 0);
        assertThat(run.items().get("i_end").rejected()).isPositive();
    }

    @Test
    void declinedConsentKeepsNoAnswersAndEndsAtTheDeclineEnding() {
        Built built = build(RICH);
        Run run = RUNNER.run(built.survey(), built.compiled(), 300, 7);
        List<Simulated> declined = run.responses().stream().filter(response -> DryRunner.DECLINED.equals(response.state())).toList();

        assertThat(declined).isNotEmpty().allMatch(response -> response.answers().isEmpty() && "end_declined".equals(response.ending()));
    }

    /** 走到随机分组时才分配（LOG-15）：没用过 AI 的人走另一个分支，不占名额，进入实验的人两组相差不超过 1。 */
    @Test
    void randomGroupsAreAssignedOnArrivalAndStayBalanced() {
        Built built = build(RICH);
        Run run = RUNNER.run(built.survey(), built.compiled(), 200, 11);
        List<Simulated> reached = run.responses().stream().filter(response -> response.assignments().containsKey("f_group")).toList();
        Map<Object, Long> arms = reached.stream().collect(Collectors.groupingBy(response -> response.assignments().get("f_group"), Collectors.counting()));

        assertThat(arms).containsOnlyKeys("A", "B");
        assertThat(Math.abs(arms.get("A") - arms.get("B"))).isLessThanOrEqualTo(1);
        assertThat(run.responses()).filteredOn(Simulated::collected)
                .allMatch(response -> response.assignments().containsKey("f_group") == Boolean.TRUE.equals(response.answers().get("用过")));
    }

    @Test
    void qualityFlagsAreTriggeredSoTheirPipelineIsExercised() {
        Built built = build(RICH);
        Run run = RUNNER.run(built.survey(), built.compiled(), 300, 7);
        List<String> codes = run.responses().stream().flatMap(response -> response.flags().stream()).map(flag -> flag.code()).toList();

        assertThat(codes).contains("SEC-03", "SEC-05");
        assertThat(run.responses()).anyMatch(response -> DryRunner.FLAGGED.equals(response.state()));
        assertThat(run.responses()).anyMatch(response -> DryRunner.SUBMITTED.equals(response.state()));
    }

    @Test
    void sameSeedGivesTheSameResponses() {
        Built built = build(RICH);
        Run first = RUNNER.run(built.survey(), built.compiled(), 50, 42);
        Run second = RUNNER.run(built.survey(), built.compiled(), 50, 42);
        Run other = RUNNER.run(built.survey(), built.compiled(), 50, 43);

        assertThat(second.responses()).isEqualTo(first.responses());
        assertThat(other.responses()).isNotEqualTo(first.responses());
    }

    @Test
    void countMustBeInRange() {
        Built built = build(RICH);
        assertThatThrownBy(() -> RUNNER.run(built.survey(), built.compiled(), 0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RUNNER.run(built.survey(), built.compiled(), DryRunner.MAX_COUNT + 1, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    /** 必答题的校验只有一个特定答案能过，随机答案过不了：答卷卡住，并写成发现。选答题的同样规则只会让它被放弃。 */
    @Test
    void impossibleRuleOnRequiredItemIsReportedAsStuck() {
        Built built = build("""
                {"meta": {"title": "卡住"}, "settings": {},
                 "blocks": [{"id": "b1", "title": "一", "items": [
                   {"id": "i1", "code": "口令", "type": "short_text", "title": "请输入口令", "required": true,
                    "validations": [{"expr": "{口令} = \\"芝麻开门\\"", "message": "口令不对"}]},
                   {"id": "i2", "code": "暗号", "type": "short_text", "title": "暗号", "required": false,
                    "validations": [{"expr": "{暗号} = \\"天王盖地虎\\"", "message": "暗号不对"}]}]}],
                 "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_done"}],
                 "endings": [{"id": "end_done", "title": "谢谢"}]}""");
        Run run = RUNNER.run(built.survey(), built.compiled(), 10, 3);

        assertThat(run.responses()).allMatch(response -> DryRunner.STUCK.equals(response.state()) && "i1".equals(response.stuckItem())
                && "口令不对".equals(response.stuckMessage()));

        Map<String, Object> report = DryRunReport.build(built.survey(), List.of(), run);
        List<Map<String, Object>> findings = findings(report);
        // 选答的“暗号”规则同样过不了，只会被放弃，报为提示；没有一份走完，所以不报结束页没到达。
        assertThat(findings).extracting(finding -> finding.get("code")).containsExactly("DRY-NONE-COLLECTED", "DRY-STUCK", "DRY-HARD-RULE");
        assertThat(findings.get(1).get("message")).asString().startsWith("10 份模拟答卷在“请输入口令”卡住：口令不对。");
        assertThat(findings.get(1).get("itemId")).isEqualTo("i1");
    }

    @Test
    void reportRunsAnalysisComparisonsAndExport() {
        Built built = build(RICH);
        Run run = RUNNER.run(built.survey(), built.compiled(), 120, 5);
        long collected = run.responses().stream().filter(Simulated::collected).count();

        Map<String, Object> report = DryRunReport.build(built.survey(), List.of(), run);

        assertThat(report.get("seed")).isEqualTo("5");
        assertThat(report.get("count")).isEqualTo(120);
        @SuppressWarnings("unchecked")
        Map<String, Object> export = (Map<String, Object>) report.get("export");
        assertThat(export).containsEntry("ok", true).containsEntry("rows", (int) collected);
        assertThat((List<Object>) export.get("columns")).contains("同意", "年龄", "场景", "依赖.a", "推荐", "分组", "总分", "来源");
        @SuppressWarnings("unchecked")
        Map<String, Object> analysis = (Map<String, Object>) report.get("analysis");
        assertThat(analysis).containsEntry("ok", true);
        assertThat((int) analysis.get("results")).isPositive();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> comparisons = (List<Map<String, Object>>) report.get("comparisons");
        assertThat(comparisons).extracting(entry -> entry.get("outcome")).contains("感受A", "满意", "推荐", "依赖.a", "总分");
        Map<String, Object> nps = comparisons.stream().filter(entry -> "推荐".equals(entry.get("outcome"))).findFirst().orElseThrow();
        assertThat(nps).containsEntry("group", "分组").containsEntry("testable", true);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> groups = (List<Map<String, Object>>) report.get("groups");
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0)).containsEntry("code", "分组");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> endings = (List<Map<String, Object>>) report.get("endings");
        assertThat(endings).extracting(entry -> entry.get("id")).containsExactly("end_done", "end_declined");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) report.get("researchQuestions");
        assertThat(questions.get(0)).containsEntry("id", "rq1").containsEntry("items", 2);
        assertThat(findings(report)).noneMatch(finding -> "warning".equals(finding.get("severity")) || "error".equals(finding.get("severity")));
    }

    /** 显示条件要求同时满足两个各 1/5 的条件：编译器看不出问题，模拟答卷很少走到。 */
    @Test
    void reportsItemsThatNeverShowAndEndingsNeverReached() {
        Built built = build("""
                {"meta": {"title": "少见"}, "settings": {},
                 "blocks": [{"id": "b1", "title": "一", "items": [
                   {"id": "i1", "code": "甲", "type": "likert", "title": "甲", "required": true, "props": {"levels": 5}},
                   {"id": "i2", "code": "乙", "type": "likert", "title": "乙", "required": true, "props": {"levels": 5}},
                   {"id": "i3", "code": "丙", "type": "short_text", "title": "只给极端的人", "required": true, "visibleIf": "{甲} = 5 and {乙} = 5 and {甲} != {乙}"}]}],
                 "flow": [{"type": "block", "block": "b1"}, {"type": "end", "ending": "end_done"}],
                 "endings": [{"id": "end_done", "title": "谢谢"}, {"id": "end_spare", "title": "备用结束页"}]}""");
        Run run = RUNNER.run(built.survey(), built.compiled(), 40, 9);

        List<Map<String, Object>> findings = findings(DryRunReport.build(built.survey(), List.of(), run));
        assertThat(findings).extracting(finding -> finding.get("code")).containsExactly("DRY-NEVER-SHOWN", "DRY-ENDING-UNUSED");
        assertThat(findings.get(0)).containsEntry("itemId", "i3");
        assertThat(findings.get(1).get("message")).asString().contains("备用结束页");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> findings(Map<String, Object> report) {
        return (List<Map<String, Object>>) report.get("findings");
    }
}
