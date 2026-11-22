-- 模型调用记录（AI-07）。只记录用量和结果，不保存提示词和模型输出，避免问卷内容留在日志里。

CREATE TABLE ai_call (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    feature        VARCHAR(32)  NOT NULL COMMENT '功能：生成问卷、写法检查、自动归类、解读',
    prompt_version VARCHAR(32)  NOT NULL COMMENT '提示词版本',
    survey_id      BIGINT       NULL,
    model          VARCHAR(64)  NULL,
    status         VARCHAR(16)  NOT NULL COMMENT 'ok / failed',
    input_tokens   BIGINT       NULL,
    output_tokens  BIGINT       NULL,
    duration_ms    BIGINT       NOT NULL,
    error          VARCHAR(255) NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_ai_call_survey (survey_id, created_at),
    CONSTRAINT chk_ai_call_status CHECK (status IN ('ok', 'failed'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '模型调用记录';
