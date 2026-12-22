# 问渠 · 面向研究的问卷系统

> 问渠那得清如许，为有源头活水来。

给做研究的学生和课题组用的问卷系统，覆盖设计、发布、回收、分析和报告。软件分析与建模课程项目。

原则只有一条：**每个结论能追溯到数据，每道题能追溯到来源。**

## 有什么不一样

| 特点 | 说明 |
|---|---|
| **问卷编译器** | 发布前把问卷当程序检查：表达式类型、走不到的题、矛盾的条件、匿名承诺和实际收集的信息是否一致。有错误就不能发布 |
| **发布前空跑** | 生成一批模拟答卷，走一遍正式提交的校验、统计和导出，找出编译器看不出的问题 |
| **研究问题链** | 先写研究问题，再写题目。没有题目的问题、没有归属的题目都会被指出，报告按研究问题分章 |
| **知情同意和随机分组** | 走到分组节点时才分配，中途离开的人不占名额 |
| **水流图** | 在问卷流程图上显示真实答卷的流量和流失 |
| **结论体检** | 排除可疑答卷、分渠道后自动重算，看结论还稳不稳 |
| **回执码** | 填写者不用账号，凭短码续答、确认收到或撤回答卷 |
| **量表库** | 成熟量表对照原文录入，原题锁定，自动计分，回收后检查信度和反向题 |
| **可复现包** | 打包问卷快照、数据和核对脚本，别人只用 Python 标准库就能重算页面上的数字 |

另有配额、名单和一人一码、组间比较、相关分析、开放题编码、前后测配对，以及 SPSS、Excel 导出。完整列表见[功能清单](docs/功能清单.md)。

### AI 用在哪里

起草问卷、检查题目写法、访谈追问、开放题归类和解读统计结果。

- 模型只给建议，用户确认后才生效。
- 解读只接收统计结果，不接触原始答卷，输出的数字要和统计结果核对。
- 不配置模型时，设计、发布、回收、分析和导出照常可用，有测试守住这一点。

## 架构

```mermaid
flowchart LR
  subgraph web["前端：Vue 3 + TypeScript"]
    editor["编辑器和分析页"]
    fill["手机填写端<br/>解释语法树"]
  end
  subgraph api["后端：Spring Boot 4.1"]
    service["REST 接口和业务服务"]
    core["com.wenqu.core<br/>编译器、统计、计分<br/>不依赖框架"]
  end
  db[("MySQL")]
  model["大模型（可选）"]
  editor --> service
  fill --> service
  service --> core
  service --> db
  service -.-> model
```

发布时，后端把问卷里的表达式编译成语法树。前端按语法树决定显示哪些题，后端提交时再重放一遍。两边共用 `protocol/conformance/` 里的用例，保证结果一致。

## 运行

需要 JDK 21、Maven 3.9、Node.js 20.19、MySQL 8.0 或以上版本。开发和测试用的是 MySQL 26.10。

**1. 准备数据库账号**

把 `backend/config/application-local.example.yml` 复制成同目录的 `application-local.yml`，填写数据库账号。AI 密钥可以不填。

默认连接 `127.0.0.1:3307` 的 `wenqu` 库。你的 MySQL 在 3306 端口时，先设置环境变量（PowerShell）：

```powershell
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/wenqu?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true'
```

数据表由 Flyway 在启动时自动创建。

**2. 启动后端**（端口 8088，可用 `SERVER_PORT` 修改）

```bash
cd backend && mvn spring-boot:run
```

**3. 另开一个终端启动前端**

```bash
cd frontend && npm ci && npm run dev
```

打开 <http://localhost:5173>，第一次进入工作区时设置管理员账号。

**4. 生成演示数据（可选）**

```bash
python scripts/demo/seed_demo.py --user 你的用户名
```

这会新建一份带模拟答卷的演示问卷，不影响已有的问卷。

> `scripts/start.ps1` 和 `scripts/db-start.ps1` 是开发机上的一键启动脚本，写死了本机的 MySQL 安装位置，在其他电脑上请按上面的步骤启动。

## 测试

```bash
cd backend && mvn test
```

```bash
cd frontend && npm test && npm run check:protocol
```

后端 1237 个测试，前端 742 个（2026-12-21）。其中后端有 164 个默认跳过，它们需要真实数据库，个别需要真实模型。连库的运行方法见 [CLAUDE.md](CLAUDE.md)。

`mvn test` 还会核对领域模型的类图和代码，两边不一致就失败。

## 目录和文档

| 目录 | 内容 |
|---|---|
| `backend/` | Spring Boot 后端，纯算法在 `com.wenqu.core` |
| `frontend/` | Vue 3 前端和答辩幻灯片（`/presentation.html`） |
| `protocol/` | 问卷和量表的 JSON Schema、前后端共用的用例 |
| `data/scales/` | 量表数据 |
| `design/prototype/` | 页面原型 |
| `scripts/` | 启动、演示数据、量表录入和追溯矩阵脚本 |
| `docs/` | 需求和设计文档 |

想快速了解设计，建议按这个顺序看：[设计巧思](docs/设计巧思.md)、[领域模型（UML）](docs/领域模型.md)、[功能细化](docs/功能细化.md)、[追溯矩阵](docs/追溯矩阵.md)。开发过程记录在[开发进度](docs/进度.md)。

## 使用范围和版权

- 这是课程项目，没有公开部署，也没有做过上线所需的安全评估。用它收集真实数据前请自行评估。
- 仓库暂时没有附开源许可证，代码可以阅读和参考，其他使用请先联系作者。
- 量表的版权归各自作者，来源和条款写在 `data/scales/public/` 每个文件的 `citation` 和 `license` 字段。IPIP 属于公共领域，SUS 使用时需注明出处，SEEQ、SERVQUAL、DINESERV 只收录维度名称，不含原题。
- 有使用限制的量表原题不进仓库，规则见[量表格式](docs/量表格式.md)。
