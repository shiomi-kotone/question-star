# 问渠

面向研究的问卷系统，软件分析与建模课程项目。

> 问渠那得清如许，为有源头活水来。

当前进度见 [docs/进度.md](docs/进度.md)。问卷编译器、编辑器、手机填写端和基础统计已经打通，量表库和 AI 功能正在开发。

## 环境要求

| 工具 | 版本 |
|---|---|
| JDK | 21 或以上 |
| Maven | 3.9 或以上 |
| Node.js | 20.19 或以上 |
| MySQL | 8.0 或以上，开发环境是 26.10 |

## 启动

**一键启动（开发机）**

```bash
pwsh scripts/start.ps1
```

也可以双击 `scripts/start.cmd`。脚本依次启动数据库、后端、前端（后端和前端各开一个窗口），等后端健康检查通过后打开答辩幻灯片。`-Open app` 改为打开系统首页，`-Open none` 不打开浏览器。已经在运行的部分会跳过。关闭用 `pwsh scripts/stop.ps1`，它只关这个脚本启动的窗口，加 `-Database` 连数据库一起关。需要 PowerShell 7。

下面是分步启动的方法。

**1. 启动数据库**

```bash
pwsh scripts/db-start.ps1
```

这个脚本启动开发机上的项目专用 MySQL（端口 3307）。在其他电脑上，把 `backend/config/application-local.example.yml` 复制成 `application-local.yml` 并填写账号，用环境变量 `DB_URL` 指定数据库地址。数据表由 Flyway 自动创建。

**2. 启动后端**

```bash
cd backend && mvn spring-boot:run
```

**3. 启动前端**

```bash
cd frontend && npm install && npm run dev
```

打开 <http://localhost:5173>，页面底部显示“后端已连接”就说明前后端和数据库都通了。后端默认端口是 8088，可以用环境变量 `SERVER_PORT` 修改。

## 测试

```bash
cd backend && mvn test
```

```bash
cd frontend && npm test && npm run check:protocol
```

## 目录

| 目录 | 内容 |
|---|---|
| `backend/` | Spring Boot 后端 |
| `frontend/` | Vue 3 前端 |
| `protocol/` | 问卷和量表的 JSON Schema |
| `data/scales/` | 量表数据 |
| `design/prototype/` | 页面原型 |
| `docs/` | 需求和设计文档，从[功能清单](docs/功能清单.md)开始看 |

## 量表版权

`data/scales/restricted/` 不会进入仓库。有使用限制的量表原题只能放在这里，详见[量表格式](docs/量表格式.md)。
