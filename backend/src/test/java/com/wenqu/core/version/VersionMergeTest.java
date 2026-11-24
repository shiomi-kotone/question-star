package com.wenqu.core.version;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.version.VersionMerge.Candidate;
import com.wenqu.core.version.VersionMerge.Decision;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 合并统计的版本范围（MGT-10）：逐个和目标版本直接对比，没有破坏性改动的才合并。（覆盖功能：RSP-08 跨版本合并、CHK-14 变更影响分析） */
class VersionMergeTest {

    private static Map<String, Object> survey(String title, List<Map<String, Object>> choices) {
        return Map.of(
                "meta", Map.of("title", "课程反馈"),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        Map.of("id", "i_sat", "code", "满意", "type", "single_choice", "title", title, "props", Map.of("choices", choices))))),
                "flow", List.of(Map.of("type", "block", "block", "b1")));
    }

    private static List<Map<String, Object>> choices(String... labels) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            list.add(Map.of("value", String.valueOf(i + 1), "label", labels[i]));
        }
        return list;
    }

    @Test
    void versionsWithoutBreakingChangesAreMergedWithTheTarget() {
        Candidate v3 = new Candidate(30, 3, survey("你对这门课满意吗？", choices("满意", "一般", "不满意")));
        // v1：只差一个错字
        Candidate v1 = new Candidate(10, 1, survey("你对这门课满意么？", choices("满意", "一般", "不满意")));
        // v2：同一个值换了含义
        Candidate v2 = new Candidate(20, 2, survey("你对这门课满意吗？", choices("满意", "比较满意", "不满意")));

        List<Decision> decisions = VersionMerge.decide(v3, List.of(v3, v2, v1));
        assertThat(decisions).extracting(Decision::number).containsExactly(3, 2, 1);

        Decision target = decisions.get(0);
        assertThat(target.target()).isTrue();
        assertThat(target.included()).isTrue();
        assertThat(target.level()).isNull();

        Decision second = decisions.get(1);
        assertThat(second.included()).isFalse();
        assertThat(second.level()).isEqualTo(VersionDiff.Level.BREAKING);
        // 原因按“从旧版到目标版”的方向写
        assertThat(second.breaking()).containsExactly("“你对这门课满意吗？”的选项“比较满意”改成了“一般”（值都是 2）");

        Decision first = decisions.get(2);
        assertThat(first.included()).isTrue();
        assertThat(first.level()).isEqualTo(VersionDiff.Level.SAFE);
        assertThat(first.changeCount()).isEqualTo(1);
    }

    @Test
    void comparesDirectlyWithTheTargetInsteadOfChainingSteps() {
        // v2 加了“说不清”，v3 又删掉：v1 和 v3 完全一样，可以合并；v2 的答卷可能选了“说不清”，不能合并
        Candidate v1 = new Candidate(1, 1, survey("你对这门课满意吗？", choices("满意", "一般", "不满意")));
        Candidate v2 = new Candidate(2, 2, survey("你对这门课满意吗？", choices("满意", "一般", "不满意", "说不清")));
        Candidate v3 = new Candidate(3, 3, survey("你对这门课满意吗？", choices("满意", "一般", "不满意")));

        List<Decision> decisions = VersionMerge.decide(v3, List.of(v2, v1));
        assertThat(decisions).extracting(Decision::number, Decision::included)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(3, true), org.assertj.core.groups.Tuple.tuple(2, false), org.assertj.core.groups.Tuple.tuple(1, true));
        assertThat(decisions.get(1).breaking()).containsExactly("“你对这门课满意吗？”删除了选项“说不清”");
        assertThat(decisions.get(2).level()).isNull();
    }

    @Test
    void attentionLevelChangesAreMergedButListed() {
        // 新版加了一个选项：旧答卷不可能选到它，可以合并，但要说明
        Candidate v1 = new Candidate(1, 1, survey("你对这门课满意吗？", choices("满意", "不满意")));
        Candidate v2 = new Candidate(2, 2, survey("你对这门课满意吗？", choices("满意", "不满意", "说不清")));
        Decision old = VersionMerge.decide(v2, List.of(v1)).get(1);
        assertThat(old.included()).isTrue();
        assertThat(old.level()).isEqualTo(VersionDiff.Level.ATTENTION);
        assertThat(old.attention()).containsExactly("“你对这门课满意吗？”新增选项“说不清”");
        assertThat(old.breaking()).isEmpty();
    }
}
