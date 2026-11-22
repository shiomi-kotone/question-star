package com.wenqu.core.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.ai.ReviewRewrite.Rewrite;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AI-10：写法检查的改写要能直接采纳，不合格的部分丢掉。 */
class ReviewRewriteTest {

    private static final List<String> CHOICES = List.of("非常好", "一般般");

    private static Map<String, Object> rewrite(String title, String... options) {
        Map<String, Object> rewrite = new HashMap<>();
        rewrite.put("title", title);
        rewrite.put("options", new ArrayList<>(Arrays.asList(options)));
        return rewrite;
    }

    @Test
    void validRewriteIsTrimmed() {
        assertThat(ReviewRewrite.check(rewrite("  你对课程的总体评价是？ ", " 很好 ", "一般", "较差"), "总体感受", CHOICES))
                .isEqualTo(new Rewrite("你对课程的总体评价是？", List.of("很好", "一般", "较差")));
    }

    @Test
    void blankOrMissingTitleGivesNull() {
        assertThat(ReviewRewrite.check(rewrite("   "), "原题", null)).isNull();
        assertThat(ReviewRewrite.check(Map.of("options", List.of()), "原题", null)).isNull();
        assertThat(ReviewRewrite.check(null, "原题", null)).isNull();
        assertThat(ReviewRewrite.check("不是对象", "原题", null)).isNull();
    }

    @Test
    void titleOver300CharactersGivesNull() {
        assertThat(ReviewRewrite.check(rewrite("字".repeat(301)), "原题", null)).isNull();
        assertThat(ReviewRewrite.check(rewrite("字".repeat(300)), "原题", null)).isEqualTo(new Rewrite("字".repeat(300), List.of()));
    }

    @Test
    void nonChoiceItemLosesOptions() {
        assertThat(ReviewRewrite.check(rewrite("新题干", "甲", "乙"), "老题干", null)).isEqualTo(new Rewrite("新题干", List.of()));
    }

    @Test
    void invalidOptionListsAreDroppedButTitleKept() {
        assertThat(ReviewRewrite.check(rewrite("新题干", "只有一个"), "老题干", CHOICES)).isEqualTo(new Rewrite("新题干", List.of()));
        assertThat(ReviewRewrite.check(rewrite("新题干", "甲", " 甲 "), "老题干", CHOICES)).isEqualTo(new Rewrite("新题干", List.of()));
        assertThat(ReviewRewrite.check(rewrite("新题干", "甲", "  "), "老题干", CHOICES)).isEqualTo(new Rewrite("新题干", List.of()));
        String[] many = new String[31];
        for (int i = 0; i < many.length; i++) {
            many[i] = "选项" + i;
        }
        assertThat(ReviewRewrite.check(rewrite("新题干", many), "老题干", CHOICES)).isEqualTo(new Rewrite("新题干", List.of()));
    }

    @Test
    void unchangedRewriteGivesNull() {
        assertThat(ReviewRewrite.check(rewrite(" 总体感受 "), "总体感受", CHOICES)).isNull();
        assertThat(ReviewRewrite.check(rewrite("总体感受", "非常好", "一般般"), "总体感受", CHOICES)).isNull();
        // 非选项题的选项被清掉后和原题相同。
        assertThat(ReviewRewrite.check(rewrite("总体感受", "甲", "乙"), "总体感受", null)).isNull();
    }

    @Test
    void sameTitleWithNewOptionsIsKept() {
        assertThat(ReviewRewrite.check(rewrite("总体感受", "很好", "一般", "较差"), "总体感受", CHOICES))
                .isEqualTo(new Rewrite("总体感受", List.of("很好", "一般", "较差")));
    }

    @Test
    void newTitleWithUnchangedOptionsLeavesOptionsEmpty() {
        assertThat(ReviewRewrite.check(rewrite("你对课程的总体感受", "非常好", "一般般"), "总体感受", CHOICES))
                .isEqualTo(new Rewrite("你对课程的总体感受", List.of()));
    }
}
