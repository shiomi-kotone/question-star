package com.wenqu.core.compiler;

import com.wenqu.core.survey.SurveyDefinition;
import java.util.ArrayList;
import java.util.List;

/** 控制流图的节点。编译产物和前端解释器用的也是这张图。 */
final class CfgNode {

    enum Kind { BLOCK, ITEM, BRANCH, RANDOMIZER, ARM_END, SET, END }

    /** to 为空表示这条路径没有后续，由 CHK-07 报告。label 是分支条件的中文描述，用于路径命名。 */
    record Edge(String to, String label) {
    }

    record ArmTarget(SurveyDefinition.Arm arm, String entry, String end) {
    }

    final String id;
    final Kind kind;
    final List<Edge> edges = new ArrayList<>();

    SurveyDefinition.Block block;
    SurveyDefinition.Item item;
    SurveyDefinition.FlowBranch branch;
    SurveyDefinition.FlowRandomizer randomizer;
    SurveyDefinition.FlowSet set;
    SurveyDefinition.Ending ending;

    /** 顺序执行时的下一个节点。 */
    String next;
    /** 题组被隐藏时跳到这里。 */
    String skip;
    String thenTo;
    String elseTo;
    /** 所在题组是否带显示条件或随机抽题，这时题内答案不算“确定回答”。 */
    boolean conditionalBlock;
    final List<ArmTarget> arms = new ArrayList<>();
    final List<String> jumpTargets = new ArrayList<>();

    CfgNode(String id, Kind kind) {
        this.id = id;
        this.kind = kind;
    }

    @Override
    public String toString() {
        return id;
    }
}
