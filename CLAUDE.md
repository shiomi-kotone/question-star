# 问渠 · 问卷系统

名称取自“问渠那得清如许，为有源头活水来”，logo 是水波纹。面向做研究的学生和课题组，特点是知情同意、随机分组、研究问题对照和问卷编译器。

这是软件分析与建模的课程作业，以后写进简历，不公开上线。答辩只在自己的电脑上演示。作业要求必须有与 AI 相关的内容。

老师对上一版的评价是“手敲一天就做完了”。判断一个功能值不值得做时，先想它能不能回答这个质疑。

原则：**每个结论能追溯到数据，每道题能追溯到来源。**

## 技术栈

- 后端：Java 21 语法（本机 JDK 25）、Spring Boot 4.1、MyBatis-Plus、Maven
- 数据库：**MySQL 26.10**（解压版，`E:\wenqu-mysql`，端口 3307，用 `scripts/db-start.ps1` 启动）；表结构用 Flyway，已执行的迁移脚本不能再改
- 前端：Vue 3、TypeScript、Vite、Pinia、axios，流程图用 Vue Flow
- 统计：Apache Commons Math，Cronbach α 手写
- 前后端分离，后端只提供 REST，开发时用 Vite proxy 转发 `/api`
- 后端默认端口 8088，因为本机 8080 已被其他程序占用，可用 `SERVER_PORT` 修改

## 目录

```text
backend/    Spring Boot。com.wenqu.core 是纯算法，不依赖框架，有测试守住这条规则
frontend/   Vue 应用，样式变量在 src/styles/tokens.css
protocol/   问卷和量表的 JSON Schema、样例，前后端共用
data/scales public 可进仓库；restricted 被 Git 排除，放有使用限制的量表
design/prototype/  页面原型源文件
docs/       需求和设计文档
scripts/    启动和停止项目专用的 MySQL
```

## 常用命令

```bash
pwsh scripts/start.ps1                      # 一键启动数据库、后端、前端并打开幻灯片；关闭用 scripts/stop.ps1
pwsh scripts/db-start.ps1                   # 只启动数据库，开机后要先运行一次
cd backend && mvn test                      # 纯算法测试，不需要数据库
cd backend && mvn spring-boot:run           # 启动后端，需要 config/application-local.yml
cd frontend && npm run dev                  # 启动前端，http://localhost:5173，答辩幻灯片在 /presentation.html
cd frontend && npm run build                # 类型检查并打包
cd frontend && npm test                     # 前端测试
cd frontend && npm run check:protocol       # 用 Schema 校验协议样例和量表
python scripts/trace_matrix.py              # 重新生成 docs/追溯矩阵.md；加 --check 只检查
python scripts/demo/seed_demo.py --user 用户名  # 生成一份带模拟答卷的演示问卷（要先启动后端）
```

`mvn test` 里的 `ModelConsistencyTest` 核对 `docs/领域模型.md` 的类图和代码，改了类名或方法要同步改图。

需要真实数据库的测试：设置 `WENQU_IT=1` 和 `DB_URL`（指向 `wenqu_test` 库）后运行 `mvn test`，账号读取 `backend/config/application-local.yml`。

## 文档索引

| 文档 | 内容 |
|---|---|
| docs/进度.md | **断点接续先看这里**：当前状态、待办、本机环境、开发记录 |
| docs/功能清单.md | 全部功能编号和当前阶段范围 |
| docs/功能细化.md | 编译规则、分析三层、自动归类的具体规则 |
| docs/量表格式.md | 量表 JSON 格式、计分、授权、事后体检 |
| docs/问卷协议.md | 问卷 JSON 和表达式语言 |
| docs/领域模型.md | UML |
| docs/页面清单.md、docs/接口约定.md | 页面和接口 |
| docs/设计规范.md | 配色、字体、层级和动效、组件 |
| docs/设计巧思.md | 本项目的差异化设计 |

在线画布：https://claude.ai/artifact/2kkPh5NvpdAaK8R53dRmJ4 ，打不开时看 `design/prototype/project/`。

## 工作规则

- 每完成一部分，就更新 `docs/进度.md`，保证随时可以断点接续。
- 简单重复的工作可以交给子智能体（Opus 5.5，思考强度 medium），核心算法和设计决定由主会话完成，子智能体的产出要验收。
- 工作要引用功能编号。改了设计要同步文档，UML 不能和代码脱节。
- 计算逻辑放进 `com.wenqu.core`，并写测试。统计结果的期望值要独立算出，不能用被测代码的输出。
- 权限和校验放在后端，前端校验只用于提示。
- 业务页面只用 `tokens.css` 的变量，不写死颜色。硬阴影每页最多一处。
- 页面不引用外部字体或脚本，答辩时不能依赖网络。

## 界面的层级和动效

完整规则见 `docs/设计规范.md` 第六节，下面是必须遵守的部分。

- 界面像桌面上放着几层纸：越靠上的东西表面越亮、阴影越大。层级从低到高是下沉、纸面、分区、浮起、抬起、浮层。
- 阴影、遮罩、叠放顺序、动效时长只用 `tokens.css` 的变量（`--elev-*`、`--scrim`、`--z-*`、`--dur-*`、`--ease-*`），不写数字。
- 页面结构：一个分区（`.section`）里放浮起卡片（`.raised`）。可点击的卡片悬停时抬起。
- 弹窗、抽屉、水波纹用 `frontend/src/components/ui/` 的 `UiDialog`、`UiDrawer`、`RippleMark`，页面不自己写遮罩和焦点处理。
- 内容多的侧向内容用抽屉，确认类操作用弹窗。
- 行和条目的悬停底色用 `--secondary`；`--surface-sunken` 只表示凹下去的区域。
- 动效只用来说明状态变化。系统设置了“减少动态效果”时必须全部关闭，`base.css` 已统一处理。
- 不用玻璃拟态、渐变和发光。填写端保持克制，题目区不加阴影层次。
- 深色主题和 375px 宽度都要成立。

## 量表的硬规则

- 成熟量表必须对照原文逐字录入，**不能凭记忆写，也不能让模型补题**。
- 直接复用：IPIP、SUS、RAND SF-36。只作数据参考：UWES。暂不收录：PROMIS。
- 有使用限制的量表原题不能进公开仓库，放在 `data/scales/restricted/`。
- 抑郁、焦虑等临床量表不做结果反馈。没有常模时不能说“超过了 X% 的人”。

## AI 的边界

- 模型只做建议，用户确认后才生效。
- 解读层只接收统计结果 JSON，不接触原始答卷，输出要经过数字校验。
- 模型不可用时，核心流程必须照常运行。

## 答辩前

关掉代理，用手机流量把每个页面打开一遍。
