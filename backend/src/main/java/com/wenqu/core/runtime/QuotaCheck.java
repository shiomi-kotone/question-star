package com.wenqu.core.runtime;

import com.wenqu.core.expr.Evaluator;
import com.wenqu.core.expr.ExprParser;
import com.wenqu.core.expr.ExprTree;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 配额（DST-10）：这次作答此刻落进了哪些配额，有没有被已经收满的配额拦下。
 *
 * <ul>
 *   <li>条件求值为 true 才算落进。只判断“能判断”的配额：调用方给出哪些变量已经定下来（开始作答时只有隐藏字段，
 *       翻页时是已经答了的题，提交时全部），用到没定下来的变量的配额这次跳过，否则 {@code not ({性别} = "女")}
 *       这类条件会在还没答性别时就成立。</li>
 *   <li>落进一个启用的、已满的、这次作答还没被放行过的配额：筛掉，报 id 最小的那个。</li>
 *   <li>落进没满的配额：放行并记下来。之后这个配额满了也不再拦这个人，和回收上限一样，
 *       已经在填的人不能白填，所以最终数量可能略超上限。</li>
 *   <li>停用的配额不拦人，但照常计数。</li>
 * </ul>
 *
 * 计数口径和回收上限相同：已提交和可疑的答卷，不含测试答卷，由调用方算好放进 {@link Quota#filled}。
 */
public final class QuotaCheck {

    private QuotaCheck() {}

    public record Quota(long id, String name, Map<String, Object> tree, int limit, boolean active, long filled) {
        public boolean full() {
            return filled >= limit;
        }
    }

    /**
     * @param matched    条件为真的配额，提交时写进配额成员
     * @param admitted   放行过的配额（包括以前放行的），作答中保存下来
     * @param screenedBy 拦下这次作答的配额，没拦时为 null
     */
    public record Decision(List<Long> matched, List<Long> admitted, Quota screenedBy) {
        public boolean screened() {
            return screenedBy != null;
        }
    }

    /** 提交时：所有变量都已定下来。 */
    public static Decision decide(List<Quota> quotas, Map<String, Object> scope, Collection<Long> alreadyAdmitted) {
        return decide(quotas, scope, alreadyAdmitted, name -> true);
    }

    /** @param settled 变量是否已经定下来；条件用到没定下来的变量时这个配额这次不判断 */
    public static Decision decide(List<Quota> quotas, Map<String, Object> scope, Collection<Long> alreadyAdmitted, Predicate<String> settled) {
        List<Long> matched = new ArrayList<>();
        Set<Long> admitted = new LinkedHashSet<>(alreadyAdmitted);
        Quota screenedBy = null;
        List<Quota> ordered = quotas.stream().sorted((a, b) -> Long.compare(a.id(), b.id())).toList();
        for (Quota quota : ordered) {
            if (!variables(quota.tree()).stream().allMatch(settled) || !matches(quota.tree(), scope)) {
                continue;
            }
            matched.add(quota.id());
            if (!quota.active() || admitted.contains(quota.id())) {
                continue;
            }
            if (quota.full()) {
                if (screenedBy == null) {
                    screenedBy = quota;
                }
            } else {
                admitted.add(quota.id());
            }
        }
        if (screenedBy != null) {
            // 被筛掉的人不占任何配额的名额。
            return new Decision(matched, List.copyOf(alreadyAdmitted), screenedBy);
        }
        return new Decision(matched, List.copyOf(admitted), null);
    }

    public static boolean matches(Map<String, Object> tree, Map<String, Object> scope) {
        try {
            return Evaluator.isTrue(Evaluator.evaluate(tree, scope));
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            // 保存时已经检查过函数名；旧数据里的坏条件按不落进处理，不拦人。
            return false;
        }
    }

    /** 解析条件文本，语法错误时抛 ExprSyntaxException。 */
    public static Map<String, Object> parse(String condition) {
        return ExprTree.toTree(ExprParser.parse(condition));
    }

    /** 条件里用到的变量名，按出现顺序去重。 */
    public static List<String> variables(Map<String, Object> tree) {
        Set<String> names = new LinkedHashSet<>();
        collect(tree, names);
        return List.copyOf(names);
    }

    private static void collect(Object node, Set<String> names) {
        if (node instanceof Map<?, ?> map) {
            if (map.get("var") instanceof String name) {
                names.add(name);
            }
            map.values().forEach(value -> collect(value, names));
        } else if (node instanceof List<?> list) {
            list.forEach(value -> collect(value, names));
        }
    }
}
