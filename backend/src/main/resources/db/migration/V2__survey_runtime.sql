-- 填写端需要的字段，以及登录功能完成之前使用的本机用户。

ALTER TABLE response
    ADD COLUMN assignments JSON NULL COMMENT '随机分组结果，开始作答时由服务端决定' AFTER answers,
    ADD COLUMN is_test BOOLEAN NOT NULL DEFAULT FALSE COMMENT '测试模式的答卷不计入统计' AFTER state,
    ADD COLUMN ending VARCHAR(64) NULL COMMENT '提交时进入的结束页' AFTER path;

CREATE INDEX idx_response_version ON response (version_id, state);

INSERT INTO user_account (id, username, password_hash, display_name, role)
VALUES (1, 'local', '!', '本机用户', 'creator');
