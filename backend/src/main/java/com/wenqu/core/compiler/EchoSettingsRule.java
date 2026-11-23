package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.echo.EchoBuilder;
import com.wenqu.core.pack.ScenarioPack;
import com.wenqu.core.survey.SurveyDefinition.EchoSettings;
import com.wenqu.core.survey.SurveyDefinition.Item;

/**
 * 回声（FIL-16）的设置。回声会把汇总结果给填写者看，所以：文字题不汇总；注意力检查题放进去会暴露正确答案；
 * 不允许反馈结果的量表（临床量表等）和测评的结果反馈一样不能展示（PKG-13）；研究问卷开启时提醒可能影响后来的填写者。
 */
final class EchoSettingsRule implements CheckRule {

    private static final Location LOCATION = Location.of("survey", null, "settings.echo");

    @Override
    public void check(CompileContext context) {
        EchoSettings echo = context.survey.settings().echo();
        if (echo == null) {
            return;
        }
        if (echo.items().isEmpty()) {
            context.warning("FIL-16", "回声还没有选要展示的题，提交后不会显示汇总", LOCATION);
        }
        for (String code : echo.items()) {
            Item item = context.items.values().stream().filter(candidate -> code.equals(candidate.code())).findFirst().orElse(null);
            if (item == null) {
                context.error("FIL-16", "回声里的“" + code + "”不是问卷里的题", LOCATION);
                continue;
            }
            String title = item.title() == null || item.title().isBlank() ? code : item.title();
            Location location = Location.of("item", item.id(), "echo");
            if (!EchoBuilder.TYPES.contains(item.type())) {
                context.error("FIL-16", "“" + title + "”不能放进回声：回声只汇总选择题和量表题，不展示文字答案", location);
            } else if (item.hasTag("attention-check")) {
                context.error("FIL-16", "“" + title + "”是注意力检查题，放进回声会暴露正确答案", location);
            } else if (item.origin().isScaleItem() && context.options.scales().find(item.origin().scaleId(), item.origin().scaleVersion())
                    .map(scale -> !scale.allowsFeedback()).orElse(false)) {
                context.error("FIL-16", "“" + title + "”来自不允许向填写者反馈结果的量表（比如临床量表），不能放进回声", location);
            }
        }
        if (context.pack.has(ScenarioPack.RESEARCH_QUESTIONS)) {
            context.warning("FIL-16", "研究问卷开启回声要谨慎：后来的填写者看到前面的汇总，可能改变自己的回答", LOCATION);
        }
    }
}
