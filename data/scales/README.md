# 量表数据

格式见 [量表格式](../../docs/量表格式.md)，用 `cd frontend && npm run check:protocol` 校验。

| 目录 | 放什么 | 是否进入 Git |
|---|---|---|
| `public/` | `license.publicRepoAllowed` 为真的量表 | 是 |
| `restricted/` | 有使用限制的量表原题 | 否 |

录入成熟量表前请确认：

1. 题目是对照原文逐字录入的，不是凭记忆写的，也不是模型生成的。
2. `transcription` 写明了原文来源、核对人和核对日期。
3. `license` 的类别和用途已经核对过。
