package com.wenqu.analysis;

import java.util.stream.Collectors;
import java.util.HashMap;
import java.util.HashSet;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.stats.ComparisonVariables;
import com.wenqu.core.stats.Correlation;
import com.wenqu.core.stats.GroupComparison;
import com.wenqu.core.stats.Robustness;
import com.wenqu.core.repro.ReproducibleChecks;
import com.wenqu.core.version.VersionMerge;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyMappers.DistributionMapper;
import com.wenqu.core.scale.ScaleUsageAnalyzer;
import com.wenqu.core.scale.ScaleCatalog;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.stats.SurveyStatistics;
import com.wenqu.core.survey.SurveyDefinition;
import com.wenqu.core.survey.SurveyDefinition.Item;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 统计层接口：ANA-02、04、05、06、07、08、19。只读答卷，不改数据。 */
@Service
public class AnalysisService {

    private static final Set<String> SINGLE_VALUE_TYPES = Set.of("single_choice", "dropdown", "yes_no", "consent", "likert", "rating", "nps");
    private static final String DISTRIBUTION = "distribution";
    private static final String SPEEDING = "SEC-03";
    private static final int MAX_ROBUSTNESS_CROSSTABS = 10;
    private static final int MAX_COMPARISONS = 10;

    private final ResponseMapper responses;
    private final VersionMapper versions;
    private final DistributionMapper distributions;
    private final SurveyAccess access;
    private final JsonColumns json;
    private final ScaleCatalog scales;
    private final VersionScopes scopes;
    private final ScaleUsageAnalyzer usage = new ScaleUsageAnalyzer();
    private final SurveyStatistics statistics = new SurveyStatistics(CompileOptions.defaults().types());
    private final Robustness robustness = new Robustness(statistics);

    public AnalysisService(ResponseMapper responses, VersionMapper versions, DistributionMapper distributions, SurveyAccess access, JsonColumns json,
            ScaleCatalog scales, VersionScopes scopes) {
        this.scopes = scopes;
        this.distributions = distributions;
        this.scales = scales;
        this.responses = responses;
        this.versions = versions;
        this.access = access;
        this.json = json;
    }

    public Summary summary(Long surveyId, Long versionId, String filter, boolean excludeFlagged) {
        Dataset data = dataset(surveyId, versionId, filter, excludeFlagged);
        return new Summary(data.rows().size(), data.version().getId(), data.version().getNumber(), statistics.summarize(data.survey(), data.rows()),
                scopeVersions(data, excludeFlagged));
    }

