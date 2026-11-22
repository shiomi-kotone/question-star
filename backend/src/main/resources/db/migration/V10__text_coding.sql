-- 开放题编码（RSP-07、AI-15）。编码表按“问卷 + 题目变量名”分开；AI 建议和研究者的编码分开存（coder 列），
-- 这样才能算两者的一致性；text_coding_state 记下每条回答 AI 看过没有、研究者复核过没有。

CREATE TABLE text_code (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    survey_id   BIGINT       NOT NULL,
    item_code   VARCHAR(64)  NOT NULL COMMENT '开放题的变量名',
    label       VARCHAR(40)  NOT NULL,
    description VARCHAR(200) NULL,
    source      VARCHAR(8)   NOT NULL DEFAULT 'human' COMMENT 'human 研究者添加 / ai 采纳的 AI 建议',
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_text_code_label (survey_id, item_code, label),
    CONSTRAINT fk_text_code_survey FOREIGN KEY (survey_id) REFERENCES survey (id),
    CONSTRAINT chk_text_code_source CHECK (source IN ('human', 'ai'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '开放题编码表';

CREATE TABLE text_coding (
    response_id BIGINT      NOT NULL,
    item_code   VARCHAR(64) NOT NULL,
    code_id     BIGINT      NOT NULL,
    coder       VARCHAR(8)  NOT NULL COMMENT 'human 研究者 / ai 模型建议',
    PRIMARY KEY (response_id, item_code, code_id, coder),
    KEY idx_text_coding_code (code_id),
    CONSTRAINT fk_text_coding_response FOREIGN KEY (response_id) REFERENCES response (id),
    CONSTRAINT fk_text_coding_code FOREIGN KEY (code_id) REFERENCES text_code (id) ON DELETE CASCADE,
    CONSTRAINT chk_text_coding_coder CHECK (coder IN ('human', 'ai'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '开放题回答的编码';

CREATE TABLE text_coding_state (
    response_id BIGINT      NOT NULL,
    item_code   VARCHAR(64) NOT NULL,
    ai_model    VARCHAR(64) NULL COMMENT '给出建议的模型',
    ai_coded_at DATETIME(3) NULL,
    reviewer_id BIGINT      NULL,
    reviewed_at DATETIME(3) NULL COMMENT '研究者复核的时间；复核过但没选编码也算复核',
    PRIMARY KEY (response_id, item_code),
    CONSTRAINT fk_text_coding_state_response FOREIGN KEY (response_id) REFERENCES response (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '开放题回答的编码进度';
