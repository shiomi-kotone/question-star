package com.wenqu.analysis;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.core.stats.ResponseTrend;
import com.wenqu.survey.SurveyAccess;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyMappers.ResponseMapper;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 回收趋势（ANA-01）：全部版本合计，不含测试答卷，口径同概览页。 */
@Service
public class TrendService {

    private final ResponseMapper responses;
    private final SurveyAccess access;
    private final JdbcTemplate jdbc;

    public TrendService(ResponseMapper responses, SurveyAccess access, JdbcTemplate jdbc) {
        this.responses = responses;
        this.access = access;
        this.jdbc = jdbc;
    }

    /** 按天的 [{date, started, completed}]，从第一份答卷那天到今天，最多 days 天，没有答卷时是空表。 */
    public List<ResponseTrend.Day> trend(Long surveyId, int days) {
        access.active(surveyId);
        List<ResponseTrend.Response> rows = responses.selectList(Wrappers.<ResponseRow>lambdaQuery()
                        .select(ResponseRow::getStartedAt, ResponseRow::getSubmittedAt, ResponseRow::getState)
                        .eq(ResponseRow::getSurveyId, surveyId)
                        .eq(ResponseRow::getIsTest, false))
                .stream()
                .map(row -> new ResponseTrend.Response(row.getStartedAt(), row.getSubmittedAt(), row.getState()))
                .toList();
        // 时间按数据库时区存，“今天”也取数据库的日期，两边才对得上。
        LocalDate today = jdbc.queryForObject("SELECT CURRENT_DATE", LocalDate.class);
        return ResponseTrend.daily(rows, today, days);
    }
}
