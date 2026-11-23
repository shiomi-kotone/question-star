package com.wenqu.coding;

import com.wenqu.analysis.VersionScopes;
import com.wenqu.common.BusinessException;
import com.wenqu.common.CurrentUser;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.coding.CodeFrequency;
import com.wenqu.core.coding.CodingAgreement;
import com.wenqu.core.coding.CodingSuggestions;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 开放题编码（RSP-07）。研究者为每道开放题建编码表、给回答打编码；AI 建议（AI-15）单独存，研究者复核后才算数，
 * 两边都看过的回答上算一致性（{@link CodingAgreement}）。不用 AI 时手动编码照常可用。
 *
 * <p>回答范围：这份问卷所有版本里有效（submitted、flagged）、非测试的答卷，这道题有文字的。撤回的答卷答案已清空，自然不在里面。
 * AI 访谈题（AI-11）把首轮回答和追问的回答连起来作为一条文字。前后测配对码（PKG-05，标签 pair-code）不是开放题，不参与编码，也不会发给模型。
 */
@Service
public class CodingService {

    public static final Set<String> CODABLE = Set.of("short_text", "multi_line_text", "ai.interview");
    private static final int MAX_PAGE = 50;

    private final JdbcTemplate jdbc;
    private final SurveyAccess access;
    private final VersionScopes scopes;
    private final JsonColumns json;
    private final CurrentUser user;

    public CodingService(JdbcTemplate jdbc, SurveyAccess access, VersionScopes scopes, JsonColumns json, CurrentUser user) {
        this.jdbc = jdbc;
        this.access = access;
        this.scopes = scopes;
        this.json = json;
        this.user = user;
    }

    /** codes 是研究者编码的频数（只数已复核的回答），uncoded 是复核过但没归入任何编码的条数。 */
    public record CodableItem(String code, String title, String type, int answered, int reviewed, List<CodeFrequency.Count> codes, int uncoded) {}

    public record Text(long responseId, String text) {}

    public record Code(long id, String label, String description, String source, int human, int ai) {}

    public record Answer(long responseId, String text, List<Long> human, List<Long> ai, boolean reviewed, boolean aiCoded) {}

    public record View(String code, String title, int total, int reviewed, int aiCoded, List<Code> codebook, List<Answer> answers, int page, int size,
                       CodingAgreement.Result agreement) {}

    /** 当前版本里可以编码的题，以及各有多少条文字回答。 */
    public List<CodableItem> items(Long surveyId) {
        List<CodableItem> items = new ArrayList<>();
        for (Map<String, Object> item : codableItems(surveyId)) {
            String code = String.valueOf(item.get("code"));
            List<Text> texts = texts(surveyId, code);
            Set<Long> reviewed = states(surveyId, code, "reviewed_at");
            Map<Long, Set<Long>> human = codings(surveyId, code, "human");
            List<Set<Long>> decisions = texts.stream().filter(text -> reviewed.contains(text.responseId()))
                    .map(text -> human.getOrDefault(text.responseId(), Set.of())).toList();
            List<CodeFrequency.Code> codebook = codebook(surveyId, code).stream().map(entry -> new CodeFrequency.Code(entry.id(), entry.label())).toList();
            CodeFrequency.Result frequency = CodeFrequency.of(codebook, decisions);
            items.add(new CodableItem(code, String.valueOf(item.get("title")), String.valueOf(item.get("type")), texts.size(), frequency.reviewed(),
                    frequency.codes(), frequency.uncoded()));
        }
        return items;
    }

    public String title(Long surveyId, String itemCode) {
        return String.valueOf(codableItem(surveyId, itemCode).get("title"));
    }

