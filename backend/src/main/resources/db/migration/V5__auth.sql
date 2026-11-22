-- 登录和角色（ACC-01、ACC-02）。

ALTER TABLE user_account
    ADD COLUMN disabled_at   DATETIME(3) NULL COMMENT '停用时间，停用的账号不能登录' AFTER role,
    ADD COLUMN last_login_at DATETIME(3) NULL COMMENT '最近一次登录' AFTER disabled_at;

-- V2 的本机用户还没有密码（password_hash 为 '!'，任何密码都对不上）。首次启动时由“初始化”给它设置用户名和密码，
-- 它成为管理员，登录前建的问卷和答卷仍归它所有。
UPDATE user_account SET role = 'admin' WHERE id = 1 AND password_hash = '!';

CREATE TABLE user_session (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    user_id      BIGINT      NOT NULL,
    token_hash   CHAR(64)    NOT NULL COMMENT '会话令牌的 SHA-256；令牌本身只在浏览器的 HttpOnly Cookie 里',
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    last_seen_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at   DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_session_token (token_hash),
    KEY idx_session_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '登录会话';
