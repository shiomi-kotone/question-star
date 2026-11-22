-- 调用记录区分线路（AI-07）：主模型失败时会自动改用备用模型，两条线路的模型名可能相同，只看 model 列分不出哪次走了付费中转。
-- 旧记录没有这一列的值，保持 NULL。

ALTER TABLE ai_call
    ADD COLUMN channel VARCHAR(16) NULL COMMENT '线路：primary / fallback' AFTER model,
    ADD CONSTRAINT chk_ai_call_channel CHECK (channel IS NULL OR channel IN ('primary', 'fallback'));