    public View view(Long surveyId, String itemCode, int page, int size) {
        Map<String, Object> item = codableItem(surveyId, itemCode);
        List<Text> texts = texts(surveyId, itemCode);
        List<Code> codebook = codebook(surveyId, itemCode);
        Map<Long, Set<Long>> human = codings(surveyId, itemCode, "human");
        Map<Long, Set<Long>> ai = codings(surveyId, itemCode, "ai");
        Set<Long> reviewed = states(surveyId, itemCode, "reviewed_at");
        Set<Long> aiCoded = states(surveyId, itemCode, "ai_coded_at");

        List<CodingAgreement.Decision> decisions = new ArrayList<>();
        for (Text text : texts) {
            if (reviewed.contains(text.responseId()) && aiCoded.contains(text.responseId())) {
                decisions.add(new CodingAgreement.Decision(ai.getOrDefault(text.responseId(), Set.of()), human.getOrDefault(text.responseId(), Set.of())));
            }
        }
        CodingAgreement.Result agreement = CodingAgreement.compute(codebook.stream().map(Code::id).toList(), decisions);

        int clampedSize = Math.max(1, Math.min(size, MAX_PAGE));
        int from = Math.max(0, (page - 1) * clampedSize);
        List<Answer> answers = new ArrayList<>();
        for (Text text : texts.subList(Math.min(from, texts.size()), Math.min(from + clampedSize, texts.size()))) {
            answers.add(new Answer(text.responseId(), text.text(), List.copyOf(human.getOrDefault(text.responseId(), Set.of())),
                    List.copyOf(ai.getOrDefault(text.responseId(), Set.of())), reviewed.contains(text.responseId()), aiCoded.contains(text.responseId())));
        }
        int reviewedCount = (int) texts.stream().filter(text -> reviewed.contains(text.responseId())).count();
        int aiCount = (int) texts.stream().filter(text -> aiCoded.contains(text.responseId())).count();
        return new View(itemCode, String.valueOf(item.get("title")), texts.size(), reviewedCount, aiCount, codebook, answers, page, clampedSize, agreement);
    }

    @Transactional
    public Code addCode(Long surveyId, String itemCode, String label, String description, String source) {
        codableItem(surveyId, itemCode);
        String clean = label(label);
        boolean exists = codebook(surveyId, itemCode).stream().anyMatch(code -> code.label().toLowerCase(Locale.ROOT).equals(clean.toLowerCase(Locale.ROOT)));
        if (exists) {
            throw new BusinessException(HttpStatus.CONFLICT, "CODING_CODE_EXISTS", "已经有“" + clean + "”这个编码");
        }
        jdbc.update("INSERT INTO text_code (survey_id, item_code, label, description, source) VALUES (?, ?, ?, ?, ?)",
                surveyId, itemCode, clean, description == null || description.isBlank() ? null : truncate(description.strip(), 200),
                "ai".equals(source) ? "ai" : "human");
        return codebook(surveyId, itemCode).stream().filter(code -> code.label().equals(clean)).findFirst().orElseThrow();
    }

