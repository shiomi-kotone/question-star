package com.wenqu.core.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 导出 SPSS 语法（RPT-02）。 */
class SpssSyntaxTest {

    @Test
    void writesVariablesLabelsAndValueLabels() {
        ResponseTable.Table table = new ResponseTable.Table(
                List.of(
                        new ResponseTable.Column("答卷编号", "系统生成的答卷编号", ""),
                        new ResponseTable.Column("提交时间", "提交的时间", ""),
                        new ResponseTable.Column("用时（秒）", "用时", ""),
                        new ResponseTable.Column("年级", "你的年级", "1=大一；2=大二"),
                        new ResponseTable.Column("用过", "用过 AI 吗", "true=用过；false=没用过"),
                        new ResponseTable.Column("评分", "打分", ""),
                        new ResponseTable.Column("by", "老师's 评价", "")),
                List.of(
                        Arrays.asList(1, LocalDateTime.of(2026, 11, 23, 9, 30), 125L, 1, "true", 3.5, "很好"),
                        Arrays.asList(2, null, 60L, 2, "false", 4.25, null)));
        SpssSyntax.Result result = SpssSyntax.write(table, "调查-答卷.csv", "我的调查");
        assertThat(result.syntax()).isEqualTo("""
                * Encoding: UTF-8.
                * 问渠导出：我的调查 .
                * 数据文件是同时导出的 调查-答卷．csv，把这个语法文件和数据文件放在同一个文件夹，或者把下面 /FILE 改成数据文件的完整路径 .
                SET UNICODE=ON.
                GET DATA
                  /TYPE=TXT
                  /FILE='调查-答卷.csv'
                  /ENCODING='UTF8'
                  /DELCASE=LINE
                  /DELIMITERS=","
                  /QUALIFIER='"'
                  /ARRANGEMENT=DELIMITED
                  /FIRSTCASE=2
                  /VARIABLES=
                    答卷编号 F8.0
                    提交时间 A19
                    用时_秒 F8.0
                    年级 F8.0
                    用过 A5
                    评分 F10.2
                    by_1 A6
                CACHE.
                EXECUTE.
                VARIABLE LABELS
                  答卷编号 '系统生成的答卷编号'
                  /提交时间 '提交的时间'
                  /用时_秒 '用时'
                  /年级 '你的年级'
                  /用过 '用过 AI 吗'
                  /评分 '打分'
                  /by_1 '老师''s 评价'
                .
                VALUE LABELS
                  年级 1 '大一' 2 '大二'
                  /用过 'true' '用过' 'false' '没用过'
                .
                EXECUTE.
                """);
        assertThat(result.names()).containsEntry("用时（秒）", "用时_秒").containsEntry("by", "by_1");
    }

    @Test
    void namesFollowSpssRules() {
        assertThat(SpssSyntax.name("用途.w")).isEqualTo("用途.w");
        assertThat(SpssSyntax.name("1年级")).isEqualTo("V1年级");
        assertThat(SpssSyntax.name("结尾.")).isEqualTo("结尾");
        assertThat(SpssSyntax.name("a b-c")).isEqualTo("a_b_c");
        assertThat(SpssSyntax.name("很".repeat(30)).getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isLessThanOrEqualTo(64);
        // 没有等号的一段属于前一个文字：选项文字本身可以带全角分号（外审第 20 条）。
        assertThat(SpssSyntax.values("1=大一；2=大二；还在读")).containsExactly(java.util.Map.entry("1", "大一"), java.util.Map.entry("2", "大二；还在读"));
        assertThat(SpssSyntax.values("开头没有等号；1=大一")).containsExactly(java.util.Map.entry("1", "大一"));
    }
}
