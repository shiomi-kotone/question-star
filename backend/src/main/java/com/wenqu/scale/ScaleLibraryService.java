package com.wenqu.scale;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.core.scale.ScaleCatalog;
import com.wenqu.core.scale.ScaleDefinition;
import com.wenqu.core.scale.ScaleScorer;
import com.wenqu.core.scale.ScaleScorer.ScoreResult;
import com.wenqu.core.scale.ScaleValidator;
import com.wenqu.core.scale.ScaleValidator.Issue;
import com.wenqu.scale.ScaleChildEntities.DimensionRow;
import com.wenqu.scale.ScaleChildEntities.ItemRow;
import com.wenqu.scale.ScaleChildEntities.ScoreRow;
import com.wenqu.scale.ScaleMappers.DimensionMapper;
import com.wenqu.scale.ScaleMappers.ItemMapper;
import com.wenqu.scale.ScaleMappers.ScaleMapper;
import com.wenqu.scale.ScaleMappers.ScoreMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ScaleLibraryService implements ScaleCatalog {

    private final JsonMapper json;
    private final ScaleMapper scales;
    private final DimensionMapper dimensions;
    private final ItemMapper items;
    private final ScoreMapper scores;
    private final ScaleValidator validator = new ScaleValidator();
    private final ScaleScorer scorer = new ScaleScorer();

    public ScaleLibraryService(JsonMapper json, ScaleMapper scales, DimensionMapper dimensions, ItemMapper items, ScoreMapper scores) {
        this.json = json;
        this.scales = scales;
        this.dimensions = dimensions;
        this.items = items;
        this.scores = scores;
    }

    /** 同一量表的同一版本重复导入时整体替换。 */
    @Transactional
    public ImportResult importScale(String source) {
        ScaleDefinition definition = parse(source);
        List<Issue> issues = validator.validate(definition);
        List<Issue> errors = issues.stream().filter(Issue::isError).toList();
        if (!errors.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "SCALE_INVALID", "量表数据没有通过校验", errors);
        }

        ScaleEntity entity = findVersion(definition.id(), definition.version());
        boolean created = entity == null;
        if (created) {
            entity = new ScaleEntity();
        }
        copy(definition, source, entity);
        if (created) {
            scales.insert(entity);
        } else {
            scales.updateById(entity);
            deleteChildren(entity.getId());
        }
        insertChildren(entity.getId(), definition);
        return new ImportResult(entity.getId(), definition.id(), definition.version(), issues);
    }

    public List<ScaleSummary> list() {
        return scales.selectList(Wrappers.<ScaleEntity>lambdaQuery().orderByAsc(ScaleEntity::getSlug)).stream()
                .map(row -> new ScaleSummary(row.getSlug(), row.getVersion(), row.getKind(), row.getNameZh(),
                        row.getAbbreviation(), row.getLicenseUsage(), Boolean.TRUE.equals(row.getDemo())))
                .toList();
    }

    /** 编译器用来核对原题（SCL-05）。 */
    @Override
    public Optional<ScaleDefinition> find(String id, String version) {
        ScaleEntity entity = findVersion(id, version);
        return entity == null ? Optional.empty() : Optional.of(parse(entity.getDefinition()));
    }

    public ScaleDefinition require(String slug) {
        return parse(latest(slug).getDefinition());
    }

    /** 量表详情。textHashes 随题目一起给前端，插入问卷时写进 origin，发布前用它核对原题有没有被改。 */
    public ScaleDetail detail(String slug) {
        ScaleEntity entity = latest(slug);
        ScaleDefinition definition = parse(entity.getDefinition());
        Map<String, String> hashes = new LinkedHashMap<>();
        definition.itemsOrEmpty().forEach(item -> hashes.put(item.id(), hash(item.text().getOrDefault("zh", item.text().get("en")))));
        return new ScaleDetail(json.readTree(entity.getDefinition()), hashes);
    }

    private ScaleEntity latest(String slug) {
        ScaleEntity entity = scales.selectOne(Wrappers.<ScaleEntity>lambdaQuery()
                .eq(ScaleEntity::getSlug, slug)
                .orderByDesc(ScaleEntity::getId)
                .last("limit 1"));
        if (entity == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "SCALE_NOT_FOUND", "找不到这份量表");
        }
        return entity;
    }

    public List<ScoreResult> score(String slug, Map<String, Integer> answers) {
        ScaleEntity entity = latest(slug);
        try {
            return scorer.score(parse(entity.getDefinition()), answers);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "SCALE_ANSWER_INVALID", e.getMessage());
        }
    }

    private ScaleDefinition parse(String source) {
        try {
            return json.readValue(source, ScaleDefinition.class);
        } catch (JacksonException e) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "SCALE_JSON_INVALID", "量表 JSON 无法解析");
        }
    }

    private ScaleEntity findVersion(String slug, String version) {
        return scales.selectOne(Wrappers.<ScaleEntity>lambdaQuery()
                .eq(ScaleEntity::getSlug, slug)
                .eq(ScaleEntity::getVersion, version));
    }

    private void copy(ScaleDefinition definition, String source, ScaleEntity entity) {
        entity.setSlug(definition.id());
        entity.setVersion(definition.version());
        entity.setKind(definition.kind());
        entity.setDemo(definition.isDemo());
        entity.setNameZh(definition.name().get("zh"));
        entity.setNameEn(definition.name().get("en"));
        entity.setAbbreviation(definition.abbreviation());
        entity.setLicenseCategory(definition.license().category());
        entity.setLicenseUsage(definition.license().usage());
        entity.setPublicRepoAllowed(definition.license().publicRepoAllowed());
        entity.setSensitivity(definition.audience().sensitivity());
        entity.setFeedbackAllowed(definition.audience().feedbackAllowed());
        entity.setTranscriptionStatus(definition.transcription() == null ? null : definition.transcription().status());
        entity.setDefinition(source);
    }

    private void deleteChildren(Long scaleId) {
        dimensions.delete(Wrappers.<DimensionRow>lambdaQuery().eq(DimensionRow::getScaleId, scaleId));
        items.delete(Wrappers.<ItemRow>lambdaQuery().eq(ItemRow::getScaleId, scaleId));
        scores.delete(Wrappers.<ScoreRow>lambdaQuery().eq(ScoreRow::getScaleId, scaleId));
    }

    private void insertChildren(Long scaleId, ScaleDefinition definition) {
        int order = 0;
        for (ScaleDefinition.Dimension dimension : definition.dimensionsOrEmpty()) {
            DimensionRow row = new DimensionRow();
            row.setScaleId(scaleId);
            row.setCode(dimension.id());
            row.setNameZh(dimension.name().get("zh"));
            row.setNameEn(dimension.name().get("en"));
            if (dimension.reliability() != null && dimension.reliability().alpha() != null) {
                row.setAlpha(BigDecimal.valueOf(dimension.reliability().alpha()));
            }
            row.setSortOrder(order++);
            dimensions.insert(row);
        }
        order = 0;
        for (ScaleDefinition.Item item : definition.itemsOrEmpty()) {
            ItemRow row = new ItemRow();
            row.setScaleId(scaleId);
            row.setDimensionCode(item.dimension());
            row.setCode(item.id());
            row.setTextZh(item.text().get("zh"));
            row.setTextEn(item.text().get("en"));
            row.setTextHash(hash(item.text().getOrDefault("zh", item.text().get("en"))));
            row.setReverseScored(item.isReverse());
            row.setResponseScale(item.responseScale());
            row.setSortOrder(order++);
            items.insert(row);
        }
        order = 0;
        for (ScaleDefinition.Score score : definition.scoresOrEmpty()) {
            ScoreRow row = new ScoreRow();
            row.setScaleId(scaleId);
            row.setCode(score.id());
            row.setLabelZh(score.label().get("zh"));
            row.setAggregate(score.aggregate());
            row.setMissingPolicy(score.missing().policy());
            row.setTransformType(score.transform() == null ? "none" : score.transform().type());
            row.setHasNorm(score.norm() != null);
            row.setSortOrder(order++);
            scores.insert(row);
        }
    }

    private static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JDK 缺少 SHA-256", e);
        }
    }

    public record ImportResult(Long id, String slug, String version, List<Issue> issues) {}

    public record ScaleSummary(String slug, String version, String kind, String name, String abbreviation, String usage, boolean demo) {}

    public record ScaleDetail(JsonNode definition, Map<String, String> textHashes) {}
}
