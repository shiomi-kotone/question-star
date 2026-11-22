package com.wenqu.core.pack;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 场景包（PKG-01、EXT-04）：在通用问卷引擎上派生一类应用。一个包提供四样东西：
 *
 * <pre>
 * 起始内容  新建问卷时的默认定义（题组、结束页、设置、研究问题……）
 * 能力      通用规则按能力决定是否生效，比如“研究问题对照”只对声明了 RESEARCH_QUESTIONS 的包检查
 * 规则      包自己的检查规则（PackRule），编译时和通用规则一起跑，诊断格式相同
 * 页面      包专属的问卷页面，前端按它决定导航里显示哪些标签
 * </pre>
 *
 * 新增一个场景只要实现这个接口并在 {@link ScenarioPacks} 注册，编辑器、编译器、填写端、统计的主流程都不用改（NFR-01）。
 */
public interface ScenarioPack {

    /** 研究问题对照（RES-01～03）。 */
    String RESEARCH_QUESTIONS = "research-questions";
    /** AI 草拟题比例过高时警告（CHK-20）。 */
    String PROVENANCE_GATE = "provenance-gate";
    /** 按得分向填写者显示结果页（PKG-13）。 */
    String RESULT_FEEDBACK = "result-feedback";

    /** 写在问卷 meta.kind 里的编号，小写字母开头，只含小写字母、数字和连字符。 */
    String kind();

    String label();

    /** 新建问卷时选项下面的一句话。 */
    String summary();

    Set<String> features();

    /** 新建问卷的默认定义，必须能通过协议校验。 */
    Map<String, Object> starter(String title);

    default List<PackRule> rules() {
        return List.of();
    }

    /** 包专属的问卷页面编号，比如 research（研究问题页）。 */
    default List<String> pages() {
        return List.of();
    }

    default boolean has(String feature) {
        return features().contains(feature);
    }
}
