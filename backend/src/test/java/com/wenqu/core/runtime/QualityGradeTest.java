package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 矛盾作答（SEC-06）和质量等级（SEC-07）。量表用仓库里的 IPIP-NEO 自律分量表：q1～q5 正向，q6～q10 反向，选项 1～5。 */
class QualityGradeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static ScaleDefinition scale() throws Exception {
        return JSON.readValue(Files.readString(Path.of("..", "data", "scales", "public", "ipip-neo-c5-self-discipline.json"), StandardCharsets.UTF_8),
                ScaleDefinition.class);
    }

    /** 问卷里放了 q1、q2（正向）和 q6、q7（反向）。 */
    private static SurveyDefinition survey() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (String id : List.of("q1", "q2", "q6", "q7")) {
            items.add(Map.of("id", "i_" + id, "code", id, "type", "single_choice", "title", id,
                    "props", Map.of("choices", List.of(Map.of("value", "1", "label", "1"), Map.of("value", "5", "label", "5"))),
                    "origin", Map.of("type", "scale", "scaleId", "ipip-neo-c5-self-discipline", "scaleVersion", "1", "itemId", id)));
        }
        return SurveyReader.read(Map.of("meta", Map.of("title", "质量测试"), "settings", Map.of(),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", items))));
    }

    private static List<QualityChecker.Flag> check(Object q1, Object q2, Object q6, Object q7) throws Exception {
        Map<String, Object> answers = new java.util.HashMap<>();
        if (q1 != null) answers.put("q1", q1);
        if (q2 != null) answers.put("q2", q2);
        if (q6 != null) answers.put("q6", q6);
        if (q7 != null) answers.put("q7", q7);
        return ContradictionCheck.check(survey(), List.of(scale()), answers);
    }

    @Test
    void sameExtremeOnOppositeStatementsIsAContradiction() throws Exception {
        List<QualityChecker.Flag> high = check("5", "5", "5", "5");
        assertThat(high).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("SEC-06");
            assertThat(flag.message()).contains("意思相反的正向题和反向题都选了最高一档").endsWith("前后矛盾");
        });
        assertThat(check("1", 1, "1", "1")).singleElement().satisfies(flag -> assertThat(flag.message()).contains("最低一档"));
    }

    @Test
    void consistentOrMiddleAnswersAreFine() throws Exception {
        // 正向题选 5、反向题选 1：一致
        assertThat(check("5", "5", "1", "1")).isEmpty();
        // 都选中间的 3：可能是连选（SEC-04 管），但不算意思相反的极端
        assertThat(check("3", "3", "3", "3")).isEmpty();
        // 没答反向题：没法比
        assertThat(check("5", "5", null, null)).isEmpty();
        // 正向题不是全部最高
        assertThat(check("5", "4", "5", "5")).isEmpty();
        // 量表不在完整原题的名单里：不检查
        Map<String, Object> answers = Map.of("q1", "5", "q2", "5", "q6", "5", "q7", "5");
        assertThat(ContradictionCheck.check(survey(), List.of(), answers)).isEmpty();
    }

    @Test
    void gradeCountsDistinctSignals() {
        assertThat(QualityGrade.of(List.of())).isEqualTo(new QualityGrade.Grade("ok", 0, List.of()));
        assertThat(QualityGrade.of(null).level()).isEqualTo("ok");
        Map<String, Object> speed = Map.of("code", "SEC-03", "message", "用时 20 秒，预计至少需要 90 秒");
        Map<String, Object> attention = Map.of("code", "SEC-05", "message", "注意力题“注意”答错了");
        QualityGrade.Grade one = QualityGrade.of(List.of(speed));
        assertThat(one.level()).isEqualTo("doubtful");
        assertThat(one.reasons()).containsExactly("用时 20 秒，预计至少需要 90 秒");
        // 同一种信号出现两次仍算一种
        assertThat(QualityGrade.of(List.of(speed, speed)).signals()).isEqualTo(1);
        QualityGrade.Grade two = QualityGrade.of(List.of(speed, new QualityChecker.Flag("SEC-06", "前后矛盾"), attention));
        assertThat(two.level()).isEqualTo("poor");
        assertThat(two.signals()).isEqualTo(3);
    }
}
