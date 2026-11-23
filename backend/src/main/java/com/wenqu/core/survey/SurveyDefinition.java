package com.wenqu.core.survey;

import java.util.List;
import java.util.Map;

/** 问卷协议在内存里的形式，字段含义见 protocol/survey.schema.json。 */
public record SurveyDefinition(
        Meta meta,
        Settings settings,
        List<HiddenField> hiddenFields,
        List<Variable> variables,
        List<ResearchQuestion> researchQuestions,
        List<Block> blocks,
        List<FlowNode> flow,
        List<Ending> endings) {

    /** kind 是场景包编号（PKG-01），由 ScenarioPacks 解释，这里不判断具体取值。 */
    public record Meta(String title, String kind) {
    }

    /** themeId 是填写端配色主题（THM-04），缺省为 null；result 是结果页设置（PKG-06、PKG-13），没设时为 null。 */
    public record Settings(String anonymity, boolean aiEnabled, String themeId, ResultSettings result, EchoSettings echo) {
    }

    /** 回声（FIL-16）：提交后给填写者看哪些题的汇总，答卷满 minResponses 份才显示。没设或关闭时为 null。 */
    public record EchoSettings(int minResponses, List<String> items) {
    }

    /** 结果页展示哪些计算变量、要不要展示量表得分。 */
    public record ResultSettings(List<String> variables, boolean scales) {
    }

    public record HiddenField(String name, String source, Object defaultValue) {
    }

    public record Variable(String name, String type, String expr, String label) {
    }

    /** analyses 是预先计划的分析（RES-06），没写时为空列表。 */
    public record ResearchQuestion(String id, String text, List<PlannedAnalysis> analyses) {
    }

    /**
     * 研究问题预先计划的一项分析（RES-06）。type 决定用哪几个字段：
     * crosstab 用 row、column；compare 用 group、outcome；correlation 用 variables（2～12 个）和 method（auto、pearson、spearman，可省）。
     */
    public record PlannedAnalysis(String type, String row, String column, String group, String outcome, List<String> variables, String method) {
    }

    public record Block(String id, String title, String visibleIf, boolean shuffleItems, Integer pickItems, List<Item> items) {
    }

    public record Item(
            String id,
            String code,
            String type,
            String title,
            String description,
            boolean required,
            String visibleIf,
            String enableIf,
            String requiredIf,
            List<Validation> validations,
            List<Jump> jumps,
            Map<String, Object> props,
            List<String> tags,
            List<String> rq,
            Origin origin) {

        public boolean isConditional() {
            return visibleIf != null || enableIf != null || requiredIf != null;
        }

        public boolean hasTag(String tag) {
            return tags.contains(tag);
        }
    }

    public record Validation(String expr, String message) {
    }

    public record Jump(String when, Target to) {
    }

    public record Target(String kind, String id) {
    }

    /** scaleId、scaleVersion、itemId、textHash 只有成熟量表的题目才有，draftHash 只有 AI 草拟题才有。 */
    /** part 只用在量表附带的说明文字上：prompt 是题组指导语（promptId 是量表里的编号），credit 是条款要求的署名。 */
    public record Origin(String type, String draftHash, String scaleId, String scaleVersion, String itemId, String textHash, String part, String promptId) {
        public boolean isScale() {
            return "scale".equals(type);
        }

        /** 量表的题目本身（不是附带的说明文字）。 */
        public boolean isScaleItem() {
            return isScale() && part == null;
        }
    }

    /** redirectUrl 是完成后跳转的地址（THM-02），缺省为 null。 */
    public record Ending(String id, String title, String redirectUrl) {
    }

    public sealed interface FlowNode permits FlowBlock, FlowBranch, FlowRandomizer, FlowSet, FlowEnd {
    }

    public record FlowBlock(String block) implements FlowNode {
    }

    public record FlowBranch(String id, String when, List<FlowNode> then, List<FlowNode> otherwise) implements FlowNode {
    }

    public record FlowRandomizer(String id, String mode, String saveAs, String balance, List<Arm> arms) implements FlowNode {
        public boolean isAssign() {
            return "assign".equals(mode);
        }
    }

    public record Arm(String value, String label, Double weight, List<FlowNode> flow) {
    }

    public record FlowSet(String id, String name, String value) implements FlowNode {
    }

    public record FlowEnd(String ending) implements FlowNode {
    }
}
