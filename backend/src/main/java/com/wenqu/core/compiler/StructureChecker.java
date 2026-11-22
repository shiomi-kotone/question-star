package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.survey.QuestionType;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.FlowBranch;
import com.wenqu.core.survey.SurveyDefinition.FlowNode;
import com.wenqu.core.survey.SurveyDefinition.FlowRandomizer;
import com.wenqu.core.survey.SurveyDefinition.FlowSet;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyDefinition.ResearchQuestion;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** JSON Schema 管不到的结构问题：编号重复、题型不存在、题型属性不合法（CHK-01、CHK-03）。 */
final class StructureChecker {

    private final CompileContext context;

    StructureChecker(CompileContext context) {
        this.context = context;
    }

    void run() {
        Set<String> itemIds = new HashSet<>();
        Set<String> blockIds = new HashSet<>();
        Set<String> codes = new HashSet<>();
        context.survey.hiddenFields().forEach(field -> claim(codes, field.name(), Location.of("survey", field.name())));
        context.survey.variables().forEach(variable -> claim(codes, variable.name(), Location.of("variable", variable.name())));

        for (Block block : context.survey.blocks()) {
            if (!blockIds.add(block.id())) {
                context.error("CHK-03", "题组编号“" + block.id() + "”重复了", Location.of("block", block.id()));
            }
            if (block.pickItems() != null && block.pickItems() > block.items().size()) {
                context.error("CHK-01", "随机抽取的题目数超过了题组的题目总数", Location.of("block", block.id(), "pickItems"));
            }
            for (Item item : block.items()) {
                if (!itemIds.add(item.id())) {
                    context.error("CHK-03", "题目编号“" + item.id() + "”重复了", Location.of("item", item.id()));
                }
                checkItem(item, codes);
            }
        }

        Set<String> endingIds = new HashSet<>();
        context.survey.endings().forEach(ending -> {
            if (!endingIds.add(ending.id())) {
                context.error("CHK-03", "结束页编号“" + ending.id() + "”重复了", Location.of("ending", ending.id()));
            }
        });

        Set<String> questions = new HashSet<>();
        for (ResearchQuestion question : context.survey.researchQuestions()) {
            if (!questions.add(question.id())) {
                context.error("CHK-03", "研究问题编号“" + question.id() + "”重复了", Location.of("rq", question.id()));
            }
        }
        checkFlowIds(context.survey.flow(), new HashSet<>());
    }

    private void checkItem(Item item, Set<String> codes) {
        Location location = Location.of("item", item.id());
        var type = context.typeOf(item);
        if (type.isEmpty()) {
            context.error("CHK-01", "不认识的题型“" + item.type() + "”", location);
            return;
        }
        QuestionType questionType = type.get();
        if (questionType.answerable() && item.code() == null) {
            context.error("CHK-01", "这道题缺少变量名（code）", location);
        }
        if (item.code() != null) {
            claim(codes, item.code(), location);
        }
        questionType.checkProps(item.props()).forEach(problem -> context.error("CHK-01", problem, Location.of("item", item.id(), "props")));
        for (String rq : item.rq()) {
            boolean exists = context.survey.researchQuestions().stream().anyMatch(q -> q.id().equals(rq));
            if (!exists) {
                context.error("CHK-03", "挂靠的研究问题“" + rq + "”不存在", Location.of("item", item.id(), "rq"));
            }
        }
    }

    private void claim(Set<String> codes, String code, Location location) {
        if (!codes.add(code)) {
            context.error("CHK-03", "变量名“" + code + "”重复了，导出和表达式都靠它区分题目", location);
        }
    }

    private void checkFlowIds(List<FlowNode> flow, Set<String> ids) {
        for (FlowNode node : flow) {
            switch (node) {
                case FlowBranch branch -> {
                    claimFlow(ids, branch.id());
                    checkFlowIds(branch.then(), ids);
                    if (branch.otherwise() != null) {
                        checkFlowIds(branch.otherwise(), ids);
                    }
                }
                case FlowRandomizer randomizer -> {
                    claimFlow(ids, randomizer.id());
                    List<String> values = new ArrayList<>();
                    for (SurveyDefinition.Arm arm : randomizer.arms()) {
                        if (values.contains(arm.value())) {
                            context.error("CHK-03", "随机分组的值“" + arm.value() + "”重复了", Location.of("flow", randomizer.id()));
                        }
                        values.add(arm.value());
                        checkFlowIds(arm.flow(), ids);
                    }
                }
                case FlowSet set -> claimFlow(ids, set.id());
                default -> {
                }
            }
        }
    }

    private void claimFlow(Set<String> ids, String id) {
        if (!ids.add(id)) {
            context.error("CHK-03", "流程节点编号“" + id + "”重复了", Location.of("flow", id));
        }
    }
}
