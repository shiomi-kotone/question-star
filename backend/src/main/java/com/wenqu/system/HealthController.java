package com.wenqu.system;

import com.wenqu.ai.AiService;
import com.wenqu.scale.ScaleLibraryService;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 健康检查（OPS-06）：后端、数据库、表结构版本、量表库和 AI 配置的状态。不需要登录，所以只给状态，不给模型名称和密钥。
 *
 * <pre>
 * status     UP 全部正常；DEGRADED 数据库连不上（核心流程不能用）
 * ai         enabled 总开关，configured 配了模型；AI 不可用不算 DEGRADED，核心流程照常运行
 * statistics 统计在进程内计算，没有单独的服务和队列，跟着后端一起可用
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final JdbcTemplate jdbc;
    private final AiService ai;
    private final ScaleLibraryService scales;

    public HealthController(JdbcTemplate jdbc, AiService ai, ScaleLibraryService scales) {
        this.jdbc = jdbc;
        this.ai = ai;
        this.scales = scales;
    }

    @GetMapping
    public Map<String, Object> health() {
        Map<String, Object> tree = new LinkedHashMap<>();
        Map<String, Object> database = new LinkedHashMap<>();
        boolean up;
        try {
            database.put("status", "UP");
            database.put("version", String.valueOf(jdbc.queryForObject("select version()", String.class)));
            database.put("schemaVersion", jdbc.queryForObject(
                    "select version from flyway_schema_history where success = 1 order by installed_rank desc limit 1", String.class));
            up = true;
        } catch (DataAccessException e) {
            database.clear();
            database.put("status", "DOWN");
            up = false;
        }
        // 数据库是主流程的前提，连不上就是 DOWN（和文档一致，外审第 23 条）。
        tree.put("status", up ? "UP" : "DOWN");
        tree.put("database", database);
        AiService.Status status = ai.status();
        tree.put("ai", Map.of("enabled", status.enabled(), "configured", status.available()));
        Map<String, Object> scaleStatus = new LinkedHashMap<>();
        try {
            scaleStatus.put("loaded", scales.list().size());
        } catch (RuntimeException e) {
            // 量表库要读数据库，数据库连不上时不让整个健康检查变成 500。
            scaleStatus.put("loaded", null);
        }
        tree.put("scales", scaleStatus);
        tree.put("statistics", Map.of("status", "UP", "mode", "in-process"));
        tree.put("uptimeSeconds", Duration.ofMillis(ManagementFactory.getRuntimeMXBean().getUptime()).toSeconds());
        return tree;
    }
}
