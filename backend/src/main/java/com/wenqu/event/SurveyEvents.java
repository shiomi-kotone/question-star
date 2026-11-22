package com.wenqu.event;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.auth.AuthEntities.UserMapper;
import com.wenqu.auth.AuthEntities.UserRow;
import com.wenqu.common.BusinessException;
import com.wenqu.common.CurrentUser;
import com.wenqu.common.JsonColumns;
import com.wenqu.survey.SurveyAccess;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 事件总线（EXT-05）。业务代码只管 {@link #publish}，谁关心这件事由订阅者决定：
 * 现在的订阅者把事件写进 survey_event，概览页的“动态”读它；以后的 Webhook（EXT-08）、智能通知（TEAM-06）也订阅同一个事件。
 *
 * <p>用 Spring 的应用事件实现。订阅者在事务提交之后才执行（提交失败的发布、答卷不会留下动态），
 * 没有事务的调用直接执行；写日志用自己的事务，出错不影响业务。
 */
@Service
public class SurveyEvents {

    private static final Logger log = LoggerFactory.getLogger(SurveyEvents.class);

    // ---------- 事件类型 ----------
    public static final String SURVEY_CREATED = "survey.created";
    public static final String SURVEY_PUBLISHED = "survey.published";
    public static final String SURVEY_STATE = "survey.state";
    public static final String SURVEY_TRASHED = "survey.trashed";
    public static final String SURVEY_RESTORED = "survey.restored";
    public static final String SURVEY_ROLLED_BACK = "survey.rolled_back";
    public static final String RESPONSE_SUBMITTED = "response.submitted";
    public static final String RESPONSE_DECLINED = "response.declined";
    public static final String RESPONSE_WITHDRAWN = "response.withdrawn";
    public static final String RESPONSE_INVALIDATED = "response.invalidated";
    public static final String RESPONSE_RESTORED = "response.restored";
    public static final String DISTRIBUTION_CREATED = "distribution.created";
    public static final String DISTRIBUTION_STATE = "distribution.state";
    public static final String DISTRIBUTION_FULL = "distribution.full";

    /** 一件发生过的事。actorId 为 null 表示填写者或系统触发。 */
    public record SurveyEvent(long surveyId, String type, Long actorId, Map<String, Object> data, Instant occurredAt) {}

    @Data
    @TableName("survey_event")
    public static class EventRow {
        @TableId(type = IdType.AUTO)
        private Long id;

        private Long surveyId;
        private String type;
        private Long actorId;
        private String data;
        private LocalDateTime createdAt;
    }

    @Mapper
    public interface EventMapper extends BaseMapper<EventRow> {}

    public record EventView(long id, String type, Actor actor, Map<String, Object> data, Instant at) {}

    public record Actor(long id, String displayName) {}

    private final ApplicationEventPublisher publisher;
    private final EventMapper events;
    private final UserMapper users;
    private final SurveyAccess access;
    private final JsonColumns json;
    private final CurrentUser user;

    public SurveyEvents(ApplicationEventPublisher publisher, EventMapper events, UserMapper users, SurveyAccess access, JsonColumns json, CurrentUser user) {
        this.user = user;
        this.publisher = publisher;
        this.events = events;
        this.users = users;
        this.access = access;
        this.json = json;
    }

    public void publish(long surveyId, String type, Long actorId, Map<String, Object> data) {
        publisher.publishEvent(new SurveyEvent(surveyId, type, actorId, data == null ? Map.of() : data, Instant.now()));
    }

    /** 做这件事的人取当前登录的账号；填写端的请求没有登录账号，记为空。 */
    public void publish(long surveyId, String type, Map<String, Object> data) {
        publish(surveyId, type, currentActor(), data);
    }

    private Long currentActor() {
        try {
            return user.principal().id();
        } catch (BusinessException e) {
            return null;
        }
    }

    /**
     * 订阅者：写进动态表。在事务提交后执行，用新事务写入。
     * 没有事务的调用会同步执行到这里，所以自己接住异常：动态少一条，不能让已经成功的业务报错。
     */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(SurveyEvent event) {
        try {
            EventRow row = new EventRow();
            row.setSurveyId(event.surveyId());
            row.setType(event.type());
            row.setActorId(event.actorId());
            row.setData(json.write(event.data()));
            events.insert(row);
        } catch (RuntimeException e) {
            log.warn("动态没有记下：问卷 {}，{}", event.surveyId(), event.type(), e);
        }
    }

    /** 概览页的动态，最新的在前。before 是上一页最后一条的 id，用来往前翻。 */
    public List<EventView> list(Long surveyId, Long before, int limit) {
        access.active(surveyId);
        List<EventRow> rows = events.selectList(Wrappers.<EventRow>lambdaQuery()
                .eq(EventRow::getSurveyId, surveyId)
                .lt(before != null, EventRow::getId, before)
                .orderByDesc(EventRow::getId)
                .last("limit " + Math.max(1, Math.min(limit, 200))));
        Set<Long> actorIds = rows.stream().map(EventRow::getActorId).filter(id -> id != null).collect(Collectors.toSet());
        Map<Long, String> names = new HashMap<>();
        if (!actorIds.isEmpty()) {
            users.selectList(Wrappers.<UserRow>lambdaQuery().in(UserRow::getId, actorIds)).forEach(user -> names.put(user.getId(), user.getDisplayName()));
        }
        return rows.stream()
                .map(row -> new EventView(row.getId(), row.getType(),
                        row.getActorId() == null ? null : new Actor(row.getActorId(), names.getOrDefault(row.getActorId(), "已删除的账号")),
                        json.map(row.getData()), row.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant()))
                .toList();
    }
}
