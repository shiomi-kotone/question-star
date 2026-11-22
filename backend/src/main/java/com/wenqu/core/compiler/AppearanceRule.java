package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.survey.SurveyDefinition.Ending;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * CHK-22：外观设置检查（THM-02、THM-04）。
 * 结束页跳转地址只允许 http、https 的绝对地址；配色主题要是填写端认识的预设。
 */
final class AppearanceRule implements CheckRule {

    /**
     * 填写端的配色预设，必须和 frontend/src/fill/theme.ts 的 FILL_THEMES 一致。
     * 前端 theme.spec.ts 会读这个文件核对两边的列表，改了一边测试就会失败。
     */
    static final Set<String> THEME_IDS = Set.of("wenqu", "lake", "moss", "dusk");

    @Override
    public void check(CompileContext context) {
        for (Ending ending : context.survey.endings()) {
            String url = ending.redirectUrl();
            if (url == null || url.isBlank()) {
                continue;
            }
            problem(url).ifPresent(message -> context.error("CHK-22", message, Location.of("ending", ending.id(), "redirectUrl")));
        }
        String themeId = context.survey.settings().themeId();
        if (themeId != null && !THEME_IDS.contains(themeId)) {
            context.warning("CHK-22", "配色主题“" + themeId + "”不存在，填写端会改用默认主题", Location.of("survey", "settings.themeId"));
        }
    }

    /** 不合格时返回原因。和前端 safeRedirectUrl 的判断一致：去掉首尾空白后必须以 http:// 或 https:// 开头，并且有主机名。 */
    static Optional<String> problem(String raw) {
        String url = raw.trim();
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            int colon = url.indexOf(':');
            int slash = url.indexOf('/');
            boolean hasScheme = colon > 0 && (slash < 0 || colon < slash);
            String scheme = hasScheme ? lower.substring(0, colon) : "";
            if (hasScheme && !scheme.equals("http") && !scheme.equals("https")) {
                return Optional.of("跳转地址只能用 http 或 https。“" + url.substring(0, colon + 1)
                        + "”这类地址虽然格式合法，但可能在填写者的浏览器里执行代码或打开本地内容");
            }
            return Optional.of("跳转地址要写完整，以 http:// 或 https:// 开头");
        }
        try {
            URI uri = new URI(url);
            if (uri.getHost() == null || uri.getHost().isEmpty()) {
                return Optional.of("跳转地址缺少网站域名");
            }
        } catch (URISyntaxException e) {
            return Optional.of("跳转地址格式不正确，可能含有空格或不允许的字符");
        }
        return Optional.empty();
    }
}
