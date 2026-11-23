package com.wenqu.core.importing;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.importing.RosterImport.Result;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** DST-11 导入名单。 */
class RosterImportTest {

    @Test
    void tabSeparatedFromSpreadsheet() {
        Result result = RosterImport.parseText("学号\t邮箱\t班级\n2024001\ta@example.com\t一班\n\n2024002\t\t二班\r\n2024003\tc@example.com\t\n");
        assertThat(result.ok()).isTrue();
        assertThat(result.labelHeader()).isEqualTo("学号");
        assertThat(result.contactHeader()).isEqualTo("邮箱");
        assertThat(result.attributes()).containsExactly("班级");
        assertThat(result.rows()).hasSize(3);
        assertThat(result.rows().get(0).contact()).isEqualTo("a@example.com");
        assertThat(result.rows().get(0).attributes()).isEqualTo(Map.of("班级", "一班"));
        // 空行跳过，行号按原文。
        assertThat(result.rows().get(1).line()).isEqualTo(4);
        assertThat(result.rows().get(1).contact()).isNull();
        assertThat(result.rows().get(2).attributes()).isEmpty();
    }

    @Test
    void commaSeparatedWithQuotesAndChineseComma() {
        Result result = RosterImport.parseText("姓名，手机，备注\n张三,13800000000,\"喜欢\"\"问渠\"\"，也喜欢 SPSS\"\n李四，，");
        assertThat(result.ok()).isTrue();
        assertThat(result.contactHeader()).isEqualTo("手机");
        // 引号里的中文逗号原样保留，引号外的中文逗号是分隔符。
        assertThat(result.rows().get(0).attributes()).isEqualTo(Map.of("备注", "喜欢\"问渠\"，也喜欢 SPSS"));
        assertThat(result.rows().get(1).label()).isEqualTo("李四");
    }

    @Test
    void problemsAreListedByLine() {
        Result result = RosterImport.parseText("姓名\t班级\t班级\n张三\t一班\n\t二班\n张三\t三班\n");
        assertThat(result.ok()).isFalse();
        assertThat(result.problems()).extracting(RosterImport.Problem::line).containsExactly(1, 3, 4);
        assertThat(result.problems().get(0).message()).contains("出现了两次");
        assertThat(result.problems().get(1).message()).contains("不能空着");
        assertThat(result.problems().get(2).message()).contains("和第 2 行重复");
    }

    @Test
    void headerOnlyEmptyAndTooMany() {
        assertThat(RosterImport.parseText("").problems().get(0).message()).contains("没有内容");
        assertThat(RosterImport.parseText("姓名\n").problems().get(0).message()).contains("只有表头");
        StringBuilder many = new StringBuilder("姓名\n");
        for (int i = 0; i <= RosterImport.MAX_ROWS; i++) {
            many.append("人").append(i).append('\n');
        }
        assertThat(RosterImport.parseText(many.toString()).problems().get(0).message()).contains("最多导入 2000 人");
    }
}
