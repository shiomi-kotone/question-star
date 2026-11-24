package com.wenqu.demo;

import com.wenqu.common.BusinessException;
import com.wenqu.common.JsonColumns;
import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.dryrun.DryRunner;
import com.wenqu.core.survey.SurveyReader;
import com.wenqu.core.survey.TimingModel;
import com.wenqu.distribution.DistributionService;
import com.wenqu.distribution.QuotaService;
import com.wenqu.distribution.RosterService;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import com.wenqu.survey.SurveyMappers.VersionMapper;
import com.wenqu.survey.SurveyService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 演示数据（OPS-02）：一条命令（scripts/demo/seed_demo.py）生成一份能直接演示的研究问卷。
 *
 * <p>按共享样例 protocol/samples/survey-ai-study.json 新建一份问卷并发布，建两个公开链接和一个名单链接，
 * 再用发布前空跑（CHK-18）的模拟器生成答卷：模拟答卷走的是和正式提交相同的校验和质量检查，
 * 这里把它们按两周的时间铺开写进库里，并混入中途离开、正在填写和不同意参与的人，最后建一个配额。
 * 分析、报告、水流图、渠道对比、结论体检、名单进度打开就有数字。
 *
 * <p>只往它自己新建的演示问卷里写，不碰已有的问卷，演示数据不会混进真实研究。答卷照常计入统计（不是测试答卷），
 * 所以问卷标题以“演示：”开头，用完可以移入回收站后彻底删除。
 */
@Service
public class DemoService {

    static final int DEFAULT_COUNT = 120;
    static final int MAX_COUNT = 500;
    static final String SAMPLE = "protocol/samples/survey-ai-study.json";
    /** 回收的天数：答卷的提交时间在最近这些天里铺开，趋势图才有起伏。 */
    static final int DAYS = 14;

    private final SurveyService surveys;
    private final DistributionService distributions;
    private final RosterService rosters;
    private final QuotaService quotas;
    private final VersionMapper versions;
    private final ResponseMapper responses;
    private final JsonColumns json;
    private final JdbcTemplate jdbc;

    public DemoService(SurveyService surveys, DistributionService distributions, RosterService rosters, QuotaService quotas, VersionMapper versions,
                       ResponseMapper responses, JsonColumns json, JdbcTemplate jdbc) {
        this.surveys = surveys;
        this.distributions = distributions;
        this.rosters = rosters;
        this.quotas = quotas;
        this.versions = versions;
        this.responses = responses;
        this.json = json;
        this.jdbc = jdbc;
    }

    /** links 是 [{name, code, channel}]；counts 是各种去向的份数。 */
    public record DemoResult(long surveyId, String title, List<Map<String, Object>> links, Map<String, Integer> counts) {}

    private record Channel(long id, String name, String channel, double weight) {}

