# 解释器一致性用例（CHK-09）

后端的 `Evaluator`、`SurveyWalker` 和前端的 `evaluate.ts`、`walk.ts` 跑同一批用例，防止两边的结果不一致。

| 路径 | 内容 |
|---|---|
| `expressions.json` | 表达式用例：表达式文本、取值范围、期望结果 |
| `surveys/logic.json` | 专门覆盖流程和题目条件的问卷 |
| `walks.json` | 走查用例：问卷、答案、隐藏字段、分组结果、期望路径和结果。`stopAtUnassigned: true` 的用例按“走到时才分配”走：遇到没有分配结果的分组随机就停下，期望里的 `pending` 是它的编号 |
| `generated/` | Java 生成的语法树和编译产物，前端没有解析器，只读这些文件 |

期望值按 `docs/问卷协议.md` 第五节和 `docs/功能细化.md` 第一节手算，不能复制程序的输出。结果不符时先核对规格，确认实现有错就修实现，不改期望值。

## 更新方法

新增或修改用例、问卷、编译器后，重新生成 `generated/`，再分别运行两边的测试：

```bash
cd backend && mvn test -Dtest=ConformanceTest -Dconformance.update=true
cd backend && mvn test -Dtest=ConformanceTest
cd frontend && npm test
```

不带 `conformance.update` 时，`generated/` 和当前编译结果不一致会让测试失败。