    /**
     * 可复现包（RPT-10）的材料：和分析页同一批答卷（同一版本范围、筛选、是否排除可疑），同一套统计。
     * 包里的期望值就是页面上的结果，所以脚本对得上，页面上的数字就能复现。
     */
    public PackageData packageData(Long surveyId, Long versionId, String filter, boolean excludeFlagged, List<CrosstabRequest> crosstabs,
            List<CompareRequest> comparisons, CorrelationSelection correlation) {
        Dataset data = dataset(surveyId, versionId, filter, excludeFlagged);
        SurveyDefinition survey = data.survey();
        List<Map<String, Object>> rows = data.rows();
        Map<String, Object> compiled = json.map(data.version().getCompiled());
        if (crosstabs.size() > MAX_ROBUSTNESS_CROSSTABS) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "CROSSTAB_INVALID", "一次最多 " + MAX_ROBUSTNESS_CROSSTABS + " 张交叉表");
        }
        List<Map<String, Object>> tables = new ArrayList<>();
        for (CrosstabRequest request : crosstabs) {
            requireCategorical(survey, compiled, request.row());
            requireCategorical(survey, compiled, request.column());
            tables.add(statistics.crosstab(survey, request.row(), request.column(), rows));
        }
        requireComparisonCount(comparisons);
        List<ReproducibleChecks.CompareInput> compared = new ArrayList<>();
        for (CompareRequest request : comparisons) {
            GroupComparison.Spec spec = spec(survey, data.version(), request);
            compared.add(new ReproducibleChecks.CompareInput(spec, GroupComparison.run(spec, rows)));
        }
        ReproducibleChecks.CorrelationInput correlated = null;
        if (correlation != null) {
            Correlation.Spec spec = correlationSpec(survey, data.version(), correlation);
            correlated = new ReproducibleChecks.CorrelationInput(spec, Correlation.run(spec, rows));
        }
        return new PackageData(data.scope(), survey, data.collected().stream().map(Collected::row).toList(), rows, statistics.summarize(survey, rows),
                tables, compared, correlated);
    }

    /** responses 和 rows 一一对应：前者是数据库里的答卷，后者是统计用的“变量名 → 值”。 */
    public record PackageData(VersionScopes.Scope scope, SurveyDefinition survey, List<ResponseRow> responses, List<Map<String, Object>> rows,
                              List<Map<String, Object>> summaries, List<Map<String, Object>> crosstabs, List<ReproducibleChecks.CompareInput> comparisons,
                              ReproducibleChecks.CorrelationInput correlation) {}

    /** 这次统计包含哪些版本（MGT-10）。合并的版本给出这次统计里的答卷数，没合并的给出它收到的答卷数和原因。 */
    private List<ScopeVersion> scopeVersions(Dataset data, boolean excludeFlagged) {
        Map<Long, Long> counted = data.collected().stream().collect(Collectors.groupingBy(collected -> collected.row().getVersionId(), Collectors.counting()));
        List<String> states = excludeFlagged ? List.of("submitted") : List.of("submitted", "flagged");
        List<ScopeVersion> list = new ArrayList<>();
        for (VersionMerge.Decision decision : data.scope().decisions()) {
            long count = decision.included() ? counted.getOrDefault(decision.id(), 0L) : responses.selectCount(Wrappers.<ResponseRow>lambdaQuery()
                    .eq(ResponseRow::getVersionId, decision.id())
                    .eq(ResponseRow::getIsTest, false)
                    .in(ResponseRow::getState, states));
            list.add(new ScopeVersion(decision.number(), decision.target(), decision.included(), decision.level() == null ? null : decision.level().wire(),
                    count, decision.breaking(), decision.attention()));
        }
        return list;
    }

    public Map<String, Object> crosstab(Long surveyId, String row, String column, Long versionId, String filter, boolean excludeFlagged) {
        return crosstab(scope(surveyId, versionId), row, column, filter, excludeFlagged);
    }

    private Map<String, Object> crosstab(VersionScopes.Scope scope, String row, String column, String filter, boolean excludeFlagged) {
        VersionRow version = scope.target();
        SurveyDefinition survey = SurveyReader.read(json.map(version.getDefinition()));
        Map<String, Object> compiled = json.map(version.getCompiled());
        requireCategorical(survey, compiled, row);
        requireCategorical(survey, compiled, column);
        return statistics.crosstab(survey, row, column, collect(scope, compiled, filter, excludeFlagged));
    }

    /** ANA-06、ANA-08：组间比较可选的分组变量和数值结果。 */
    public Map<String, Object> compareVariables(Long surveyId, Long versionId) {
        access.active(surveyId);
        VersionRow version = version(surveyId, versionId);
        SurveyDefinition survey = SurveyReader.read(json.map(version.getDefinition()));
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("groups", ComparisonVariables.groups(survey).stream().map(variable -> variable(variable, "code")).toList());
        tree.put("outcomes", ComparisonVariables.outcomes(survey, usedScales(version)).stream().map(variable -> variable(variable, "id")).toList());
        return tree;
    }

    private static Map<String, Object> variable(ComparisonVariables.Variable variable, String key) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put(key, variable.code());
        tree.put("label", variable.label());
        tree.put("kind", variable.kind());
        return tree;
    }

    /** ANA-06、ANA-08：按分组变量比较数值结果的均值。两组 Welch t 检验，三组及以上 Welch 方差分析。 */
    public Map<String, Object> compare(Long surveyId, String group, String outcome, Long versionId, String filter, boolean excludeFlagged) {
        VersionScopes.Scope scope = scope(surveyId, versionId);
        VersionRow version = scope.target();
        SurveyDefinition survey = SurveyReader.read(json.map(version.getDefinition()));
        GroupComparison.Spec spec = spec(survey, version, new CompareRequest(group, outcome));
        return GroupComparison.run(spec, collect(scope, json.map(version.getCompiled()), filter, excludeFlagged));
    }

    /** ANA-13：几个数值结果两两之间的相关。范围和其他分析相同（合并可比的版本）。 */
    public Map<String, Object> correlation(Long surveyId, List<String> variables, String method, Long versionId, String filter, boolean excludeFlagged) {
        Dataset data = dataset(surveyId, versionId, filter, excludeFlagged);
        try {
            return Correlation.run(data.survey(), usedScales(data.version()), variables == null ? List.of() : variables, method, data.rows());
        } catch (Correlation.InvalidRequest e) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "CORRELATION_INVALID", e.getMessage());
        }
    }

    /** 相关分析的变量和方法，变量不合法时 422（结论体检、解读证据用）。 */
    private Correlation.Spec correlationSpec(SurveyDefinition survey, VersionRow version, CorrelationSelection selection) {
        try {
            return Correlation.prepare(survey, usedScales(version), selection.variables() == null ? List.of() : selection.variables(), selection.method());
        } catch (Correlation.InvalidRequest e) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "CORRELATION_INVALID", e.getMessage());
        }
    }

    private GroupComparison.Spec spec(SurveyDefinition survey, VersionRow version, CompareRequest request) {
        try {
            return ComparisonVariables.spec(survey, usedScales(version), request.group(), request.outcome());
        } catch (ComparisonVariables.InvalidVariable e) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "COMPARE_INVALID", e.getMessage());
        }
    }

    /** 这个版本用到的量表（按发布时的检查报告），找不到定义的跳过。 */
    @SuppressWarnings("unchecked")
    private List<ScaleDefinition> usedScales(VersionRow version) {
        Map<String, Object> report = json.map(version.getCheckReport());
        List<ScaleDefinition> used = new ArrayList<>();
        for (Map<String, Object> use : (List<Map<String, Object>>) report.getOrDefault("scales", List.of())) {
            scales.find(String.valueOf(use.get("scaleId")), String.valueOf(use.get("version"))).ifPresent(used::add);
        }
        return used;
    }

    /** SCL-04、SCL-10：问卷用到的每份量表的得分和事后体检。 */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> scales(Long surveyId, Long versionId, String filter, boolean excludeFlagged) {
        Dataset data = dataset(surveyId, versionId, filter, excludeFlagged);
        Map<String, Object> report = json.map(data.version().getCheckReport());
        List<Map<String, Object>> results = new ArrayList<>();
        for (Map<String, Object> use : (List<Map<String, Object>>) report.getOrDefault("scales", List.of())) {
            String scaleId = String.valueOf(use.get("scaleId"));
            String version = String.valueOf(use.get("version"));
            scales.find(scaleId, version).ifPresent(scale -> results.add(
                    usage.analyze(data.survey(), scale, String.valueOf(use.get("status")), (List<String>) use.get("issues"), data.rows())));
        }
        return results;
    }

    /** 解读层的输入（AI-16）：只有统计结果，不含任何一份答卷。 */
    @SuppressWarnings("unchecked")
    public Evidence evidence(Long surveyId, Long versionId, List<CrosstabRequest> crosstabs, List<CompareRequest> comparisons, CorrelationSelection correlation,
            String filter, boolean excludeFlagged) {
        // 和分析页同一个范围（MGT-10）：模型看到的数字和页面上的一致。
        Dataset data = dataset(surveyId, versionId, filter, excludeFlagged);
        Map<String, Map<String, Object>> items = new LinkedHashMap<>();
        for (Map<String, Object> result : statistics.summarize(data.survey(), data.rows())) {
            boolean hasNumbers = result.containsKey("options") || result.containsKey("numeric") || result.containsKey("rows");
            if (!hasNumbers) {
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>(result);
            entry.put("n", result.get("answered"));
            items.put(String.valueOf(result.get("id")), entry);
            for (Map<String, Object> row : (List<Map<String, Object>>) result.getOrDefault("rows", List.of())) {
                Map<String, Object> rowEntry = new LinkedHashMap<>(row);
                rowEntry.put("n", row.get("answered"));
                rowEntry.put("question", result.get("title"));
                items.put(String.valueOf(row.get("id")), rowEntry);
            }
        }
        Map<String, Object> compiled = json.map(data.version().getCompiled());
        Map<String, Map<String, Object>> nodes = (Map<String, Map<String, Object>>) compiled.get("nodes");
        Set<String> groups = nodes.values().stream()
                .filter(node -> "randomizer".equals(node.get("kind")) && "assign".equals(node.get("mode")) && node.get("saveAs") != null)
                .map(node -> String.valueOf(node.get("saveAs")))
                .collect(Collectors.toSet());
        Set<String> randomized = new HashSet<>();
        for (CrosstabRequest request : crosstabs) {
            Map<String, Object> table = crosstab(data.scope(), request.row(), request.column(), filter, excludeFlagged);
            String id = String.valueOf(table.get("id"));
            items.put(id, table);
            if (groups.contains(request.row()) || groups.contains(request.column())) {
                randomized.add(id);
            }
        }
        requireComparisonCount(comparisons);
        for (CompareRequest request : comparisons) {
            GroupComparison.Spec spec = spec(data.survey(), data.version(), request);
            items.put(spec.id(), GroupComparison.run(spec, data.rows()));
            if (spec.randomized()) {
                randomized.add(spec.id());
            }
        }
        // 相关分析（ANA-13）每一对一条证据；相关从来不是随机分组的比较，不进 randomized，不允许因果措辞。
        if (correlation != null) {
            Map<String, Object> result = Correlation.run(correlationSpec(data.survey(), data.version(), correlation), data.rows());
            for (Map<String, Object> entry : Correlation.evidence(result)) {
                items.put(String.valueOf(entry.get("id")), entry);
            }
        }
        List<Map<String, Object>> questions = (List<Map<String, Object>>) json.map(data.version().getDefinition()).getOrDefault("researchQuestions", List.of());
        return new Evidence(data.rows().size(), items, randomized, questions);
    }

    public record CrosstabRequest(String row, String column) {}

    public record CompareRequest(String group, String outcome) {}

    /** method 为 auto、pearson 或 spearman，缺省 auto。 */
    public record CorrelationSelection(List<String> variables, String method) {}

    public record Evidence(int n, Map<String, Map<String, Object>> items, Set<String> randomized, List<Map<String, Object>> researchQuestions) {}

    /**
     * 前后测配对（PKG-05）用的一次测量：范围和分析页的默认相同（当前发布版本，合并可比的旧版本），不套筛选。
     * responseIds 和 rows 一一对应，rows 是“变量名 → 值”。
     */
    public record Wave(String title, SurveyDefinition survey, List<ScaleDefinition> scales, int versionNumber, List<Long> responseIds,
                       List<Map<String, Object>> rows) {}

    public Wave wave(Long surveyId, boolean excludeFlagged) {
        Dataset data = dataset(surveyId, null, null, excludeFlagged);
        return new Wave(access.active(surveyId).getTitle(), data.survey(), usedScales(data.version()), data.version().getNumber(),
                data.collected().stream().map(collected -> collected.row().getId()).toList(), data.rows());
    }

    /** scope 决定取哪些版本的答卷，统计按目标版本的定义做。 */
    private record Dataset(VersionScopes.Scope scope, SurveyDefinition survey, List<Collected> collected) {
        VersionRow version() {
            return scope.target();
        }

        List<Map<String, Object>> rows() {
            return collected.stream().map(Collected::values).toList();
        }
    }

    private Dataset dataset(Long surveyId, Long versionId, String filter, boolean excludeFlagged) {
        VersionScopes.Scope scope = scope(surveyId, versionId);
        Map<String, Object> compiled = json.map(scope.target().getCompiled());
        return new Dataset(scope, SurveyReader.read(json.map(scope.target().getDefinition())), collectRows(scope, compiled, filter, excludeFlagged));
    }

    private VersionScopes.Scope scope(Long surveyId, Long versionId) {
        return scopes.resolve(access.active(surveyId), versionId);
    }

    private VersionRow version(Long surveyId, Long versionId) {
        Long id = versionId != null ? versionId : publishedVersion(surveyId);
        VersionRow version = versions.selectOne(Wrappers.<VersionRow>lambdaQuery()
                .eq(VersionRow::getId, id)
                .eq(VersionRow::getSurveyId, surveyId)
                .eq(VersionRow::getIsDraft, false));
        if (version == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "找不到这个发布版本");
        }
        return version;
    }

    private Long publishedVersion(Long surveyId) {
        SurveyRow survey = access.active(surveyId);
        if (survey.getPublishedVersionId() == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "SURVEY_NOT_PUBLISHED", "问卷还没有发布，没有可分析的数据");
        }
        return survey.getPublishedVersionId();
    }

    /** 给统计用的每份答卷：题目答案、计算变量、隐藏字段合并成一个“变量名 → 值”。 */
    private List<Map<String, Object>> collect(VersionScopes.Scope scope, Map<String, Object> compiled, String filterText, boolean excludeFlagged) {
        return collectRows(scope, compiled, filterText, excludeFlagged).stream().map(Collected::values).toList();
    }

    private record Collected(ResponseRow row, Map<String, Object> values, Map<String, Object> hidden) {}

    /** 合并的旧版本答卷也用目标版本的编译产物筛选：它们和目标版本之间没有破坏性改动，变量名和取值含义相同。 */
    private List<Collected> collectRows(VersionScopes.Scope scope, Map<String, Object> compiled, String filterText, boolean excludeFlagged) {
        ResponseFilter filter = ResponseFilter.parse(filterText);
        List<String> states = excludeFlagged ? List.of("submitted") : List.of("submitted", "flagged");
        List<ResponseRow> rows = responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                .in(ResponseRow::getVersionId, scope.versionIds())
                .eq(ResponseRow::getIsTest, false)
                .in(ResponseRow::getState, states)
                .orderByAsc(ResponseRow::getId));
        List<Collected> merged = new ArrayList<>();
        for (ResponseRow row : rows) {
            Map<String, Object> answers = json.map(row.getAnswers());
            Map<String, Object> computed = json.map(row.getComputed());
            Map<String, Object> hidden = json.map(row.getHiddenFields());
            if (filter.matches(compiled, answers, computed, hidden)) {
                Map<String, Object> values = new LinkedHashMap<>(answers);
                values.putAll(computed);
                values.putAll(hidden);
                merged.add(new Collected(row, values, hidden));
            }
        }
        return merged;
    }

    /**
     * 结论体检（ANA-19）。基线固定是当前版本、套用筛选后的全部有效答卷（含可疑答卷），
     * 和分析页是否勾了“排除可疑”无关，否则“排除可疑答卷”这个条件就没有对照。
     *
     * @param channel null 不分渠道，"distribution" 按投放链接，其他值是声明过的隐藏字段名
     */
    public Map<String, Object> robustness(Long surveyId, Long versionId, String filter, List<CrosstabRequest> crosstabs, List<CompareRequest> comparisons,
            CorrelationSelection correlation, String channel) {
        VersionScopes.Scope scope = scope(surveyId, versionId);
        VersionRow version = scope.target();
        SurveyDefinition survey = SurveyReader.read(json.map(version.getDefinition()));
        Map<String, Object> compiled = json.map(version.getCompiled());
        if (crosstabs.size() > MAX_ROBUSTNESS_CROSSTABS) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "CROSSTAB_INVALID", "一次最多体检 " + MAX_ROBUSTNESS_CROSSTABS + " 张交叉表");
        }
        for (CrosstabRequest request : crosstabs) {
            requireCategorical(survey, compiled, request.row());
            requireCategorical(survey, compiled, request.column());
        }
        requireComparisonCount(comparisons);
        List<GroupComparison.Spec> specs = comparisons.stream().map(request -> spec(survey, version, request)).toList();
        List<Correlation.Spec> correlations = correlation == null ? List.of() : List.of(correlationSpec(survey, version, correlation));
        String channelName = channelName(survey, channel);
        Map<Long, String> links = DISTRIBUTION.equals(channel) ? distributionNames(surveyId) : Map.of();
        List<Robustness.Answer> answers = new ArrayList<>();
        for (Collected collected : collectRows(scope, compiled, filter, false)) {
            ResponseRow row = collected.row();
            boolean speeding = json.list(row.getQualityFlags()).stream()
                    .anyMatch(flag -> flag instanceof Map<?, ?> map && SPEEDING.equals(map.get("code")));
            String value = channel == null ? null
                    : DISTRIBUTION.equals(channel) ? links.get(row.getDistributionId())
                    : channelValue(collected.hidden().get(channel));
            answers.add(new Robustness.Answer(collected.values(), "flagged".equals(row.getState()), speeding, value));
        }
        List<Robustness.Pair> pairs = crosstabs.stream().map(request -> new Robustness.Pair(request.row(), request.column())).toList();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("versionId", version.getId());
        report.put("versionNumber", version.getNumber());
        report.put("versionNumbers", scope.versionIds().stream().map(id -> scope.numbers().get(id)).sorted().toList());
        report.put("channel", channel);
        report.putAll(robustness.check(survey, answers, pairs, specs, correlations, channelName));
        return report;
    }

    private static void requireComparisonCount(List<CompareRequest> comparisons) {
        if (comparisons.size() > MAX_COMPARISONS) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "COMPARE_INVALID", "一次最多 " + MAX_COMPARISONS + " 个组间比较");
        }
    }

    /** 体检可选的渠道：投放链接和问卷声明的隐藏字段。 */
    public List<Map<String, Object>> robustnessChannels(Long surveyId, Long versionId) {
        access.active(surveyId);
        SurveyDefinition survey = SurveyReader.read(json.map(version(surveyId, versionId).getDefinition()));
        List<Map<String, Object>> channels = new ArrayList<>();
        channels.add(Map.of("value", DISTRIBUTION, "label", "投放链接"));
        for (SurveyDefinition.HiddenField field : survey.hiddenFields()) {
            channels.add(Map.of("value", field.name(), "label", "隐藏字段：" + field.name()));
        }
        return channels;
    }

    private static String channelName(SurveyDefinition survey, String channel) {
        if (channel == null) {
            return null;
        }
        if (DISTRIBUTION.equals(channel)) {
            return "投放链接";
        }
        boolean declared = survey.hiddenFields().stream().anyMatch(field -> channel.equals(field.name()));
        if (!declared) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "CHANNEL_INVALID", "“" + channel + "”不是投放链接，也不是这份问卷声明的隐藏字段");
        }
        return channel;
    }

    private Map<Long, String> distributionNames(Long surveyId) {
        Map<Long, String> names = new HashMap<>();
        for (DistributionRow row : distributions.selectList(Wrappers.<DistributionRow>lambdaQuery().eq(DistributionRow::getSurveyId, surveyId))) {
            names.put(row.getId(), row.getName());
        }
        return names;
    }

    /** 隐藏字段的值作渠道名，空值算没有渠道信息。 */
    private static String channelValue(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return String.valueOf(value);
    }

    @SuppressWarnings("unchecked")
    private static void requireCategorical(SurveyDefinition survey, Map<String, Object> compiled, String code) {
        for (SurveyDefinition.Block block : survey.blocks()) {
            for (Item item : block.items()) {
                if (code.equals(item.code())) {
                    if (!SINGLE_VALUE_TYPES.contains(item.type())) {
                        throw notCategorical(code);
                    }
                    return;
                }
            }
        }
        Map<String, Map<String, Object>> symbols = (Map<String, Map<String, Object>>) compiled.get("symbols");
        Map<String, Map<String, Object>> nodes = (Map<String, Map<String, Object>>) compiled.get("nodes");
        Map<String, Object> symbol = symbols.get(code);
        boolean hidden = symbol != null && "hidden".equals(symbol.get("kind"));
        boolean group = nodes.values().stream().anyMatch(node -> "randomizer".equals(node.get("kind")) && code.equals(node.get("saveAs")));
        if (!hidden && !group) {
            throw notCategorical(code);
        }
    }

    private static BusinessException notCategorical(String code) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "CROSSTAB_INVALID", "“" + code + "”不是单值分类变量，不能做交叉分析");
    }

    /** versions：这次统计包含和没包含的版本（MGT-10）。 */
    public record Summary(int n, Long versionId, int versionNumber, List<Map<String, Object>> results, List<ScopeVersion> versions) {}

    /** level 是相对目标版本的最高改动级别；breaking 是没合并的原因，attention 是合并后要注意的改动。 */
    public record ScopeVersion(int number, boolean target, boolean included, String level, long responses, List<String> breaking, List<String> attention) {}
}
