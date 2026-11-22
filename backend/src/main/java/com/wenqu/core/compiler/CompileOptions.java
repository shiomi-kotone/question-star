package com.wenqu.core.compiler;

import com.wenqu.core.pack.ScenarioPacks;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.survey.QuestionTypes;
import com.wenqu.core.survey.TimingModel;
import java.util.Set;

/**
 * 编译参数。
 *
 * @param repeatLimits 这份问卷各投放配置的重复限制，用于 CHK-16
 * @param aiDraftRatio 研究问卷里未修改的 AI 草拟题达到这个比例时警告（CHK-20）
 * @param scales 量表库，用于核对原题是否被改动（SCL-05）
 */
public record CompileOptions(
        QuestionTypes types,
        TimingModel timing,
        int maxPaths,
        Set<String> repeatLimits,
        double aiDraftRatio,
        ScaleCatalog scales,
        ScenarioPacks packs) {

    public static CompileOptions defaults() {
        return new CompileOptions(QuestionTypes.builtIn(), TimingModel.DEFAULT, 512, Set.of(), 0.5, ScaleCatalog.EMPTY, ScenarioPacks.builtIn());
    }

    public CompileOptions withRepeatLimits(Set<String> limits) {
        return new CompileOptions(types, timing, maxPaths, limits, aiDraftRatio, scales, packs);
    }

    public CompileOptions withScales(ScaleCatalog catalog) {
        return new CompileOptions(types, timing, maxPaths, repeatLimits, aiDraftRatio, catalog, packs);
    }

    /** 场景包注册表（EXT-04），测试里可以加一个自己的包。 */
    public CompileOptions withPacks(ScenarioPacks registry) {
        return new CompileOptions(types, timing, maxPaths, repeatLimits, aiDraftRatio, scales, registry);
    }
}
