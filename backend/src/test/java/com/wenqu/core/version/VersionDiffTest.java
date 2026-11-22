package com.wenqu.core.version;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.version.VersionDiff.Change;
import com.wenqu.core.version.VersionDiff.Level;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 版本对比（MGT-10）：每类改动的分级按 docs/功能细化.md 第六节，提示文字按手写的期望核对。 */
class VersionDiffTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String BASE = """
            {
              "protocolVersion": "1.0",
              "meta": {"title": "课程反馈", "kind": "survey"},
              "settings": {"anonymity": "confidential", "themeId": "wenqu"},
              "variables": [{"name": "满意分", "type": "number", "expr": "{满意} * 2"}],
              "blocks": [
                {"id": "b1", "title": "基本信息", "items": [
                  {"id": "i_grade", "code": "年级", "type": "single_choice", "title": "你读几年级？", "required": true,
                   "props": {"choices": [{"value": "1", "label": "大一"}, {"value": "2", "label": "大二"}]}},
                  {"id": "i_note", "type": "note", "title": "下面是课程评价"},
                  {"id": "i_sat", "code": "满意", "type": "single_choice", "title": "你对这门课满意吗？", "required": true,
                   "props": {"choices": [{"value": "3", "label": "满意", "score": 3}, {"value": "2", "label": "一般", "score": 2}, {"value": "1", "label": "不满意", "score": 1}]}},
                  {"id": "i_days", "code": "天数", "type": "number", "title": "过去 7 天你学习了几天？", "props": {"min": 0, "max": 7}}
                ]},
                {"id": "b2", "title": "量表", "items": [
                  {"id": "s1", "code": "s1", "type": "likert", "title": "I feel energetic", "props": {"levels": 5},
                   "origin": {"type": "scale", "scaleId": "x", "scaleVersion": "1", "itemId": "e1", "textHash": "h"}},
                  {"id": "i_more", "code": "建议", "type": "multi_line_text", "title": "还有什么建议？"}
                ]},
                {"id": "b3", "title": "收尾", "items": [{"id": "i_end", "code": "推荐", "type": "nps", "title": "你会推荐这门课吗？"}]}
              ],
              "flow": [
                {"type": "block", "block": "b1"},
                {"type": "randomizer", "id": "g", "mode": "assign", "saveAs": "组", "balance": "even", "arms": [
                  {"value": "A", "label": "甲组", "flow": [{"type": "block", "block": "b2"}]},
                  {"value": "B", "label": "乙组", "flow": []}]},
                {"type": "block", "block": "b3"},
                {"type": "end", "ending": "end_ok"}
              ],
              "endings": [{"id": "end_ok", "title": "谢谢", "body": "已提交"}]
            }""";

    @SuppressWarnings("unchecked")
    private static Map<String, Object> base() {
        return JSON.readValue(BASE, LinkedHashMap.class);
    }

    private static List<Change> diff(Consumer<Map<String, Object>> edit) {
        Map<String, Object> after = base();
        edit.accept(after);
        return VersionDiff.compare(base(), after).changes();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> item(Map<String, Object> survey, String id) {
        for (Object block : (List<Object>) survey.get("blocks")) {
            for (Object item : (List<Object>) ((Map<String, Object>) block).get("items")) {
                if (id.equals(((Map<String, Object>) item).get("id"))) {
                    return (Map<String, Object>) item;
                }
            }
        }
        throw new IllegalArgumentException(id);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> choices(Map<String, Object> survey, String id) {
        return (List<Map<String, Object>>) ((Map<String, Object>) item(survey, id).get("props")).get("choices");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> survey, int block) {
        return (List<Map<String, Object>>) ((List<Map<String, Object>>) survey.get("blocks")).get(block).get("items");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> flow(Map<String, Object> survey) {
        return (List<Map<String, Object>>) survey.get("flow");
    }

    private static Change only(List<Change> changes) {
        assertThat(changes).hasSize(1);
        return changes.get(0);
    }

    @Test
    void identicalDefinitionsHaveNoChanges() {
        VersionDiff.Result result = VersionDiff.compare(base(), base());
        assertThat(result.changes()).isEmpty();
        assertThat(result.level()).isNull();
    }

    @Test
    void typoFixesAreSafeButNegationAndNumbersAreNot() {
        assertThat(VersionDiff.isTypoFix("你对这门课满意吗？", "你对这门课满意么？")).isTrue();
        // 只差一个字，但多了否定词
        assertThat(VersionDiff.isTypoFix("你对这门课满意吗？", "你对这门课不满意吗？")).isFalse();
        // 只差一两个字，但数字变了
        assertThat(VersionDiff.isTypoFix("过去 7 天你学习了几天？", "过去 30 天你学习了几天？")).isFalse();
        // 改了 3 个字，超过上限
        assertThat(VersionDiff.isTypoFix("你对这门课满意吗？", "你对这位老师满意吗？")).isFalse();
        // 短文本里改 1 个字也超过两成
        assertThat(VersionDiff.isTypoFix("一般", "一半")).isFalse();
        assertThat(VersionDiff.editDistance("kitten", "sitting")).isEqualTo(3);

        Change typo = only(diff(after -> item(after, "i_sat").put("title", "你对这门课满意么？")));
        assertThat(typo.level()).isEqualTo(Level.SAFE);
        assertThat(typo.summary()).isEqualTo("“你对这门课满意么？”的题干改了错字");

        Change negated = only(diff(after -> item(after, "i_sat").put("title", "你对这门课不满意吗？")));
        assertThat(negated.level()).isEqualTo(Level.ATTENTION);
        assertThat(negated.summary()).isEqualTo("“你对这门课不满意吗？”的题干改写了");
    }

    @Test
    void sameValueWithANewMeaningIsBreaking() {
        Change relabeled = only(diff(after -> choices(after, "i_sat").get(1).put("label", "比较满意")));
        assertThat(relabeled.level()).isEqualTo(Level.BREAKING);
        assertThat(relabeled.summary()).isEqualTo("“你对这门课满意吗？”的选项“一般”改成了“比较满意”（值都是 2）");
        assertThat(relabeled.reason()).isEqualTo("同一个值换了含义，旧答卷会被读成新的选项");
        assertThat(relabeled.details()).containsExactly(new VersionDiff.Detail("选项 2", "一般", "比较满意"));

        Change rescored = only(diff(after -> choices(after, "i_sat").get(0).put("score", 4)));
        assertThat(rescored.level()).isEqualTo(Level.BREAKING);
        assertThat(rescored.summary()).isEqualTo("“你对这门课满意吗？”的选项“满意”分值从 3 改成 4");
    }

    @Test
    void addingRemovingAndReorderingOptions() {
        Change added = only(diff(after -> choices(after, "i_grade").add(Map.of("value", "3", "label", "大三"))));
        assertThat(added.level()).isEqualTo(Level.ATTENTION);
        assertThat(added.summary()).isEqualTo("“你读几年级？”新增选项“大三”");

        Change removed = only(diff(after -> choices(after, "i_grade").remove(1)));
        assertThat(removed.level()).isEqualTo(Level.BREAKING);
        assertThat(removed.summary()).isEqualTo("“你读几年级？”删除了选项“大二”");

        Change reordered = only(diff(after -> java.util.Collections.reverse(choices(after, "i_sat"))));
        assertThat(reordered.level()).isEqualTo(Level.ATTENTION);
        assertThat(reordered.kind()).isEqualTo("moved");
        assertThat(reordered.details()).containsExactly(new VersionDiff.Detail("选项顺序", "3、2、1", "1、2、3"));
    }

    @Test
    void addingAndRemovingItems() {
        Change added = only(diff(after -> items(after, 2).add(Map.of("id", "i_new", "code", "专业", "type", "short_text", "title", "你的专业"))));
        assertThat(added.level()).isEqualTo(Level.ATTENTION);
        assertThat(added.summary()).isEqualTo("新增题目“你的专业”");
        assertThat(added.reason()).isEqualTo("旧版本的答卷这题为空");

        Change note = only(diff(after -> items(after, 2).add(Map.of("id", "i_tip", "type", "note", "title", "最后一页"))));
        assertThat(note.level()).isEqualTo(Level.SAFE);

        Change removed = only(diff(after -> items(after, 1).remove(1)));
        assertThat(removed.level()).isEqualTo(Level.BREAKING);
        assertThat(removed.summary()).isEqualTo("删除题目“还有什么建议？”");

        // 删掉说明文字是安全的；它后面的题相对顺序没变，不报“顺序变了”
        assertThat(only(diff(after -> items(after, 0).remove(1))).level()).isEqualTo(Level.SAFE);
    }

    @Test
    void typeCodeRequiredAndLogic() {
        List<Change> changes = diff(after -> {
            Map<String, Object> item = item(after, "i_grade");
            item.put("type", "dropdown");
            item.put("code", "grade");
            item.put("required", false);
            item(after, "i_days").put("visibleIf", "{年级} = \"2\"");
        });
        assertThat(changes).extracting(Change::summary).containsExactly(
                "“你读几年级？”的题型改了",
                "“你读几年级？”的变量名改了",
                "“你读几年级？”是否必答改了",
                "“过去 7 天你学习了几天？”的显示条件或跳转改了");
        assertThat(changes).extracting(Change::level).containsExactly(Level.BREAKING, Level.BREAKING, Level.ATTENTION, Level.BREAKING);
    }

    @Test
    void scaleItemsCannotBeEditedWithoutBreaking() {
        Change retitled = only(diff(after -> item(after, "s1").put("title", "I feel energetic.")));
        // 普通题这样算改错字，量表原题不行
        assertThat(retitled.level()).isEqualTo(Level.BREAKING);
        assertThat(retitled.summary()).isEqualTo("改动了量表原题“I feel energetic.”");
        assertThat(retitled.reason()).contains("SCL-06");

        @SuppressWarnings("unchecked")
        Change levels = only(diff(after -> ((Map<String, Object>) item(after, "s1").get("props")).put("levels", 7)));
        assertThat(levels.level()).isEqualTo(Level.BREAKING);
        assertThat(levels.summary()).isEqualTo("“I feel energetic”的等级数从 5 改成 7");
    }

    @Test
    @SuppressWarnings("unchecked")
    void experimentDesignAndFlowPosition() {
        // 权重变了：实验设计变了
        Change weights = only(diff(after -> ((List<Map<String, Object>>) flow(after).get(1).get("arms")).get(0).put("weight", 2)));
        assertThat(weights.level()).isEqualTo(Level.BREAKING);
        assertThat(weights.summary()).isEqualTo("随机分组“g”的设计改了");

        // 只改组名：值没变，安全
        Change renamed = only(diff(after -> ((List<Map<String, Object>>) flow(after).get(1).get("arms")).get(0).put("label", "实验组")));
        assertThat(renamed.level()).isEqualTo(Level.SAFE);

        // 量表题组从甲组挪到流程顶层：所有人都会走到
        List<Change> moved = diff(after -> {
            List<Map<String, Object>> arms = (List<Map<String, Object>>) flow(after).get(1).get("arms");
            arms.get(0).put("flow", List.of());
            flow(after).add(2, Map.of("type", "block", "block", "b2"));
        });
        Change position = only(moved);
        assertThat(position.level()).isEqualTo(Level.BREAKING);
        assertThat(position.summary()).isEqualTo("题组“量表”在流程里的位置变了");
        assertThat(position.details()).containsExactly(new VersionDiff.Detail("位置", "随机分组 g 的 A 组", "流程顶层"));

        Change branch = only(diff(after -> flow(after).set(2, Map.of("type", "branch", "id", "f1", "when", "{推荐} > 8",
                "then", List.of(), "else", List.of()))));
        // 用分支换掉了收尾题组：新增分支（破坏），收尾题组不在流程里了由编译器另报，这里不重复
        assertThat(branch.summary()).isEqualTo("新增分支“f1”");
    }

    @Test
    @SuppressWarnings("unchecked")
    void orderChangesFlagOnlyTheMovedOnes() {
        // b1 里把“天数”挪到最前：只有它被标为挪动
        List<Change> items = diff(after -> {
            List<Map<String, Object>> list = items(after, 0);
            Map<String, Object> days = list.remove(3);
            list.add(0, days);
        });
        assertThat(only(items).summary()).isEqualTo("“过去 7 天你学习了几天？”在题组里的顺序变了");
        assertThat(only(items).level()).isEqualTo(Level.ATTENTION);

        // 把收尾题组挪到第一个
        List<Change> blocks = diff(after -> {
            Map<String, Object> last = flow(after).remove(2);
            flow(after).add(0, last);
        });
        assertThat(only(blocks).summary()).isEqualTo("题组“收尾”的先后顺序变了");
    }

    @Test
    void settingsVariablesAndEndings() {
        List<Change> changes = diff(after -> {
            ((Map<String, Object>) after.get("settings")).put("anonymity", "anonymous");
            ((Map<String, Object>) after.get("settings")).put("themeId", "lake");
            Map<String, Object> variable = new LinkedHashMap<>(Map.of("name", "满意分", "type", "number", "expr", "{满意} * 3", "label", "满意度得分"));
            after.put("variables", new ArrayList<>(List.of(variable)));
            ((List<Map<String, Object>>) after.get("endings")).get(0).put("body", "你的回答已经提交");
        });
        assertThat(changes).extracting(Change::summary).containsExactly(
                "对填写者的承诺从“保密”改成“匿名”",
                "填写设置“themeId”改了",
                "计算变量“满意分”的算法改了",
                "计算变量“满意分”的显示名称改了",
                "结束页“谢谢”改了");
        assertThat(changes).extracting(Change::level).containsExactly(Level.BREAKING, Level.SAFE, Level.BREAKING, Level.SAFE, Level.SAFE);
    }

    @Test
    void resultLevelIsTheHighestAndCountsAddUp() {
        Map<String, Object> after = base();
        item(after, "i_sat").put("title", "你对这门课满意么？");
        choices(after, "i_grade").add(Map.of("value", "3", "label", "大三"));
        choices(after, "i_grade").get(0).put("label", "本科一年级");
        VersionDiff.Result result = VersionDiff.compare(base(), after);
        assertThat(result.level()).isEqualTo(Level.BREAKING);
        assertThat(result.count(Level.SAFE)).isEqualTo(1);
        assertThat(result.count(Level.ATTENTION)).isEqualTo(1);
        assertThat(result.count(Level.BREAKING)).isEqualTo(1);
    }
}
