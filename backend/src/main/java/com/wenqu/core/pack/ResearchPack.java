package com.wenqu.core.pack;

import com.wenqu.core.survey.SurveyDefinition.Item;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 研究包（PKG-03、PKG-04）：知情同意、研究问题对照、随机分组和量表串成一条研究流程。
 *
 * <pre>
 * 起始内容  知情同意页（说明 + 同意题，不同意跳到专门的结束页）、一条待填写的研究问题、匿名、开启回执码
 * 能力      研究问题对照（RES-03），AI 草拟题比例检查（CHK-20）
 * 规则      PKG-04 第一道要回答的题应该是知情同意题；RES-01 还没有研究问题时提示
 * 页面      研究（研究问题和题目对照）
 * </pre>
 */
public final class ResearchPack implements ScenarioPack {

    public static final String KIND = "research";

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public String label() {
        return "研究问卷";
    }

    @Override
    public String summary() {
        return "带知情同意、研究问题对照和随机分组，回收后可以做组间比较。";
    }

    @Override
    public Set<String> features() {
        return Set.of(RESEARCH_QUESTIONS, PROVENANCE_GATE);
    }

    @Override
    public List<String> pages() {
        return List.of("research");
    }

    @Override
    public Map<String, Object> starter(String title) {
        Map<String, Object> consent = Starter.map(
                "id", "i_consent", "code", "知情同意", "type", "consent", "title", "我已阅读上述说明，并同意参与本研究", "required", true,
                "props", Starter.map("agreeLabel", "同意并开始", "declineLabel", "不同意"),
                "jumps", List.of(Starter.map("when", "{知情同意} = false", "to", Starter.map("kind", "ending", "id", "end_declined"))));
        return new Starter(title, KIND, Starter.map("displayMode", "page", "showProgress", true, "anonymity", "anonymous",
                "receipt", Starter.map("enabled", true, "allowWithdraw", true, "withdrawDays", 7)))
                .put("researchQuestions", List.of(Starter.map("id", "rq_1", "text", "（在这里写下你要回答的研究问题）")))
                .block("b_consent", "知情同意",
                        Starter.note("i_notice", "研究说明：请在这里写明研究目的、大约用时、数据怎样保存和使用、可以随时退出，以及联系人。"),
                        consent)
                .block("b_1", "第一页")
                .flow(Starter.flowBlock("b_consent"), Starter.flowBlock("b_1"), Starter.flowEnd("end_done"))
                .ending("end_done", "感谢参与", "你的回答已提交。")
                .ending("end_declined", "感谢你的关注", "你选择不参与，没有保存任何答案。")
                .build();
    }

    @Override
    public List<PackRule> rules() {
        return List.of(ResearchPack::consentFirst, ResearchPack::hasResearchQuestions, ResearchPack::pairCode);
    }

    /** PKG-04：研究伦理要求先征得同意，再收集任何回答。 */
    static void consentFirst(PackRule.Check check) {
        Optional<Item> first = check.itemsInFlowOrder().stream().filter(check::answerable).findFirst();
        if (first.isEmpty()) {
            return;
        }
        boolean hasConsent = check.itemsInFlowOrder().stream().anyMatch(item -> "consent".equals(item.type()));
        if (!hasConsent) {
            check.warning("PKG-04", "研究问卷还没有知情同意题。研究伦理要求先征得填写者同意，再收集回答", "survey", null, null);
        } else if (!"consent".equals(first.get().type())) {
            check.warning("PKG-04", "第一道要回答的题不是知情同意题。研究问卷应该先征得同意，再收集回答", "item", first.get().id(), null);
        }
    }

    /**
     * PKG-05：前后测配对码。配对码要用单行文本题、必答，一份问卷只放一道；否则配对时分不清用哪道题，或者没写的人配不上。
     * 两次测量的问卷各放一道，配对时选上即可，这里只检查单份问卷。
     */
    static void pairCode(PackRule.Check check) {
        List<Item> tagged = check.itemsInFlowOrder().stream().filter(item -> item.hasTag("pair-code")).toList();
        for (Item item : tagged) {
            if (!"short_text".equals(item.type())) {
                check.warning("PKG-05", "前后测配对码要用单行文本题，“" + label(item) + "”不是，配对时选不到它", "item", item.id(), null);
            } else if (!item.required()) {
                check.warning("PKG-05", "配对码“" + label(item) + "”不是必答，没写的人两次的答卷对不上", "item", item.id(), "required");
            }
        }
        if (tagged.size() > 1) {
            check.warning("PKG-05", "标了 " + tagged.size() + " 道前后测配对码，一份问卷放一道就够了", "item", tagged.get(1).id(), null);
        }
    }

    private static String label(Item item) {
        return item.title() == null || item.title().isBlank() ? item.code() : item.title();
    }

    /** RES-01：研究问卷从研究问题出发。没有研究问题时，研究问题对照（RES-03）也无从检查。 */
    static void hasResearchQuestions(PackRule.Check check) {
        if (check.survey().researchQuestions().isEmpty()) {
            check.warning("RES-01", "还没有写研究问题。研究问卷建议先在“研究”页写下要回答的问题，再挂靠题目", "survey", null, "researchQuestions");
        }
    }
}
