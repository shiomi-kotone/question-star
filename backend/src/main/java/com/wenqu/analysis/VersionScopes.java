package com.wenqu.analysis;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.version.VersionMerge;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 分析和导出用哪些版本的答卷（MGT-10）。
 *
 * <ul>
 *   <li>指定了版本：只用这个版本。</li>
 *   <li>没指定：以当前发布版本为准，加上和它之间没有破坏性改动的旧版本（{@link VersionMerge}）。
 *       统计按当前版本的定义做，旧答卷在新加的题上为空。</li>
 * </ul>
 * <p>对应功能：RSP-08 跨版本合并。
 */
@Service
public class VersionScopes {

    private final VersionMapper versions;
    private final JsonColumns json;

    public VersionScopes(VersionMapper versions, JsonColumns json) {
        this.versions = versions;
        this.json = json;
    }

    /** target 的定义决定统计口径；versionIds 是要取答卷的版本；numbers 把版本 id 换成版本号；decisions 说明每个版本为什么合并或不合并。 */
    public record Scope(VersionRow target, List<Long> versionIds, Map<Long, Integer> numbers, List<VersionMerge.Decision> decisions, boolean explicit) {
        public boolean merged() {
            return versionIds.size() > 1;
        }
    }

    public Scope resolve(SurveyRow survey, Long versionId) {
        if (versionId != null) {
            VersionRow version = versions.selectOne(Wrappers.<VersionRow>lambdaQuery()
                    .eq(VersionRow::getId, versionId)
                    .eq(VersionRow::getSurveyId, survey.getId())
                    .eq(VersionRow::getIsDraft, false));
            if (version == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "找不到这个发布版本");
            }
            VersionMerge.Decision only = new VersionMerge.Decision(version.getId(), version.getNumber(), true, true, null, List.of(), List.of(), 0);
            return new Scope(version, List.of(version.getId()), Map.of(version.getId(), version.getNumber()), List.of(only), true);
        }
        if (survey.getPublishedVersionId() == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_NOT_PUBLISHED", "问卷还没有发布，没有可分析的数据");
        }
        List<VersionRow> all = versions.selectList(Wrappers.<VersionRow>lambdaQuery()
                .select(VersionRow::getId, VersionRow::getNumber, VersionRow::getDefinition, VersionRow::getCompiled, VersionRow::getCheckReport, VersionRow::getSurveyId,
                        VersionRow::getIsDraft, VersionRow::getPublishedAt)
                .eq(VersionRow::getSurveyId, survey.getId())
                .eq(VersionRow::getIsDraft, false)
                .orderByDesc(VersionRow::getNumber));
        VersionRow target = all.stream().filter(row -> row.getId().equals(survey.getPublishedVersionId())).findFirst()
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "找不到当前发布版本"));
        List<VersionMerge.Decision> decisions = VersionMerge.decide(candidate(target), all.stream().map(this::candidate).toList());
        Map<Long, Integer> numbers = new HashMap<>();
        all.forEach(row -> numbers.put(row.getId(), row.getNumber()));
        List<Long> ids = decisions.stream().filter(VersionMerge.Decision::included).map(VersionMerge.Decision::id).toList();
        return new Scope(target, ids, Map.copyOf(numbers), decisions, false);
    }

    private VersionMerge.Candidate candidate(VersionRow row) {
        return new VersionMerge.Candidate(row.getId(), row.getNumber(), json.map(row.getDefinition()));
    }
}
