package com.wenqu;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 程序和数据库必须用同一个时区：数据库里的时间是不带时区的本地时间，有的由数据库默认值写入，
 * 有的由程序 LocalDateTime.now() 写入。两边差几个小时时，提交时间会早于开始时间，投放的起止时间也会错位。
 * 需要真实 MySQL，用法同 SurveyFlowIntegrationTest。
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class TimeZoneIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void programClockMatchesDatabaseClock() {
        LocalDateTime database = jdbc.queryForObject("SELECT NOW(3)", LocalDateTime.class);
        LocalDateTime program = LocalDateTime.now();
        assertThat(Duration.between(database, program).abs()).isLessThan(Duration.ofMinutes(1));
    }

    @Test
    void jvmUsesTheConfiguredZone() {
        assertThat(ZoneId.systemDefault()).isEqualTo(ZoneId.of(WenquApplication.DEFAULT_TIME_ZONE));
    }
}
