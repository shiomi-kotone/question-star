package com.wenqu.core.survey;

/** 耗时估算假设（CHK-13），数值见 docs/功能细化.md 第三节。回收足够答卷后可以用实际耗时校准。 */
public record TimingModel(
        double charsPerSecond,
        double secondsPerOption,
        double choiceBaseSeconds,
        double shortTextSeconds,
        double longTextSeconds,
        double matrixRowSeconds,
        double interviewSeconds,
        double otherSeconds) {

    public static final TimingModel DEFAULT = new TimingModel(6, 0.5, 2, 20, 45, 4, 45, 8);

    public double choiceSeconds(int options) {
        return options * secondsPerOption + choiceBaseSeconds;
    }
}
