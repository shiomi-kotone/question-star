package com.wenqu.core.survey;

import com.wenqu.core.survey.SurveyDefinition.Arm;
import com.wenqu.core.survey.SurveyDefinition.Block;
import com.wenqu.core.survey.SurveyDefinition.EchoSettings;
import com.wenqu.core.survey.SurveyDefinition.Ending;
import com.wenqu.core.survey.SurveyDefinition.FlowBlock;
import com.wenqu.core.survey.SurveyDefinition.FlowBranch;
import com.wenqu.core.survey.SurveyDefinition.FlowEnd;
import com.wenqu.core.survey.SurveyDefinition.FlowNode;
import com.wenqu.core.survey.SurveyDefinition.FlowRandomizer;
import com.wenqu.core.survey.SurveyDefinition.FlowSet;
import com.wenqu.core.survey.SurveyDefinition.HiddenField;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyDefinition.Jump;
import com.wenqu.core.survey.SurveyDefinition.Meta;
import com.wenqu.core.survey.SurveyDefinition.Origin;
import com.wenqu.core.survey.SurveyDefinition.ResearchQuestion;
import com.wenqu.core.survey.SurveyDefinition.ResultSettings;
import com.wenqu.core.survey.SurveyDefinition.Settings;
import com.wenqu.core.survey.SurveyDefinition.Target;
import com.wenqu.core.survey.SurveyDefinition.Validation;
import com.wenqu.core.survey.SurveyDefinition.Variable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 把已经通过 JSON Schema 校验的通用结构转成记录类型。core 包不依赖 JSON 库，解析由外层完成。（对应功能：EXT-01 问卷协议） */
public final class SurveyReader {

    private static final int DEFAULT_ECHO_THRESHOLD = 30;

    private SurveyReader() {
    }

    public static SurveyDefinition read(Map<String, Object> tree) {
        Map<String, Object> meta = map(tree.get("meta"));
        Map<String, Object> settings = map(tree.get("settings"));
        return new SurveyDefinition(
                new Meta(string(meta, "title"), string(meta, "kind")),
                new Settings(string(settings, "anonymity"), !Boolean.FALSE.equals(settings.get("aiEnabled")), string(settings, "themeId"),
                        resultSettings(settings.get("result")), echoSettings(settings.get("echo"))),
                list(tree.get("hiddenFields"), SurveyReader::hiddenField),
                list(tree.get("variables"), v -> new Variable(string(v, "name"), string(v, "type"), string(v, "expr"), string(v, "label"))),
                list(tree.get("researchQuestions"), q -> new ResearchQuestion(string(q, "id"), string(q, "text"),
                        list(q.get("analyses"), a -> new SurveyDefinition.PlannedAnalysis(string(a, "type"), string(a, "row"), string(a, "column"),
                                string(a, "group"), string(a, "outcome"), strings(a.get("variables")), string(a, "method"))))),
                list(tree.get("blocks"), SurveyReader::block),
                flow(tree.get("flow")),
                list(tree.get("endings"), e -> new Ending(string(e, "id"), string(e, "title"), string(e, "redirectUrl"))));
    }

    private static ResultSettings resultSettings(Object raw) {
        if (!(raw instanceof Map<?, ?>)) {
            return null;
        }
        Map<String, Object> result = map(raw);
        List<String> variables = new ArrayList<>();
        if (result.get("variables") instanceof List<?> names) {
            names.forEach(name -> variables.add(String.valueOf(name)));
        }
        return new ResultSettings(List.copyOf(variables), !Boolean.FALSE.equals(result.get("scales")));
    }

    /** 默认门槛 30 份，和 Schema 一致；没开时返回 null。 */
    private static EchoSettings echoSettings(Object raw) {
        if (!(raw instanceof Map<?, ?>)) {
            return null;
        }
        Map<String, Object> echo = map(raw);
        if (!Boolean.TRUE.equals(echo.get("enabled"))) {
            return null;
        }
        List<String> items = new ArrayList<>();
        if (echo.get("items") instanceof List<?> codes) {
            codes.forEach(code -> items.add(String.valueOf(code)));
        }
        int threshold = echo.get("minResponses") instanceof Number number ? number.intValue() : DEFAULT_ECHO_THRESHOLD;
        return new EchoSettings(threshold, List.copyOf(items));
    }

    private static HiddenField hiddenField(Map<String, Object> field) {
        return new HiddenField(string(field, "name"), string(field, "source"), field.get("default"));
    }

    private static Block block(Map<String, Object> block) {
        Object pick = block.get("pickItems");
        return new Block(
                string(block, "id"),
                string(block, "title"),
                string(block, "visibleIf"),
                Boolean.TRUE.equals(block.get("shuffleItems")),
                pick instanceof Number number ? number.intValue() : null,
                list(block.get("items"), SurveyReader::item));
    }

    private static Item item(Map<String, Object> item) {
        Map<String, Object> origin = map(item.get("origin"));
        return new Item(
                string(item, "id"),
                string(item, "code"),
                string(item, "type"),
                string(item, "title"),
                string(item, "description"),
                Boolean.TRUE.equals(item.get("required")),
                string(item, "visibleIf"),
                string(item, "enableIf"),
                string(item, "requiredIf"),
                list(item.get("validations"), v -> new Validation(string(v, "expr"), string(v, "message"))),
                list(item.get("jumps"), SurveyReader::jump),
                map(item.get("props")),
                strings(item.get("tags")),
                strings(item.get("rq")),
                new Origin(origin.isEmpty() ? "self" : string(origin, "type"), string(origin, "draftHash"), string(origin, "scaleId"),
                        string(origin, "scaleVersion"), string(origin, "itemId"), string(origin, "textHash"), string(origin, "part"),
                        string(origin, "promptId")));
    }

    private static Jump jump(Map<String, Object> jump) {
        Map<String, Object> to = map(jump.get("to"));
        return new Jump(string(jump, "when"), new Target(string(to, "kind"), string(to, "id")));
    }

    private static List<FlowNode> flow(Object nodes) {
        return list(nodes, SurveyReader::flowNode);
    }

    private static FlowNode flowNode(Map<String, Object> node) {
        String type = string(node, "type");
        return switch (type) {
            case "block" -> new FlowBlock(string(node, "block"));
            case "branch" -> new FlowBranch(string(node, "id"), string(node, "when"), flow(node.get("then")),
                    node.containsKey("else") ? flow(node.get("else")) : null);
            case "randomizer" -> new FlowRandomizer(string(node, "id"), string(node, "mode"), string(node, "saveAs"),
                    node.containsKey("balance") ? string(node, "balance") : "even", list(node.get("arms"), SurveyReader::arm));
            case "set" -> new FlowSet(string(node, "id"), string(node, "name"), string(node, "value"));
            case "end" -> new FlowEnd(string(node, "ending"));
            default -> throw new IllegalArgumentException("未知的流程节点：" + type);
        };
    }

    private static Arm arm(Map<String, Object> arm) {
        return new Arm(string(arm, "value"), string(arm, "label"),
                arm.get("weight") instanceof Number number ? number.doubleValue() : null, flow(arm.get("flow")));
    }

    private static String string(Map<String, Object> source, String key) {
        return source.get(key) instanceof String text ? text : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().filter(String.class::isInstance).map(String.class::cast).toList();
    }

    private static <T> List<T> list(Object value, Function<Map<String, Object>, T> convert) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(element -> convert.apply(map(element))).toList();
    }
}
