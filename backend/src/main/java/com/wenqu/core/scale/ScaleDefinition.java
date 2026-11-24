package com.wenqu.core.scale;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;

/** 量表定义，结构与 protocol/scale.schema.json 一一对应。（对应功能：SCL-01 量表格式、SCL-09 场景模板） */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ScaleDefinition(
        String schemaVersion,
        String id,
        String version,
        String kind,
        Boolean demo,
        Map<String, String> name,
        String abbreviation,
        License license,
        Audience audience,
        Transcription transcription,
        List<ResponseScale> responseScales,
        List<Dimension> dimensions,
        List<Item> items,
        Scoring scoring,
        List<Prompt> prompts) {

    public boolean isDemo() {
        return Boolean.TRUE.equals(demo);
    }

    /**
     * 能不能按得分给填写者看结果（PKG-13，docs/量表格式.md 第七节）：临床量表一律不行，feedbackAllowed 为假不行，没写受众也不行。
     */
    public boolean allowsFeedback() {
        return audience != null && audience.feedbackAllowed() && !"clinical".equals(audience.sensitivity());
    }

    public boolean isInstrument() {
        return "instrument".equals(kind);
    }

    public List<ResponseScale> responseScalesOrEmpty() {
        return responseScales == null ? List.of() : responseScales;
    }

    public List<Dimension> dimensionsOrEmpty() {
        return dimensions == null ? List.of() : dimensions;
    }

    public List<Item> itemsOrEmpty() {
        return items == null ? List.of() : items;
    }

    public List<Prompt> promptsOrEmpty() {
        return prompts == null ? List.of() : prompts;
    }

    public List<Score> scoresOrEmpty() {
        return scoring == null || scoring.scores() == null ? List.of() : scoring.scores();
    }

    /** creditLine 是条款要求向填写者展示的署名，没有时为 null。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record License(String category, String usage, boolean publicRepoAllowed, String creditLine) {}

    /** 题组指导语：原文里放在 items 这几题前面的说明，逐字取自原文。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Prompt(String id, Map<String, String> text, List<String> items) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Audience(String sensitivity, boolean feedbackAllowed) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Transcription(String status) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ResponseScale(String id, List<Option> options) {

        public double minScore() {
            return options.stream().mapToDouble(Option::scoreValue).min().orElseThrow();
        }

        public double maxScore() {
            return options.stream().mapToDouble(Option::scoreValue).max().orElseThrow();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Option(int value, Map<String, String> label, Double score) {

        public double scoreValue() {
            return score != null ? score : value;
        }

        public boolean isRecoded() {
            return score != null && score != value;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Dimension(String id, Map<String, String> name, Reliability reliability) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Reliability(Double alpha) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Item(String id, Map<String, String> text, String dimension, String responseScale, Boolean reverse) {

        public boolean isReverse() {
            return Boolean.TRUE.equals(reverse);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Scoring(List<Score> scores) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Score(
            String id,
            Map<String, String> label,
            Source source,
            String aggregate,
            Missing missing,
            Transform transform,
            Integer decimals,
            Norm norm) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Source(String dimension, List<String> items, Boolean allItems) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Missing(String policy, Integer minAnswered) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Transform(String type, List<Double> to) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Norm(String type, String population, Double mean, Double sd, List<List<Double>> points) {}
}
