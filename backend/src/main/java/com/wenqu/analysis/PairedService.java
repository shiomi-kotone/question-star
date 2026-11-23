package com.wenqu.analysis;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.CurrentUser;
import com.wenqu.core.pairing.WavePairing;
import com.wenqu.core.stats.ComparisonVariables;
import com.wenqu.core.stats.PairedComparison;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 前后测追踪（PKG-05）：把这份问卷和同一个人名下的另一份问卷当作两次测量，用匿名配对码（{@link WavePairing}）对上同一个人，
 * 再对两边都有的数值结果做配对比较（{@link PairedComparison}）。不保存选择，和相关分析一样每次按请求算。
 *
 * <p>范围：两份问卷各自的默认范围（当前发布版本，合并可比的旧版本），可以排除可疑答卷，不套筛选。
 * 配对码只用来配对，不进统计结果以外的地方，也不会发给模型。
 */
@Service
public class PairedService {

    public static final int MAX_OUTCOMES = 12;
    /** 列出没配上的码时最多列这么多个。 */
    public static final int MAX_LISTED = 50;

    private final AnalysisService analysis;
    private final SurveyAccess access;
    private final SurveyMapper surveys;
    private final CurrentUser user;

    public PairedService(AnalysisService analysis, SurveyAccess access, SurveyMapper surveys, CurrentUser user) {
        this.analysis = analysis;
        this.access = access;
        this.surveys = surveys;
        this.user = user;
    }

    public record Partner(Long id, String title, String state) {}

    /** tagged 表示题目标了配对码（pair-code）。 */
    public record CodeItem(String code, String title, boolean tagged) {}

    public record Variables(List<CodeItem> codeItems, List<CodeItem> partnerCodeItems, List<ComparisonVariables.Variable> outcomes) {}

    /** role 是这份问卷的角色：post（默认，这份是后测）或 pre。 */
    public record PairedRequest(Long partnerId, String role, String code, String partnerCode, List<String> outcomes, boolean acceptNear,
                                boolean excludeFlagged) {}

    /** 可以作另一次测量的问卷：同一个人名下、不在回收站、已发布，不含这份。 */
    public List<Partner> partners(Long surveyId) {
        access.active(surveyId);
        return surveys.selectList(Wrappers.<SurveyRow>lambdaQuery()
                        .eq(SurveyRow::getOwnerId, user.id())
                        .isNull(SurveyRow::getDeletedAt)
                        .isNotNull(SurveyRow::getPublishedVersionId)
                        .ne(SurveyRow::getId, surveyId)
                        .orderByDesc(SurveyRow::getUpdatedAt))
                .stream().map(row -> new Partner(row.getId(), row.getTitle(), row.getState())).toList();
    }

    /** 两边可选的配对码题，以及两边都有的数值结果（编号相同；名称取这份问卷的）。 */
    public Variables variables(Long surveyId, Long partnerId) {
        requirePartner(surveyId, partnerId);
        AnalysisService.Wave self = analysis.wave(surveyId, false);
        AnalysisService.Wave partner = analysis.wave(partnerId, false);
        return new Variables(codeItems(self.survey()), codeItems(partner.survey()), commonOutcomes(self, partner));
    }

    public Map<String, Object> run(Long surveyId, PairedRequest request) {
        requirePartner(surveyId, request.partnerId());
        boolean selfIsPost = !"pre".equals(request.role());
        AnalysisService.Wave self = analysis.wave(surveyId, request.excludeFlagged());
        AnalysisService.Wave partner = analysis.wave(request.partnerId(), request.excludeFlagged());
        requireCodeItem(self.survey(), request.code(), "这份问卷");
        requireCodeItem(partner.survey(), request.partnerCode(), "另一份问卷");
        List<ComparisonVariables.Variable> common = commonOutcomes(self, partner);
        List<String> chosen = request.outcomes() == null ? List.of() : request.outcomes().stream().distinct().toList();
        if (chosen.isEmpty() || chosen.size() > MAX_OUTCOMES) {
            throw invalid("要比较 1～" + MAX_OUTCOMES + " 个数值结果");
        }
        List<ComparisonVariables.Variable> outcomes = new ArrayList<>();
        for (String id : chosen) {
            outcomes.add(common.stream().filter(variable -> variable.code().equals(id)).findFirst()
                    .orElseThrow(() -> invalid("“" + id + "”不是两份问卷都有的数值结果")));
        }

        AnalysisService.Wave pre = selfIsPost ? partner : self;
        AnalysisService.Wave post = selfIsPost ? self : partner;
        String preCode = selfIsPost ? request.partnerCode() : request.code();
        String postCode = selfIsPost ? request.code() : request.partnerCode();
        WavePairing.Result matching = WavePairing.match(entries(pre, preCode), entries(post, postCode), request.acceptNear());

        Map<Long, Map<String, Object>> preRows = byResponse(pre);
        Map<Long, Map<String, Object>> postRows = byResponse(post);
        List<PairedComparison.Outcome> inputs = new ArrayList<>();
        for (ComparisonVariables.Variable outcome : outcomes) {
            Function<Map<String, Object>, Double> readPre = reader(pre, outcome.code());
            Function<Map<String, Object>, Double> readPost = reader(post, outcome.code());
            List<double[]> pairs = new ArrayList<>();
            for (WavePairing.Pair pair : matching.pairs()) {
                Double before = readPre.apply(preRows.get(pair.preId()));
                Double after = readPost.apply(postRows.get(pair.postId()));
                if (before != null && after != null) {
                    pairs.add(new double[] {before, after});
                }
            }
            inputs.add(new PairedComparison.Outcome(outcome.code(), outcome.label(), pairs));
        }

        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("pre", wave(pre, selfIsPost ? request.partnerId() : surveyId));
        tree.put("post", wave(post, selfIsPost ? surveyId : request.partnerId()));
        tree.put("acceptNear", request.acceptNear());
        tree.put("excludeFlagged", request.excludeFlagged());
        tree.put("matching", matching(matching));
        tree.put("outcomes", PairedComparison.run(inputs));
        return tree;
    }

