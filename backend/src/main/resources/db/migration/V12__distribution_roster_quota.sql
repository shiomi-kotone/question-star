-- 投放模块（DST-10～12、14、16）：配额、名单和一人一码、催答记录。不做服务器发信。

-- 配额（DST-10）：按条件控制各类人群的数量，属于问卷，所有投放共用。
-- 条件用问卷的表达式语言，改条件后重新计算 quota_member。
CREATE TABLE survey_quota (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    survey_id      BIGINT        NOT NULL,
    name           VARCHAR(100)  NOT NULL,
    condition_text VARCHAR(1000) NOT NULL COMMENT '表达式，例如 {性别} = "女"',
    quota_limit    INT           NOT NULL COMMENT '收满的份数，和回收上限同一口径（已提交 + 可疑）',
    active         BOOLEAN       NOT NULL DEFAULT TRUE COMMENT '停用的配额不拦人，也照常计数',
    created_by     BIGINT        NOT NULL,
    created_at     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_survey_quota_survey (survey_id),
    CONSTRAINT fk_survey_quota_survey FOREIGN KEY (survey_id) REFERENCES survey (id),
    CONSTRAINT chk_survey_quota_limit CHECK (quota_limit >= 1)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '配额';

-- 名单（DST-11、12）：名单链接只接受名单里的人，每人一个个人码。
-- 个人码明文保存，作者要能重新复制给本人；泄露只影响这一个人的一次作答，可以重置。
-- 匿名问卷：答卷提交后断开和名单的关联，完成时间只记到天，作者只能看到“谁完成了”，看不到哪份答卷是谁的。
CREATE TABLE invitee (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    distribution_id  BIGINT       NOT NULL,
    label            VARCHAR(100) NOT NULL COMMENT '名字或学号，名单里唯一',
    contact          VARCHAR(200) NULL COMMENT '邮箱或手机号，只用来在作者自己的邮件程序里打开提醒',
    attributes       JSON         NULL COMMENT '其他列，声明为 invite 来源的隐藏字段从这里取值',
    code             CHAR(10)     NOT NULL COMMENT '个人码',
    opened_at        DATETIME(3)  NULL,
    started_at       DATETIME(3)  NULL,
    finished_at      DATETIME(3)  NULL COMMENT '匿名问卷只记到天',
    outcome          VARCHAR(16)  NULL COMMENT 'submitted / declined / screened；匿名问卷不记',
    reminders        INT          NOT NULL DEFAULT 0,
    last_reminded_at DATETIME(3)  NULL,
    revoked_at       DATETIME(3)  NULL,
    created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_invitee_code (code),
    UNIQUE KEY uk_invitee_label (distribution_id, label),
    CONSTRAINT fk_invitee_distribution FOREIGN KEY (distribution_id) REFERENCES distribution (id),
    CONSTRAINT chk_invitee_outcome CHECK (outcome IS NULL OR outcome IN ('submitted', 'declined', 'screened'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '投放名单';

ALTER TABLE response
    ADD COLUMN invitee_id     BIGINT NULL COMMENT '名单链接的填写者；匿名问卷提交后清空' AFTER distribution_id,
    ADD COLUMN quota_admitted JSON   NULL COMMENT '作答中已经放行的配额，提交时不再因这些配额筛掉',
    ADD COLUMN screened_by    BIGINT NULL COMMENT '因配额已满结束作答时的配额',
    ADD KEY idx_response_invitee (invitee_id),
    ADD CONSTRAINT fk_response_invitee FOREIGN KEY (invitee_id) REFERENCES invitee (id),
    ADD CONSTRAINT fk_response_screened FOREIGN KEY (screened_by) REFERENCES survey_quota (id) ON DELETE SET NULL;

-- 落进配额的答卷。计数时连上答卷状态，撤回、作废的答卷自动不算。
CREATE TABLE quota_member (
    quota_id    BIGINT NOT NULL,
    response_id BIGINT NOT NULL,
    PRIMARY KEY (quota_id, response_id),
    KEY idx_quota_member_response (response_id),
    CONSTRAINT fk_quota_member_quota FOREIGN KEY (quota_id) REFERENCES survey_quota (id) ON DELETE CASCADE,
    CONSTRAINT fk_quota_member_response FOREIGN KEY (response_id) REFERENCES response (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '配额成员';
