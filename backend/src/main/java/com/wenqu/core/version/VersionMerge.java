package com.wenqu.core.version;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 哪些版本的答卷可以合在一起统计（MGT-10，docs/功能细化.md 第六节）。
 *
 * <p>以目标版本（通常是当前发布版本）的定义为准，逐个拿旧版本和它直接对比：没有破坏性改动的合并，有的单独统计。
 * 不按“上一版—这一版”串起来判断：v2 加了一个选项、v3 又删掉，v1 和 v3 其实一样，可以合并；
 * 反过来，每一步都只是“注意”级别，累积起来也可能出现破坏（比如先改名再删题），直接对比才可靠。
 */
public final class VersionMerge {

    private static final int MAX_REASONS = 3;

    private VersionMerge() {
    }

    /** 一个发布版本：数据库 id、版本号和问卷定义。 */
    public record Candidate(long id, int number, Map<String, Object> definition) {}

    /**
     * 一个版本的结论。target 为真表示它就是目标版本；level 是相对目标版本的最高改动级别，没有改动时为 null；
     * breaking 是破坏性改动（不能合并的原因），attention 是合并后要注意的改动，各最多三条。
     */
    public record Decision(long id, int number, boolean target, boolean included, VersionDiff.Level level,
                           List<String> breaking, List<String> attention, int changeCount) {}

    public static List<Decision> decide(Candidate target, List<Candidate> others) {
        List<Decision> decisions = new ArrayList<>();
        decisions.add(new Decision(target.id(), target.number(), true, true, null, List.of(), List.of(), 0));
        for (Candidate other : others) {
            if (other.id() == target.id()) {
                continue;
            }
            VersionDiff.Result diff = VersionDiff.compare(other.definition(), target.definition());
            boolean included = diff.count(VersionDiff.Level.BREAKING) == 0;
            decisions.add(new Decision(other.id(), other.number(), false, included, diff.level(),
                    summaries(diff, VersionDiff.Level.BREAKING), summaries(diff, VersionDiff.Level.ATTENTION), diff.changes().size()));
        }
        return List.copyOf(decisions);
    }

    private static List<String> summaries(VersionDiff.Result diff, VersionDiff.Level level) {
        return diff.changes().stream().filter(change -> change.level() == level).map(VersionDiff.Change::summary).limit(MAX_REASONS).toList();
    }
}
