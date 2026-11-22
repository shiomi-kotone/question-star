package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** CHK-16：承诺匿名，实际配置却能识别到人。 */
final class AnonymityRule implements CheckRule {

    private static final Pattern IDENTITY = Pattern.compile("手机号|手机号码|电话号码|身份证|姓名|学号|工号|微信号|QQ号|家庭住址");
    private static final Set<String> IDENTITY_FORMATS = Set.of("phone", "email", "id_card");

    @Override
    public void check(CompileContext context) {
        if (!"anonymous".equals(context.survey.settings().anonymity())) {
            return;
        }
        Location settings = Location.of("survey", "settings.anonymity");
        if (context.options.repeatLimits().contains("device")) {
            context.warning("CHK-16", "问卷声明匿名，但投放配置按设备限制重复填写，这会记录设备信息", settings);
        }
        if (context.options.repeatLimits().contains("account")) {
            context.warning("CHK-16", "问卷声明匿名，但投放配置要求登录账号", settings);
        }
        for (Item item : context.items.values()) {
            if (!context.isAnswerable(item)) {
                continue;
            }
            Matcher matcher = IDENTITY.matcher(item.title() == null ? "" : item.title());
            Object format = item.props().get("format");
            if (matcher.find()) {
                context.warning("CHK-16", "问卷声明匿名，但这道题在收集“" + matcher.group() + "”", Location.of("item", item.id()));
            } else if (format != null && IDENTITY_FORMATS.contains(format.toString())) {
                context.warning("CHK-16", "问卷声明匿名，但这道题要求填写能识别身份的信息", Location.of("item", item.id()));
            }
        }
    }
}
