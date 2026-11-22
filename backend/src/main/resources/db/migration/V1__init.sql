-- 问渠数据库结构。由 Flyway 执行，已经执行过的脚本不能再改，表结构变更要新增 V2、V3……
-- 状态和取值范围由后端校验，CHECK 约束是数据库这一层的兜底。

CREATE TABLE user_account (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    username      VARCHAR(64)  NOT NULL COMMENT '登录名',
    password_hash VARCHAR(255) NOT NULL COMMENT '密码哈希',
    display_name  VARCHAR(64)  NOT NULL COMMENT '显示名称',
    role          VARCHAR(16)  NOT NULL DEFAULT 'creator' COMMENT 'creator / admin',
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_username (username),
    CONSTRAINT chk_user_role CHECK (role IN ('creator', 'admin'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户';

CREATE TABLE survey (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    owner_id             BIGINT       NOT NULL COMMENT '创建者',
    title                VARCHAR(200) NOT NULL COMMENT '列表显示用的标题',
    kind                 VARCHAR(32)  NOT NULL DEFAULT 'survey' COMMENT '场景类型',
    state                VARCHAR(16)  NOT NULL DEFAULT 'draft' COMMENT 'draft / collecting / paused / ended / archived',
    draft_version_id     BIGINT       NULL COMMENT '当前草稿版本',
    published_version_id BIGINT       NULL COMMENT '当前生效的发布版本',
    deleted_at           DATETIME(3)  NULL COMMENT '移入回收站的时间',
    created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_survey_owner (owner_id, deleted_at, updated_at),
    CONSTRAINT chk_survey_state CHECK (state IN ('draft', 'collecting', 'paused', 'ended', 'archived'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '问卷';

CREATE TABLE survey_version (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    survey_id    BIGINT      NOT NULL,
    number       INT         NOT NULL COMMENT '版本号，从 1 开始',
    is_draft     BOOLEAN  NOT NULL DEFAULT 1 COMMENT '1 草稿，0 不可变的发布快照',
    revision     INT         NOT NULL DEFAULT 0 COMMENT '草稿并发保存版本',
    definition   JSON        NOT NULL COMMENT '问卷定义，见 protocol/survey.schema.json',
    compiled     JSON        NULL COMMENT '编译结果：表达式语法树和流程图',
    check_report JSON        NULL COMMENT '最近一次编译报告',
    published_at DATETIME(3) NULL,
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_version_number (survey_id, number),
    CONSTRAINT fk_version_survey FOREIGN KEY (survey_id) REFERENCES survey (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '问卷版本';

CREATE TABLE distribution (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    survey_id     BIGINT       NOT NULL,
    name          VARCHAR(100) NOT NULL COMMENT '投放名称',
    channel       VARCHAR(32)  NOT NULL DEFAULT 'link' COMMENT '投放方式',
    code          VARCHAR(32)  NOT NULL COMMENT '填写地址中的短码',
    state         VARCHAR(16)  NOT NULL DEFAULT 'open' COMMENT 'open / paused / closed',
    opens_at      DATETIME(3)  NULL,
    closes_at     DATETIME(3)  NULL,
    max_responses INT          NULL COMMENT '回收上限',
    repeat_limit  VARCHAR(16)  NOT NULL DEFAULT 'none' COMMENT 'none / device / account',
    password_hash VARCHAR(255) NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_distribution_code (code),
    KEY idx_distribution_survey (survey_id),
    CONSTRAINT fk_distribution_survey FOREIGN KEY (survey_id) REFERENCES survey (id),
    CONSTRAINT chk_distribution_state CHECK (state IN ('open', 'paused', 'closed')),
    CONSTRAINT chk_distribution_repeat CHECK (repeat_limit IN ('none', 'device', 'account'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '投放';

CREATE TABLE response (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    survey_id       BIGINT       NOT NULL,
    version_id      BIGINT       NOT NULL COMMENT '绑定填写时的发布快照',
    distribution_id BIGINT       NULL,
    client_token    CHAR(36)     NOT NULL COMMENT '防止网络重试造成重复提交',
    state           VARCHAR(16)  NOT NULL DEFAULT 'in_progress' COMMENT 'in_progress / submitted / flagged / invalid / withdrawn / abandoned',
    answers         JSON         NOT NULL COMMENT '按变量名存放的答案',
    computed        JSON         NULL COMMENT '服务端重放得到的变量和分组',
    path            JSON         NULL COMMENT '实际走过的题组',
    hidden_fields   JSON         NULL COMMENT 'URL 参数等隐藏字段',
    device_hash     CHAR(64)     NULL COMMENT '匿名问卷不记录',
    duration_ms     BIGINT       NULL,
    quality_flags   JSON         NULL COMMENT '质量层标记',
    receipt_hash    CHAR(64)     NULL COMMENT '回执码哈希',
    started_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    submitted_at    DATETIME(3)  NULL,
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_response_token (client_token),
    KEY idx_response_survey (survey_id, state, submitted_at),
    KEY idx_response_device (survey_id, device_hash),
    KEY idx_response_receipt (receipt_hash),
    CONSTRAINT fk_response_survey FOREIGN KEY (survey_id) REFERENCES survey (id),
    CONSTRAINT fk_response_version FOREIGN KEY (version_id) REFERENCES survey_version (id),
    CONSTRAINT fk_response_distribution FOREIGN KEY (distribution_id) REFERENCES distribution (id),
    CONSTRAINT chk_response_state CHECK (state IN ('in_progress', 'submitted', 'flagged', 'invalid', 'withdrawn', 'abandoned'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '答卷';

-- 量表库：definition 是唯一数据源，维度、题目、计分三张表在导入时重建，用于检索和展示。
CREATE TABLE scale (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    slug                 VARCHAR(64)  NOT NULL COMMENT '量表标识',
    version              VARCHAR(32)  NOT NULL COMMENT '录入版本',
    kind                 VARCHAR(16)  NOT NULL COMMENT 'instrument / framework / scenario',
    demo                 BOOLEAN   NOT NULL DEFAULT 0,
    name_zh              VARCHAR(200) NULL,
    name_en              VARCHAR(200) NULL,
    abbreviation         VARCHAR(32)  NULL,
    license_category     VARCHAR(32)  NOT NULL,
    license_usage        VARCHAR(16)  NOT NULL COMMENT 'embed / reference_only / excluded',
    public_repo_allowed  BOOLEAN   NOT NULL DEFAULT 0,
    sensitivity          VARCHAR(16)  NOT NULL COMMENT 'neutral / clinical',
    feedback_allowed     BOOLEAN   NOT NULL DEFAULT 0,
    transcription_status VARCHAR(16)  NULL COMMENT 'verified / pending / not_applicable',
    definition           JSON         NOT NULL COMMENT '完整定义，见 protocol/scale.schema.json',
    created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_scale_version (slug, version),
    KEY idx_scale_kind (kind, license_usage),
    CONSTRAINT chk_scale_kind CHECK (kind IN ('instrument', 'framework', 'scenario')),
    CONSTRAINT chk_scale_usage CHECK (license_usage IN ('embed', 'reference_only', 'excluded')),
    CONSTRAINT chk_scale_sensitivity CHECK (sensitivity IN ('neutral', 'clinical'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '量表';

CREATE TABLE scale_dimension (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    scale_id   BIGINT       NOT NULL,
    code       VARCHAR(64)  NOT NULL,
    name_zh    VARCHAR(200) NULL,
    name_en    VARCHAR(200) NULL,
    alpha      DECIMAL(4, 3) NULL COMMENT '文献报告的信度',
    sort_order INT          NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_dimension_code (scale_id, code),
    CONSTRAINT fk_dimension_scale FOREIGN KEY (scale_id) REFERENCES scale (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '量表维度';

CREATE TABLE scale_item (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    scale_id       BIGINT      NOT NULL,
    dimension_code VARCHAR(64) NOT NULL,
    code           VARCHAR(64) NOT NULL,
    text_zh        TEXT        NULL,
    text_en        TEXT        NULL,
    text_hash      CHAR(64)    NOT NULL COMMENT '检查原题是否被修改',
    reverse_scored BOOLEAN  NOT NULL DEFAULT 0,
    response_scale VARCHAR(64) NOT NULL,
    sort_order     INT         NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_item_code (scale_id, code),
    CONSTRAINT fk_item_scale FOREIGN KEY (scale_id) REFERENCES scale (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '量表题目';

CREATE TABLE scale_score (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    scale_id       BIGINT       NOT NULL,
    code           VARCHAR(64)  NOT NULL,
    label_zh       VARCHAR(200) NULL,
    aggregate      VARCHAR(8)   NOT NULL COMMENT 'sum / mean',
    missing_policy VARCHAR(16)  NOT NULL,
    transform_type VARCHAR(16)  NOT NULL DEFAULT 'none',
    has_norm       BOOLEAN   NOT NULL DEFAULT 0,
    sort_order     INT          NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_score_code (scale_id, code),
    CONSTRAINT fk_score_scale FOREIGN KEY (scale_id) REFERENCES scale (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '量表计分规则';
