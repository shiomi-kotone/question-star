package com.wenqu.core.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.wenqu.core.stats.ChannelComparison.Input;
import com.wenqu.core.stats.ChannelComparison.Result;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * DST-16 渠道分析。填写中和配额已满不算进检验。卡方的期望值手算：表 [30,10] [20,20] [10,10]，N = 100，列合计 60、40，
 * 期望 [24,16] [24,16] [12,8]，χ² = 36/24 + 36/16 + 16/24 + 16/16 + 4/12 + 4/8 = 6.25，df = 2，
 * df = 2 时 p = exp(−χ²/2) = exp(−3.125) ≈ 0.0439369，Cramér's V = √(6.25 / 100) = 0.25。
 */
class ChannelComparisonTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 22, 12, 0);

    private static List<ResponseOverview.Row> rows(int completed, int dropped, int active, int screened) {
        List<ResponseOverview.Row> rows = new ArrayList<>();
        for (int i = 0; i < completed; i++) {
            rows.add(new ResponseOverview.Row("submitted", "end", NOW.minusDays(1), 60_000L + i));
        }
        for (int i = 0; i < dropped; i++) {
            rows.add(new ResponseOverview.Row("in_progress", null, NOW.minusDays(1), null));
        }
        for (int i = 0; i < active; i++) {
            rows.add(new ResponseOverview.Row("in_progress", null, NOW.minusMinutes(1), null));
        }
        for (int i = 0; i < screened; i++) {
            rows.add(new ResponseOverview.Row("abandoned", null, NOW.minusDays(1), null, true));
        }
        return rows;
    }

    @Test
    void completionRatesAreComparedWithChiSquare() {
        Result result = ChannelComparison.compare(List.of(
                new Input(1, "班级群", false, null, null, rows(30, 10, 0, 0)),
                new Input(2, "公众号", false, null, null, rows(20, 20, 0, 5)),
                new Input(3, "名单", true, 50L, 40L, rows(10, 10, 3, 0))), NOW);
        assertThat(result.skipped()).isNull();
        assertThat(result.completion().chiSquare()).isEqualTo(6.25);
        assertThat(result.completion().df()).isEqualTo(2);
        assertThat(result.completion().pValue()).isCloseTo(0.0439369336, within(1e-8));
        assertThat(result.completion().significant()).isTrue();
        assertThat(result.completion().cramersV()).isEqualTo(0.25);
        assertThat(result.completion().lowExpected()).isFalse();
        assertThat(result.completion().n()).isEqualTo(100);
        // 配额筛掉的单独计数，算进开始人数，但不算进检验。
        assertThat(result.channels().get(1).overview().screened()).isEqualTo(5);
        assertThat(result.channels().get(1).overview().started()).isEqualTo(45);
        // 名单链接的回复率 = 完成 / 名单人数 = 10 / 50。
        assertThat(result.channels().get(2).responseRate()).isEqualTo(20.0);
        assertThat(result.channels().get(0).responseRate()).isNull();
        // 检验口径：30/40、20/40、10/20（名单链接的 3 人还在填，不算）。
        assertThat(result.channels()).extracting(ChannelComparison.Channel::testRate).containsExactly(75.0, 50.0, 50.0);
        assertThat(result.channels()).allMatch(ChannelComparison.Channel::inTest);
    }

    @Test
    void testRateIgnoresScreenedAndChannelsWithoutTestableCases() {
        // 外审第 17 条：甲 40 完成、60 筛掉；乙 20 完成、20 离开；丙 100 筛掉。检验只有甲乙：[[40,0],[20,20]]。
        Result result = ChannelComparison.compare(List.of(
                new Input(1, "甲", false, null, null, rows(40, 0, 0, 60)),
                new Input(2, "乙", false, null, null, rows(20, 20, 0, 0)),
                new Input(3, "丙", false, null, null, rows(0, 0, 0, 100))), NOW);
        assertThat(result.channels()).extracting(ChannelComparison.Channel::inTest).containsExactly(true, true, false);
        assertThat(result.channels()).extracting(ChannelComparison.Channel::testRate).containsExactly(100.0, 50.0, null);
        // χ² = N(ad − bc)² / (行列合计之积) = 80 × (40×20 − 0×20)² / (40 × 40 × 60 × 20) = 26.67
        assertThat(result.completion().chiSquare()).isEqualTo(26.67);
        assertThat(result.completion().n()).isEqualTo(80);
    }

    @Test
    void skippedWhenThereIsNothingToCompare() {
        assertThat(ChannelComparison.compare(List.of(new Input(1, "A", false, null, null, rows(3, 1, 0, 0))), NOW).completion()).isNull();
        Result allDone = ChannelComparison.compare(List.of(
                new Input(1, "A", false, null, null, rows(3, 0, 0, 0)),
                new Input(2, "B", false, null, null, rows(4, 0, 2, 0))), NOW);
        assertThat(allDone.completion()).isNull();
        assertThat(allDone.skipped()).contains("都完成了");
    }

    @Test
    void smallCountsAreMarked() {
        Result small = ChannelComparison.compare(List.of(
                new Input(1, "A", false, null, null, rows(3, 1, 0, 0)),
                new Input(2, "B", false, null, null, rows(1, 3, 0, 0))), NOW);
        assertThat(small.completion().lowExpected()).isTrue();
    }
}
