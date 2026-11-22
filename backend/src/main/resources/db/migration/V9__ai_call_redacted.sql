-- 发送前脱敏（AI-08）：每次调用发给模型的材料里遮掉了几处个人信息（邮箱、手机号、长串号码）。只记数量，不记内容。

ALTER TABLE ai_call
    ADD COLUMN redacted INT NOT NULL DEFAULT 0 COMMENT '发送前替换成占位符的个人信息处数' AFTER output_tokens;
