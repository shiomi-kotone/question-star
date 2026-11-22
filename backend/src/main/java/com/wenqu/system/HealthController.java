package com.wenqu.system;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 给前端和开发者确认后端、数据库都能连通。 */
@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final JdbcTemplate jdbc;

    public HealthController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public Map<String, Object> health() {
        try {
            String version = jdbc.queryForObject("select version()", String.class);
            return Map.of("status", "UP", "database", Map.of("status", "UP", "version", String.valueOf(version)));
        } catch (DataAccessException e) {
            return Map.of("status", "DEGRADED", "database", Map.of("status", "DOWN"));
        }
    }
}
