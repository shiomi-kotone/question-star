-- 只读分享链接（RPT-05）：把研究报告分享给不登录的人看。只存令牌的 SHA-256，链接只在创建时显示一次；
-- 可以随时撤销，记录访问次数和最后访问时间。报告只有统计结果，不含原始答卷。

CREATE TABLE report_share (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    survey_id       BIGINT      NOT NULL,
    token_hash      CHAR(64)    NOT NULL,
    exclude_flagged BOOLEAN     NOT NULL DEFAULT FALSE COMMENT '分享的报告是否排除可疑答卷',
    created_by      BIGINT      NOT NULL,
    created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    revoked_at      DATETIME(3) NULL,
    last_viewed_at  DATETIME(3) NULL,
    views           INT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_report_share_token (token_hash),
    KEY idx_report_share_survey (survey_id),
    CONSTRAINT fk_report_share_survey FOREIGN KEY (survey_id) REFERENCES survey (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '研究报告的只读分享链接';
