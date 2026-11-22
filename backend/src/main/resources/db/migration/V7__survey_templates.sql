-- 问卷模板（MGT-13、MGT-14）。内置模板在代码里，不进这张表；这里只存用户“存为模板”的。

CREATE TABLE survey_template (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    owner_id         BIGINT       NOT NULL COMMENT '谁存的',
    name             VARCHAR(100) NOT NULL,
    description      VARCHAR(500) NULL,
    kind             VARCHAR(32)  NOT NULL COMMENT '场景包类型，用模板新建时沿用',
    shared           BOOLEAN      NOT NULL DEFAULT FALSE COMMENT '共享给所有登录的用户',
    definition       JSON         NOT NULL COMMENT '清理过的问卷定义，见 core.template.TemplateSanitizer',
    facts            JSON         NOT NULL COMMENT '题数、预计用时、量表、研究设计，由编译器算出',
    source_survey_id BIGINT       NULL COMMENT '从哪份问卷存的',
    source_version   INT          NULL COMMENT '来源版本号，草稿为空',
    created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_template_owner (owner_id),
    KEY idx_template_shared (shared),
    CONSTRAINT fk_template_owner FOREIGN KEY (owner_id) REFERENCES user_account (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '问卷模板';