    private void requirePartner(Long surveyId, Long partnerId) {
        access.active(surveyId);
        if (partnerId == null || partnerId.equals(surveyId)) {
            throw invalid("请选另一份问卷作为另一次测量");
        }
        access.active(partnerId);
    }

    /** 单行文本题都可以作配对码，标了 pair-code 的排在前面。 */
    private static List<CodeItem> codeItems(SurveyDefinition survey) {
        List<CodeItem> tagged = new ArrayList<>();
        List<CodeItem> others = new ArrayList<>();
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if ("short_text".equals(item.type()) && item.code() != null) {
                    boolean isTagged = item.hasTag(WavePairing.TAG);
                    (isTagged ? tagged : others).add(new CodeItem(item.code(), item.title() == null || item.title().isBlank() ? item.code() : item.title(), isTagged));
                }
            }
        }
        tagged.addAll(others);
        return tagged;
    }

    private static void requireCodeItem(SurveyDefinition survey, String code, String which) {
        if (code == null || codeItems(survey).stream().noneMatch(item -> item.code().equals(code))) {
            throw invalid(which + "里没有“" + code + "”这道单行文本题，不能作配对码");
        }
    }

    private static List<ComparisonVariables.Variable> commonOutcomes(AnalysisService.Wave self, AnalysisService.Wave partner) {
        Map<String, ComparisonVariables.Variable> theirs = new HashMap<>();
        ComparisonVariables.outcomes(partner.survey(), partner.scales()).forEach(variable -> theirs.put(variable.code(), variable));
        return ComparisonVariables.outcomes(self.survey(), self.scales()).stream()
                .filter(variable -> theirs.containsKey(variable.code()) && theirs.get(variable.code()).kind().equals(variable.kind()))
                .toList();
    }

    /** 每次测量用自己那份问卷的定义取值：两份问卷的题目编号可以不同，变量名相同即可。 */
    private static Function<Map<String, Object>, Double> reader(AnalysisService.Wave wave, String id) {
        ComparisonVariables.Variable variable = ComparisonVariables.outcomes(wave.survey(), wave.scales()).stream()
                .filter(entry -> entry.code().equals(id)).findFirst().orElseThrow();
        return ComparisonVariables.outcomeReader(wave.survey(), wave.scales(), variable);
    }

    private static List<WavePairing.Entry> entries(AnalysisService.Wave wave, String code) {
        List<WavePairing.Entry> entries = new ArrayList<>();
        for (int i = 0; i < wave.rows().size(); i++) {
            Object value = wave.rows().get(i).get(code);
            entries.add(new WavePairing.Entry(wave.responseIds().get(i), value instanceof String text ? text : null));
        }
        return entries;
    }

    private static Map<Long, Map<String, Object>> byResponse(AnalysisService.Wave wave) {
        Map<Long, Map<String, Object>> rows = new HashMap<>();
        for (int i = 0; i < wave.rows().size(); i++) {
            rows.put(wave.responseIds().get(i), wave.rows().get(i));
        }
        return rows;
    }

    private static Map<String, Object> wave(AnalysisService.Wave wave, Long surveyId) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("surveyId", surveyId);
        tree.put("title", wave.title());
        tree.put("versionNumber", wave.versionNumber());
        tree.put("responses", wave.rows().size());
        return tree;
    }

    private static Map<String, Object> matching(WavePairing.Result result) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("pairs", result.pairs().size());
        tree.put("exact", result.exact());
        tree.put("nearAccepted", result.nearAccepted());
        tree.put("nearCandidates", result.nearCandidates().stream().map(pair -> Map.of("pre", pair.preCode(), "post", pair.postCode())).toList());
        tree.put("unmatchedPre", result.unmatchedPre().size());
        tree.put("unmatchedPost", result.unmatchedPost().size());
        tree.put("unmatchedPreCodes", result.unmatchedPre().stream().limit(MAX_LISTED).toList());
        tree.put("unmatchedPostCodes", result.unmatchedPost().stream().limit(MAX_LISTED).toList());
        tree.put("duplicatePre", result.duplicatePre());
        tree.put("duplicatePost", result.duplicatePost());
        tree.put("invalidPre", result.invalidPre());
        tree.put("invalidPost", result.invalidPost());
        return tree;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PAIRED_INVALID", message);
    }
}
