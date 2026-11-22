package com.wenqu.core.runtime;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 答卷质量等级（SEC-07）：把质量信号汇总成一个等级，并写明原因。
 *
 * <p>不用加权打分。各个信号（答题过快 SEC-03、同一选项连选 SEC-04、注意力题答错 SEC-05、反向题矛盾 SEC-06、
 * 同一设备重复 SEC-12）的权重没有公认的标准，凭感觉定的分数看起来精确，其实说不清。这里只数有几种独立的信号：
 * <pre>
 * 0 种   ok        正常
 * 1 种   doubtful  存疑：可能是偶然，看一眼原因再决定
 * 2 种及以上 poor  高度存疑：几个独立的迹象同时出现，很可能没有认真作答
 * </pre>
 * 和信号本身一样只是标记，答卷是否作废由研究者决定。
 */
public final class QualityGrade {

    public static final String OK = "ok";
    public static final String DOUBTFUL = "doubtful";
    public static final String POOR = "poor";

    private QualityGrade() {
    }

    /** signals 是信号的种类数（同一种只算一次），reasons 是每条信号的说明。 */
    public record Grade(String level, int signals, List<String> reasons) {}

    /** flags 是答卷里存的质量标记：{code, message} 的列表。 */
    public static Grade of(List<?> flags) {
        Set<String> codes = new LinkedHashSet<>();
        List<String> reasons = new ArrayList<>();
        for (Object flag : flags == null ? List.of() : flags) {
            if (flag instanceof Map<?, ?> map && map.get("code") != null) {
                codes.add(String.valueOf(map.get("code")));
                if (map.get("message") != null) {
                    reasons.add(String.valueOf(map.get("message")));
                }
            } else if (flag instanceof QualityChecker.Flag record) {
                codes.add(record.code());
                reasons.add(record.message());
            }
        }
        String level = codes.isEmpty() ? OK : codes.size() == 1 ? DOUBTFUL : POOR;
        return new Grade(level, codes.size(), reasons);
    }
}
