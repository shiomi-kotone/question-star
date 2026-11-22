-- 事件总线（EXT-05）记下的问卷动态：发布、状态变化、收到答卷、投放收满等。只追加，不修改。

CREATE TABLE survey_event (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    survey_id  BIGINT      NOT NULL,
    type       VARCHAR(48) NOT NULL COMMENT '事件类型，比如 survey.published、response.submitted',
    actor_id   BIGINT      NULL COMMENT '做这件事的账号；填写者和系统触发的为空',
    data       JSON        NULL COMMENT '事件附带的数据，比如版本号、答卷编号、投放名称',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_event_survey (survey_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '问卷动态';
