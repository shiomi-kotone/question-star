package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.expr.ExprType;
import com.wenqu.core.pack.ScenarioPack;
import com.wenqu.core.survey.SurveyDefinition.ResultSettings;

/**
 * 结果页设置（PKG-06）。只有打开了结果反馈能力的场景包（测评）才展示结果页：
 * 要展示的必须是数值计算变量；推不出范围时提示一下，结果页就不画分数条。别的包里设了也不生效，提示一句。
 */
final class ResultSettingsRule implements CheckRule {

    private static final Location LOCATION = Location.of("survey", null, "settings.result");

    @Override
    public void check(CompileContext context) {
        ResultSettings settings = context.survey.settings().result();
        boolean showsResult = context.pack.has(ScenarioPack.RESULT_FEEDBACK);
        if (!showsResult) {
            if (settings != null && !settings.variables().isEmpty()) {
                context.hint("PKG-06", "“" + context.pack.label() + "”提交后不展示结果页，结果页设置不会生效", LOCATION);
            }
            return;
        }
        if (settings == null || (settings.variables().isEmpty() && !settings.scales())) {
            context.warning("PKG-06", "结果页还没有选要展示的分数，提交后只显示结束页", LOCATION);
            return;
        }
        for (String name : settings.variables()) {
            Symbol symbol = context.symbols.get(name);
            if (symbol == null || symbol.kind() != Symbol.Kind.VARIABLE) {
                context.error("PKG-06", "结果页要展示的“" + name + "”不是计算变量", LOCATION);
            } else if (symbol.type() != ExprType.NUMBER) {
                context.error("PKG-06", "结果页只展示分数，“" + name + "”不是数值变量", LOCATION);
            } else if (context.variableRange(name).isEmpty()) {
                context.hint("PKG-06", "推不出“" + name + "”的取值范围，结果页只显示分数，不画分数条", LOCATION);
            }
        }
    }
}
