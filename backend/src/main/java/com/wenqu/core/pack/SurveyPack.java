package com.wenqu.core.pack;

import java.util.Map;
import java.util.Set;

/** 调查包（PKG-02）：通用调查，作为基准场景。只有一页空白和一个结束页，不加任何专属规则。 */
public final class SurveyPack implements ScenarioPack {

    public static final String KIND = "survey";

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public String label() {
        return "普通调查";
    }

    @Override
    public String summary() {
        return "课程反馈、活动报名这类收集。从一页空白开始。";
    }

    @Override
    public Set<String> features() {
        return Set.of();
    }

    @Override
    public Map<String, Object> starter(String title) {
        return new Starter(title, KIND, Starter.map("displayMode", "page", "showProgress", true, "anonymity", "confidential"))
                .block("b_1", "第一页")
                .flow(Starter.flowBlock("b_1"), Starter.flowEnd("end_done"))
                .ending("end_done", "感谢参与", "你的回答已提交。")
                .build();
    }
}
