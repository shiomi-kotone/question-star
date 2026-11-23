package com.wenqu.core.purge;

import java.util.ArrayList;
import java.util.List;

/**
 * 彻底删除（MGT-16）的规则：确认方式、删除前后给研究者看的清单、填写者凭回执码查到的说明。
 *
 * <p>只能删回收站里的问卷，要输入问卷标题确认。删掉问卷本身、全部版本、答卷、投放和动态；从它存的模板是清理过的副本，保留；
 * 留一条删除记录（标题、时间、数量），证明删过。领过回执码的填写者之后查询，会得到“已彻底删除”的明确答复，而不是“找不到”。
 */
public final class PurgePolicy {

    private PurgePolicy() {
    }

    /**
     * responses 是非测试答卷总数，等于 valid + invalid + withdrawn + unfinished；tests 是测试答卷，另算。
     * valid 是 submitted 和 flagged；unfinished 是 in_progress 和 abandoned。
     */
    public record Counts(int versions, int responses, int valid, int invalid, int withdrawn, int unfinished, int tests, int receipts,
                         int distributions, int events, int templates, int aiCalls, int invitees, int quotas) {

        /** 旧的删除记录没有名单和配额（DST-10～12 之前）。 */
        public Counts(int versions, int responses, int valid, int invalid, int withdrawn, int unfinished, int tests, int receipts,
                      int distributions, int events, int templates, int aiCalls) {
            this(versions, responses, valid, invalid, withdrawn, unfinished, tests, receipts, distributions, events, templates, aiCalls, 0, 0);
        }
    }

    /** 去掉首尾空白后和标题完全一致才算确认。 */
    public static boolean confirmed(String title, String typed) {
        return title != null && typed != null && !typed.isBlank() && typed.strip().equals(title.strip());
    }

    /** 会删掉什么。 */
    public static List<String> deleted(Counts counts) {
        List<String> lines = new ArrayList<>();
        lines.add(counts.versions() > 0 ? "问卷、草稿和 " + counts.versions() + " 个发布版本" : "问卷和草稿");
        if (counts.responses() == 0 && counts.tests() == 0) {
            lines.add("没有答卷");
        }
        if (counts.responses() > 0) {
            List<String> parts = new ArrayList<>();
            part(parts, "有效", counts.valid());
            part(parts, "无效", counts.invalid());
            part(parts, "已撤回", counts.withdrawn());
            part(parts, "未完成", counts.unfinished());
            lines.add("答卷 " + counts.responses() + " 份（" + String.join("、", parts) + "）");
        }
        if (counts.tests() > 0) {
            lines.add("测试答卷 " + counts.tests() + " 份");
        }
        if (counts.distributions() > 0) {
            lines.add(counts.distributions() + " 个投放链接，链接随之失效");
        }
        if (counts.invitees() > 0) {
            lines.add("名单 " + counts.invitees() + " 人，包括联系方式和个人链接");
        }
        if (counts.quotas() > 0) {
            lines.add(counts.quotas() + " 个配额");
        }
        if (counts.events() > 0) {
            lines.add(counts.events() + " 条动态");
        }
        return lines;
    }

    private static void part(List<String> parts, String label, int count) {
        if (count > 0) {
            parts.add(label + " " + count);
        }
    }

    /** 会留下什么。删除记录总会留下。 */
    public static List<String> kept(Counts counts) {
        List<String> lines = new ArrayList<>();
        if (counts.templates() > 0) {
            lines.add("从这份问卷存的 " + counts.templates() + " 个模板：模板是清理过的副本，会保留");
        }
        if (counts.aiCalls() > 0) {
            lines.add(counts.aiCalls() + " 条 AI 调用用量记录：只有用量、不含内容，会和问卷断开");
        }
        lines.add("一条删除记录：标题、删除时间和上面的数量，在回收站的“删除记录”里，用来证明删过");
        return lines;
    }

    /** 删除前要知道的事。 */
    public static List<String> notes(Counts counts) {
        List<String> lines = new ArrayList<>();
        if (counts.receipts() > 0) {
            lines.add(counts.receipts() + " 位填写者领了回执码。之后用回执码查询，会看到问卷已被彻底删除、答卷一起删除了");
        }
        if (counts.valid() > 0) {
            lines.add("已经导出的答卷文件不在系统里，需要你自己删除");
        }
        lines.add("删除后无法恢复");
        return lines;
    }

    /** 填写者凭回执码查询时看到的话。date 是删除日期，如 2026-11-22。 */
    public static String participantNotice(String title, String date) {
        return "问卷“" + title + "”已于 " + date + " 被研究者彻底删除，你的答卷也一起删除了，系统里不再保存它的内容。";
    }
}