    @Transactional
    public DemoResult create(Integer count, Long seed) {
        int total = count == null ? DEFAULT_COUNT : count;
        if (total < 10 || total > MAX_COUNT) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "DEMO_COUNT_INVALID", "演示答卷数要在 10～" + MAX_COUNT + " 之间");
        }
        Random random = new Random(seed == null ? System.nanoTime() : seed);
        Map<String, Object> definition = sample();
        String title = "演示：" + ((Map<?, ?>) definition.get("meta")).get("title");
        castMeta(definition).put("title", title);

        long surveyId = surveys.create(title, "research", json.node(json.write(definition))).id();
        surveys.publish(surveyId, true, true);
        VersionRow version = versions.selectById(jdbc.queryForObject("SELECT published_version_id FROM survey WHERE id = ?", Long.class, surveyId));

        // 默认链接改名为“班级群”，再建“公众号”和一个名单链接。
        long defaultLink = jdbc.queryForObject("SELECT id FROM distribution WHERE survey_id = ? ORDER BY id LIMIT 1", Long.class, surveyId);
        jdbc.update("UPDATE distribution SET name = '班级群' WHERE id = ?", defaultLink);
        long official = distributions.create(surveyId, "公众号", "link").id();
        long roster = distributions.create(surveyId, "课题组名单", RosterService.ROSTER).id();
        StringBuilder names = new StringBuilder("姓名\t邮箱\n");
        for (int i = 1; i <= 30; i++) {
            names.append(String.format("演示同学%02d\tdemo%02d@example.com\n", i, i));
        }
        List<Long> invitees = new ArrayList<>(rosters.importText(roster, names.toString()).roster().invitees().stream()
                .map(RosterService.InviteeView::id).toList());
        List<Channel> channels = List.of(new Channel(defaultLink, "班级群", "link", 0.55), new Channel(official, "公众号", "link", 0.3),
                new Channel(roster, "课题组名单", RosterService.ROSTER, 0.15));

        Map<String, Integer> counts = new LinkedHashMap<>();
        DryRunner runner = new DryRunner(CompileOptions.defaults().types(), TimingModel.DEFAULT);
        DryRunner.Run run = runner.run(SurveyReader.read(json.map(version.getDefinition())), json.map(version.getCompiled()), total,
                random.nextLong());
        LocalDateTime now = LocalDateTime.now();
        boolean anonymous = rosters.anonymous(version);
        for (DryRunner.Simulated simulated : run.responses()) {
            if (DryRunner.STUCK.equals(simulated.state())) {
                counts.merge("stuck", 1, Integer::sum);
                continue;
            }
            Channel channel = pick(channels, random);
            Long invitee = RosterService.ROSTER.equals(channel.channel()) && !invitees.isEmpty() ? invitees.remove(0) : null;
            if (RosterService.ROSTER.equals(channel.channel()) && invitee == null) {
                channel = channels.get(0);
            }
            LocalDateTime started = now.minusDays(random.nextInt(DAYS)).minusMinutes(30 + random.nextInt(600));
            String outcome = outcome(simulated, random);
            insert(surveyId, version.getId(), channel, invitee, simulated, outcome, started, random);
            counts.merge(outcome, 1, Integer::sum);
            if (invitee != null && ("dropped".equals(outcome) || "active".equals(outcome))) {
                LocalDateTime day = started.toLocalDate().atStartOfDay();
                jdbc.update("UPDATE invitee SET opened_at = ?, started_at = ? WHERE id = ?", anonymous ? day : started, anonymous ? day : started, invitee);
            } else if (invitee != null) {
                LocalDateTime finished = started.plusSeconds(simulated.durationMs() / 1000);
                rosters.markFinished(invitee, anonymous, "declined".equals(outcome) ? "declined" : "submitted", finished);
            }
        }
        // 名单里剩下的人：一部分打开过链接，其余还没打开，名单进度和催答都有东西看。
        for (int i = 0; i < invitees.size(); i += 2) {
            jdbc.update("UPDATE invitee SET opened_at = ? WHERE id = ?", now.minusDays(1 + random.nextInt(5)).toLocalDate().atStartOfDay(), invitees.get(i));
        }
        quotas.create(surveyId, "大三大四", "{年级} in [\"3\", \"4\"]", Math.max(10, total / 3));

        List<Map<String, Object>> links = jdbc.queryForList("SELECT name, code, channel FROM distribution WHERE survey_id = ? ORDER BY id", surveyId);
        return new DemoResult(surveyId, title, links, counts);
    }

    /** 收进来的答卷里，约 12% 改成中途离开，3% 改成正在填写；不同意参与的照模拟器的结果。 */
    private static String outcome(DryRunner.Simulated simulated, Random random) {
        if ("declined".equals(simulated.state())) {
            return "declined";
        }
        double roll = random.nextDouble();
        if (roll < 0.12) {
            return "dropped";
        }
        if (roll < 0.15) {
            return "active";
        }
        return simulated.state();
    }

    private void insert(long surveyId, long versionId, Channel channel, Long invitee, DryRunner.Simulated simulated, String outcome,
                        LocalDateTime started, Random random) {
        Map<String, Object> hidden = new LinkedHashMap<>(simulated.hidden());
        hidden.put("来源", channel.name());
        ResponseRow row = new ResponseRow();
        row.setSurveyId(surveyId);
        row.setVersionId(versionId);
        row.setDistributionId(channel.id());
        row.setClientToken(UUID.randomUUID().toString());
        row.setIsTest(false);
        row.setAssignments(json.write(simulated.assignments()));
        row.setStartedAt(started);
        LocalDateTime updated;
        switch (outcome) {
            case "declined" -> {
                // 和真实的不同意参与一样：答案、计算结果、隐藏字段都不留。
                row.setState("abandoned");
                row.setAnswers("{}");
                row.setPath(json.write(simulated.path()));
                row.setEnding(simulated.ending());
                row.setDurationMs(simulated.durationMs());
                updated = started.plusSeconds(simulated.durationMs() / 1000);
            }
            case "dropped", "active" -> {
                row.setState("in_progress");
                row.setAnswers(json.write(prefix(simulated.answers(), random)));
                row.setHiddenFields(json.write(hidden));
                row.setInviteeId(invitee);
                // 中途离开的人最后一次保存在几小时以前；正在填写的人几分钟前还在保存。
                updated = "active".equals(outcome) ? LocalDateTime.now().minusMinutes(2 + random.nextInt(10)) : started.plusMinutes(1 + random.nextInt(4));
                if ("active".equals(outcome)) {
                    row.setStartedAt(updated.minusMinutes(3));
                }
            }
            default -> {
                row.setState(simulated.state());
                row.setAnswers(json.write(simulated.answers()));
                row.setComputed(json.write(simulated.computed()));
                row.setPath(json.write(simulated.path()));
                row.setEnding(simulated.ending());
                row.setHiddenFields(json.write(hidden));
                row.setDurationMs(simulated.durationMs());
                row.setQualityFlags(json.write(simulated.flags()));
                updated = started.plusSeconds(simulated.durationMs() / 1000);
                row.setSubmittedAt(updated);
                // 匿名问卷提交后不留名单关联，和真实流程一样。
                row.setInviteeId(null);
            }
        }
        responses.insert(row);
        jdbc.update("UPDATE response SET updated_at = ? WHERE id = ?", updated, row.getId());
    }

    /** 中途离开的人只答了前面一部分题：按答案原来的顺序保留前 k 个，k 至少 1。 */
    private static Map<String, Object> prefix(Map<String, Object> answers, Random random) {
        Map<String, Object> kept = new LinkedHashMap<>();
        if (answers.isEmpty()) {
            return kept;
        }
        int keep = 1 + random.nextInt(Math.max(1, answers.size() - 1));
        for (Map.Entry<String, Object> entry : answers.entrySet()) {
            if (kept.size() >= keep) {
                break;
            }
            kept.put(entry.getKey(), entry.getValue());
        }
        return kept;
    }

    private static Channel pick(List<Channel> channels, Random random) {
        double roll = random.nextDouble();
        double sum = 0;
        for (Channel channel : channels) {
            sum += channel.weight();
            if (roll < sum) {
                return channel;
            }
        }
        return channels.get(0);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMeta(Map<String, Object> definition) {
        return (Map<String, Object>) definition.get("meta");
    }

    private Map<String, Object> sample() {
        try (InputStream in = new ClassPathResource(SAMPLE).getInputStream()) {
            return new LinkedHashMap<>(json.map(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new IllegalStateException("找不到演示用的样例问卷 " + SAMPLE, e);
        }
    }
}
