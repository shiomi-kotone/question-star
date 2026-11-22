package com.wenqu.core.compiler;

import com.wenqu.core.compiler.Diagnostic.Location;
import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** CHK-19：题目写法的规则层。可能误报，所以只提示，不拦截发布。语义问题交给模型层（AI-22）。 */
final class WordingRule implements CheckRule {

    private static final Pattern LEADING = Pattern.compile("难道|众所周知|显然|大家都认为|是不是应该|毫无疑问");
    private static final Pattern DOUBLE_NEGATIVE = Pattern.compile("不是不|不得不|并非不|没有不|不能不|未必不");
    private static final Pattern DOUBLE_BARRELED = Pattern.compile("(\\S{2,})(和|以及|并且|同时)(\\S{2,})");
    private static final Pattern NEGATIVE_OPTION = Pattern.compile("不满意|不同意|不喜欢|不符合|不愿意|不重要|反对|很差|较差|差");
    private static final Pattern POSITIVE_OPTION = Pattern.compile("满意|同意|喜欢|符合|愿意|重要|赞成|很好|较好|好");
    private static final Pattern RANGE = Pattern.compile("(\\d+)\\s*[-~～—–到至]\\s*(\\d+)");
    private static final Pattern TAGS = Pattern.compile("<[^>]+>");
    private static final Set<String> RATING_TYPES = Set.of("likert", "rating", "nps");

    private record Range(int low, int high) {
    }

    @Override
    public void check(CompileContext context) {
        for (Item item : context.items.values()) {
            if (!context.isAnswerable(item) || item.title() == null) {
                continue;
            }
            String title = TAGS.matcher(item.title()).replaceAll("");
            Location location = Location.of("item", item.id(), "title");
            checkTitle(context, item, title, location);
            checkOptions(context, item, location);
        }
    }

    private static void checkTitle(CompileContext context, Item item, String title, Location location) {
        Matcher leading = LEADING.matcher(title);
        if (leading.find()) {
            context.hint("CHK-19", "题干里的“" + leading.group() + "”带有诱导性，可能影响作答", location);
        }
        Matcher negative = DOUBLE_NEGATIVE.matcher(title);
        if (negative.find()) {
            context.hint("CHK-19", "题干里的“" + negative.group() + "”是双重否定，容易读错", location);
        }
        if (RATING_TYPES.contains(item.type()) && DOUBLE_BARRELED.matcher(title).find()) {
            context.hint("CHK-19", "这道评分题可能同时问了两件事，填写者无法分别回答", location);
        }
    }

    private static void checkOptions(CompileContext context, Item item, Location location) {
        if (!(item.props().get("choices") instanceof List<?> choices)) {
            return;
        }
        List<String> labels = new ArrayList<>();
        for (Object choice : choices) {
            if (choice instanceof Map<?, ?> map && map.get("label") instanceof String label) {
                labels.add(label);
            }
        }
        checkBalance(context, labels, location);
        checkRanges(context, labels, location);
    }

    private static void checkBalance(CompileContext context, List<String> labels, Location location) {
        int negative = 0;
        int positive = 0;
        for (String label : labels) {
            if (NEGATIVE_OPTION.matcher(label).find()) {
                negative++;
            } else if (POSITIVE_OPTION.matcher(label).find()) {
                positive++;
            }
        }
        if (labels.size() >= 3 && negative > 0 && positive > 0 && negative != positive) {
            context.hint("CHK-19", "选项不对称：正向 " + positive + " 档，负向 " + negative + " 档", location);
        }
    }

    private static void checkRanges(CompileContext context, List<String> labels, Location location) {
        List<Range> ranges = new ArrayList<>();
        for (String label : labels) {
            Matcher matcher = RANGE.matcher(label);
            if (matcher.find()) {
                ranges.add(new Range(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))));
            }
        }
        ranges.sort(Comparator.comparingInt(Range::low));
        for (int i = 1; i < ranges.size(); i++) {
            Range previous = ranges.get(i - 1);
            Range current = ranges.get(i);
            if (current.low() <= previous.high()) {
                context.hint("CHK-19", "选项的数值区间重叠：" + previous.high() + " 同时属于两个选项", location);
            } else if (current.low() > previous.high() + 1) {
                context.hint("CHK-19", "选项的数值区间有空档：" + previous.high() + " 和 " + current.low() + " 之间", location);
            }
        }
    }
}
