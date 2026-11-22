package com.wenqu.core.compiler;

import com.wenqu.core.pack.ScenarioPack;
import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/** CHK-20：统计没有经过人修改的 AI 草拟题比例。 */
public final class ProvenanceRule implements CheckRule {

    @Override
    public void check(CompileContext context) {
        int answerable = 0;
        int untouched = 0;
        for (Item item : context.items.values()) {
            if (!context.isAnswerable(item)) {
                continue;
            }
            answerable++;
            if ("ai_draft".equals(item.origin().type()) && hash(item.title()).equals(item.origin().draftHash())) {
                untouched++;
            }
        }
        if (untouched == 0) {
            return;
        }
        double ratio = (double) untouched / answerable;
        String percent = String.format(Locale.ROOT, "%.0f%%", ratio * 100);
        Location location = Location.of("survey", "origin");
        String message = "问卷中 " + percent + " 的题（" + untouched + "/" + answerable + "）是 AI 草拟且没有修改过";
        if (context.pack.has(ScenarioPack.PROVENANCE_GATE) && ratio >= context.options.aiDraftRatio()) {
            context.warning("CHK-20", message, location);
        } else {
            context.hint("CHK-20", message, location);
        }
    }

    /** 题干的 SHA-256，量表原题的 origin.textHash 用它（SCL-05）。模板生成量表题时也用同一个函数。 */
    public static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
