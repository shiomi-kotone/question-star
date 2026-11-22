package com.wenqu.core.pack;

import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.List;

/**
 * 场景包的检查规则（PKG-01）。编译器在通用规则之后调用，通过 {@link Check} 读问卷、报告诊断，
 * 拿不到编译器的内部结构，所以包和编译器互不依赖实现细节。
 */
@FunctionalInterface
public interface PackRule {

    void check(Check check);

    interface Check {
        SurveyDefinition survey();

        /** 按流程顺序（深度优先，分支和随机分组的各条路线都展开）排列的题，每道题只出现一次。 */
        List<Item> itemsInFlowOrder();

        /** 可作答的题（不含说明文字）。 */
        boolean answerable(Item item);

        ScaleCatalog scales();

        /** location 的写法和编译器一致：kind 是 survey、item、block、ending、rq、flow，field 可以为 null。 */
        void warning(String code, String message, String kind, String id, String field);

        void error(String code, String message, String kind, String id, String field);
    }
}