    @Transactional
    public void deleteCode(Long surveyId, long codeId) {
        access.active(surveyId);
        int deleted = jdbc.update("DELETE FROM text_code WHERE id = ? AND survey_id = ?", codeId, surveyId);
        if (deleted == 0) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "CODING_CODE_NOT_FOUND", "找不到这个编码");
        }
    }

    /** 研究者的编码：整体替换，并记为已复核（一个都不选也算复核过）。 */
    @Transactional
    public void setHumanCodes(Long surveyId, String itemCode, long responseId, List<Long> codeIds) {
        codableItem(surveyId, itemCode);
        if (texts(surveyId, itemCode).stream().noneMatch(text -> text.responseId() == responseId)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "CODING_ANSWER_NOT_FOUND", "这份答卷在这道题上没有可以编码的回答");
        }
        Set<Long> allowed = new HashSet<>(codebook(surveyId, itemCode).stream().map(Code::id).toList());
        Set<Long> chosen = new HashSet<>(codeIds == null ? List.of() : codeIds);
        if (!allowed.containsAll(chosen)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "CODING_CODE_INVALID", "编码不属于这道题的编码表");
        }
        jdbc.update("DELETE FROM text_coding WHERE response_id = ? AND item_code = ? AND coder = 'human'", responseId, itemCode);
        for (long code : chosen) {
            jdbc.update("INSERT INTO text_coding (response_id, item_code, code_id, coder) VALUES (?, ?, ?, 'human')", responseId, itemCode, code);
        }
        jdbc.update("""
                INSERT INTO text_coding_state (response_id, item_code, reviewer_id, reviewed_at) VALUES (?, ?, ?, NOW(3))
                ON DUPLICATE KEY UPDATE reviewer_id = VALUES(reviewer_id), reviewed_at = VALUES(reviewed_at)""", responseId, itemCode, user.id());
    }

    /** 编码表：标签 → 编号。 */
    public Map<String, Long> labels(Long surveyId, String itemCode) {
        Map<String, Long> labels = new LinkedHashMap<>();
        codebook(surveyId, itemCode).forEach(code -> labels.put(code.label(), code.id()));
        return labels;
    }

    /** 还没让 AI 看过的回答，最多一批（CodingSuggestions.MAX_ANSWERS）。 */
    public List<Text> pendingForAi(Long surveyId, String itemCode) {
        Set<Long> done = states(surveyId, itemCode, "ai_coded_at");
        return texts(surveyId, itemCode).stream().filter(text -> !done.contains(text.responseId())).limit(CodingSuggestions.MAX_ANSWERS).toList();
    }

    public int remainingForAi(Long surveyId, String itemCode) {
        Set<Long> done = states(surveyId, itemCode, "ai_coded_at");
        return (int) texts(surveyId, itemCode).stream().filter(text -> !done.contains(text.responseId())).count();
    }

    /** AI 建议：答卷编号 → 编码编号。只替换 AI 那一份，研究者的编码不动。 */
    @Transactional
    public void saveAiSuggestions(String itemCode, Map<Long, Set<Long>> suggestions, String model) {
        for (Map.Entry<Long, Set<Long>> entry : suggestions.entrySet()) {
            jdbc.update("DELETE FROM text_coding WHERE response_id = ? AND item_code = ? AND coder = 'ai'", entry.getKey(), itemCode);
            for (long code : entry.getValue()) {
                jdbc.update("INSERT INTO text_coding (response_id, item_code, code_id, coder) VALUES (?, ?, ?, 'ai')", entry.getKey(), itemCode, code);
            }
            jdbc.update("""
                    INSERT INTO text_coding_state (response_id, item_code, ai_model, ai_coded_at) VALUES (?, ?, ?, NOW(3))
                    ON DUPLICATE KEY UPDATE ai_model = VALUES(ai_model), ai_coded_at = VALUES(ai_coded_at)""",
                    entry.getKey(), itemCode, model == null ? null : truncate(model, 64));
        }
    }

    /** 这道题的文字回答，按答卷编号排序。 */
    @SuppressWarnings("unchecked")
    public List<Text> texts(Long surveyId, String itemCode) {
        access.active(surveyId);
        List<Text> texts = new ArrayList<>();
        jdbc.query("SELECT id, answers FROM response WHERE survey_id = ? AND is_test = FALSE AND state IN ('submitted', 'flagged') ORDER BY id",
                rs -> {
                    Object value = json.map(rs.getString("answers")).get(itemCode);
                    String text = textOf(value);
                    if (text != null && !text.isBlank()) {
                        texts.add(new Text(rs.getLong("id"), text.strip()));
                    }
                }, surveyId);
        return texts;
    }

    /** 文本题是字符串；AI 访谈题是 {text, turns: [{question, answer}]}，把回答连起来。 */
    @SuppressWarnings("unchecked")
    static String textOf(Object value) {
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder out = new StringBuilder(map.get("text") instanceof String text ? text.strip() : "");
            if (map.get("turns") instanceof List<?> turns) {
                for (Object turn : turns) {
                    if (turn instanceof Map<?, ?> entry && entry.get("answer") instanceof String answer && !answer.isBlank()) {
                        out.append(out.isEmpty() ? "" : " / ").append(answer.strip());
                    }
                }
            }
            return out.toString();
        }
        return null;
    }

    private List<Code> codebook(Long surveyId, String itemCode) {
        Map<Long, int[]> counts = new HashMap<>();
        jdbc.query("""
                SELECT c.code_id, c.coder, COUNT(*) AS n FROM text_coding c JOIN response r ON r.id = c.response_id
                WHERE r.survey_id = ? AND c.item_code = ? AND r.is_test = FALSE AND r.state IN ('submitted', 'flagged')
                GROUP BY c.code_id, c.coder""", rs -> {
            int[] pair = counts.computeIfAbsent(rs.getLong("code_id"), key -> new int[2]);
            pair["human".equals(rs.getString("coder")) ? 0 : 1] = rs.getInt("n");
        }, surveyId, itemCode);
        return jdbc.query("SELECT id, label, description, source FROM text_code WHERE survey_id = ? AND item_code = ? ORDER BY id",
                (rs, row) -> {
                    int[] pair = counts.getOrDefault(rs.getLong("id"), new int[2]);
                    return new Code(rs.getLong("id"), rs.getString("label"), rs.getString("description"), rs.getString("source"), pair[0], pair[1]);
                }, surveyId, itemCode);
    }

    private Map<Long, Set<Long>> codings(Long surveyId, String itemCode, String coder) {
        Map<Long, Set<Long>> result = new HashMap<>();
        jdbc.query("""
                SELECT c.response_id, c.code_id FROM text_coding c JOIN response r ON r.id = c.response_id
                WHERE r.survey_id = ? AND c.item_code = ? AND c.coder = ?""",
                rs -> {
                    result.computeIfAbsent(rs.getLong("response_id"), key -> new HashSet<>()).add(rs.getLong("code_id"));
                }, surveyId, itemCode, coder);
        return result;
    }

    private Set<Long> states(Long surveyId, String itemCode, String column) {
        return new HashSet<>(jdbc.queryForList("""
                SELECT s.response_id FROM text_coding_state s JOIN response r ON r.id = s.response_id
                WHERE r.survey_id = ? AND s.item_code = ? AND s.%s IS NOT NULL""".formatted(column), Long.class, surveyId, itemCode));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> codableItems(Long surveyId) {
        SurveyRow survey = access.active(surveyId);
        Map<String, Object> definition = json.map(scopes.resolve(survey, null).target().getDefinition());
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> block : (List<Map<String, Object>>) definition.getOrDefault("blocks", List.of())) {
            for (Map<String, Object> item : (List<Map<String, Object>>) block.getOrDefault("items", List.of())) {
                boolean pairCode = item.get("tags") instanceof List<?> tags && tags.contains("pair-code");
                if (CODABLE.contains(String.valueOf(item.get("type"))) && !pairCode) {
                    items.add(item);
                }
            }
        }
        return items;
    }

    private Map<String, Object> codableItem(Long surveyId, String itemCode) {
        return codableItems(surveyId).stream().filter(item -> itemCode.equals(item.get("code"))).findFirst()
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "CODING_ITEM_NOT_FOUND", "当前版本里没有“" + itemCode + "”这道开放题"));
    }

    private static String label(String label) {
        String clean = label == null ? "" : label.strip();
        if (clean.isEmpty() || clean.length() > CodingSuggestions.MAX_LABEL) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "CODING_LABEL_INVALID", "编码名称要 1～" + CodingSuggestions.MAX_LABEL + " 个字");
        }
        return clean;
    }

    private static String truncate(String text, int limit) {
        return text.length() <= limit ? text : text.substring(0, limit);
    }
}
