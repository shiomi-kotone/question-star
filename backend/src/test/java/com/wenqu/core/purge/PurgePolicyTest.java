package com.wenqu.core.purge;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.purge.PurgePolicy.Counts;
import org.junit.jupiter.api.Test;

/** 彻底删除（MGT-16）的确认和清单。 */
class PurgePolicyTest {

    @Test
    void confirmationNeedsTheExactTitle() {
        assertThat(PurgePolicy.confirmed("课程反馈", "课程反馈")).isTrue();
        assertThat(PurgePolicy.confirmed("课程反馈", "  课程反馈 ")).isTrue();
        assertThat(PurgePolicy.confirmed("课程反馈", "课程反馈 2")).isFalse();
        assertThat(PurgePolicy.confirmed("课程反馈", "")).isFalse();
        assertThat(PurgePolicy.confirmed("课程反馈", null)).isFalse();
        assertThat(PurgePolicy.confirmed("Course", "course")).isFalse();
    }

    @Test
    void fullListsForASurveyWithData() {
        // 非测试答卷 130 = 有效 120 + 无效 3 + 已撤回 2 + 未完成 5
        Counts counts = new Counts(3, 130, 120, 3, 2, 5, 4, 40, 2, 45, 1, 6);
        assertThat(PurgePolicy.deleted(counts)).containsExactly(
                "问卷、草稿和 3 个发布版本",
                "答卷 130 份（有效 120、无效 3、已撤回 2、未完成 5）",
                "测试答卷 4 份",
                "2 个投放链接，链接随之失效",
                "45 条动态");
        assertThat(PurgePolicy.kept(counts)).containsExactly(
                "从这份问卷存的 1 个模板：模板是清理过的副本，会保留",
                "6 条 AI 调用用量记录：只有用量、不含内容，会和问卷断开",
                "一条删除记录：标题、删除时间和上面的数量，在回收站的“删除记录”里，用来证明删过");
        assertThat(PurgePolicy.notes(counts)).containsExactly(
                "40 位填写者领了回执码。之后用回执码查询，会看到问卷已被彻底删除、答卷一起删除了",
                "已经导出的答卷文件不在系统里，需要你自己删除",
                "删除后无法恢复");
    }

    @Test
    void emptyDraftOnlyMentionsWhatExists() {
        Counts counts = new Counts(0, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 0);
        assertThat(PurgePolicy.deleted(counts)).containsExactly("问卷和草稿", "没有答卷", "2 条动态");
        assertThat(PurgePolicy.kept(counts)).hasSize(1);
        assertThat(PurgePolicy.notes(counts)).containsExactly("删除后无法恢复");

        // 只有测试答卷：不说“没有答卷”，零份的类别不写
        Counts tests = new Counts(1, 1, 0, 0, 1, 0, 3, 0, 1, 0, 0, 0);
        assertThat(PurgePolicy.deleted(tests)).containsExactly("问卷、草稿和 1 个发布版本", "答卷 1 份（已撤回 1）", "测试答卷 3 份",
                "1 个投放链接，链接随之失效");
    }

    @Test
    void participantNotice() {
        assertThat(PurgePolicy.participantNotice("课程反馈", "2026-11-22"))
                .isEqualTo("问卷“课程反馈”已于 2026-11-22 被研究者彻底删除，你的答卷也一起删除了，系统里不再保存它的内容。");
    }
}
