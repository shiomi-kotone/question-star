package com.wenqu.core.scale;

import com.wenqu.core.scale.ScaleDefinition.Item;
import com.wenqu.core.scale.ScaleDefinition.Option;
import com.wenqu.core.scale.ScaleDefinition.ResponseScale;
import com.wenqu.core.scale.ScaleDefinition.Score;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 检查 JSON Schema 管不到的跨字段规则，以及授权和录入约束。（对应功能：SCL-02 量表校验） */
public final class ScaleValidator {

    public List<Issue> validate(ScaleDefinition scale) {
        List<Issue> issues = new ArrayList<>();
        checkLicense(scale, issues);
        checkUnique("选项组", scale.responseScalesOrEmpty(), ResponseScale::id, issues);
        checkUnique("维度", scale.dimensionsOrEmpty(), ScaleDefinition.Dimension::id, issues);
        checkUnique("题目", scale.itemsOrEmpty(), Item::id, issues);
        checkUnique("分数", scale.scoresOrEmpty(), Score::id, issues);
        checkResponseScales(scale, issues);
        checkItems(scale, issues);
        checkPrompts(scale, issues);
        checkScores(scale, issues);
        return issues;
    }

    private void checkLicense(ScaleDefinition scale, List<Issue> issues) {
        if (scale.license() == null) {
            issues.add(Issue.error("SCALE_LICENSE", "缺少授权信息"));
            return;
        }
        if ("excluded".equals(scale.license().usage())) {
            issues.add(Issue.error("SCALE_EXCLUDED", "这份量表暂不收录，不能导入"));
        }
        boolean verified = scale.transcription() != null && "verified".equals(scale.transcription().status());
        if (scale.isInstrument() && !scale.isDemo() && !verified) {
            issues.add(Issue.error("SCALE_NOT_VERIFIED", "成熟量表必须对照原文逐字核对后才能导入"));
        }
    }

    private <T> void checkUnique(String label, List<T> values, Function<T, String> id, List<Issue> issues) {
        Set<String> seen = new HashSet<>();
        for (T value : values) {
            if (!seen.add(id.apply(value))) {
                issues.add(Issue.error("SCALE_DUPLICATE_ID", label + "编号重复：" + id.apply(value)));
            }
        }
    }

    private void checkResponseScales(ScaleDefinition scale, List<Issue> issues) {
        for (ResponseScale responseScale : scale.responseScalesOrEmpty()) {
            Set<Integer> values = new HashSet<>();
            for (Option option : responseScale.options()) {
                if (!values.add(option.value())) {
                    issues.add(Issue.error("SCALE_DUPLICATE_OPTION", "选项组 " + responseScale.id() + " 有重复的选项值 " + option.value()));
                }
            }
        }
    }

    private void checkItems(ScaleDefinition scale, List<Issue> issues) {
        Set<String> dimensions = scale.dimensionsOrEmpty().stream().map(ScaleDefinition.Dimension::id).collect(Collectors.toSet());
        Map<String, ResponseScale> responseScales = scale.responseScalesOrEmpty().stream()
                .collect(Collectors.toMap(ResponseScale::id, Function.identity(), (left, right) -> left));
        for (Item item : scale.itemsOrEmpty()) {
            if (!dimensions.contains(item.dimension())) {
                issues.add(Issue.error("SCALE_UNKNOWN_DIMENSION", "题目 " + item.id() + " 引用了不存在的维度 " + item.dimension()));
            }
            ResponseScale responseScale = responseScales.get(item.responseScale());
            if (responseScale == null) {
                issues.add(Issue.error("SCALE_UNKNOWN_RESPONSE", "题目 " + item.id() + " 引用了不存在的选项组 " + item.responseScale()));
            } else if (item.isReverse() && responseScale.options().stream().anyMatch(Option::isRecoded)) {
                issues.add(Issue.warning("SCALE_DOUBLE_REVERSE", "题目 " + item.id() + " 标了反向，选项组又重新编码，请确认没有反向两次"));
            }
        }
    }

    /** 题组指导语只能管存在的题，同一道题只能有一条指导语。 */
    private void checkPrompts(ScaleDefinition scale, List<Issue> issues) {
        Set<String> items = scale.itemsOrEmpty().stream().map(Item::id).collect(Collectors.toSet());
        Set<String> covered = new java.util.HashSet<>();
        for (ScaleDefinition.Prompt prompt : scale.promptsOrEmpty()) {
            for (String itemId : prompt.items()) {
                if (!items.contains(itemId)) {
                    issues.add(Issue.error("SCALE_UNKNOWN_ITEM", "指导语 " + prompt.id() + " 引用了不存在的题目 " + itemId));
                } else if (!covered.add(itemId)) {
                    issues.add(Issue.error("SCALE_PROMPT_OVERLAP", "题目 " + itemId + " 有不止一条指导语"));
                }
            }
        }
    }

    private void checkScores(ScaleDefinition scale, List<Issue> issues) {
        Set<String> dimensions = scale.dimensionsOrEmpty().stream().map(ScaleDefinition.Dimension::id).collect(Collectors.toSet());
        Set<String> items = scale.itemsOrEmpty().stream().map(Item::id).collect(Collectors.toSet());
        for (Score score : scale.scoresOrEmpty()) {
            ScaleDefinition.Source source = score.source();
            if (source.dimension() != null && !dimensions.contains(source.dimension())) {
                issues.add(Issue.error("SCALE_UNKNOWN_DIMENSION", "分数 " + score.id() + " 引用了不存在的维度 " + source.dimension()));
                continue;
            }
            if (source.items() != null && !items.containsAll(source.items())) {
                issues.add(Issue.error("SCALE_UNKNOWN_ITEM", "分数 " + score.id() + " 引用了不存在的题目"));
                continue;
            }
            int size = ScaleScorer.itemsOf(scale, score).size();
            if (size == 0) {
                issues.add(Issue.error("SCALE_EMPTY_SCORE", "分数 " + score.id() + " 没有任何题目"));
            } else if (score.missing().minAnswered() != null && score.missing().minAnswered() > size) {
                issues.add(Issue.error("SCALE_MIN_ANSWERED", "分数 " + score.id() + " 要求的最少答题数超过了题目数"));
            }
        }
    }

    public record Issue(String severity, String code, String message) {

        static Issue error(String code, String message) {
            return new Issue("error", code, message);
        }

        static Issue warning(String code, String message) {
            return new Issue("warning", code, message);
        }

        public boolean isError() {
            return "error".equals(severity);
        }
    }
}
