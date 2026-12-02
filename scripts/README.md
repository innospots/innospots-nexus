# 研发环境脚本

本地起 **sample 后端**（Spring）与 **前端 shell**（Next.js）的脚本集合。

后端严格按 `innospots-nexus-sample/assets/bin/startup.sh` 的方式启动：
`java -cp <target/classes + runtime classpath> <main-class>`，**不使用 `spring-boot:run`**。

## 目录

```text
scripts/
├── lib/
│   ├── dev-env.sh       # 端口/路径/dev-session 等默认值（只 source）
│   └── dev-common.sh    # 端口探测、进程树终止、健康检查等函数
├── build/
│   ├── backend.sh       # 编译 sample 后端 + 生成 runtime-classpath.txt
│   └── frontend.sh      # pnpm install + assemble + validate
└── dev/
    ├── start.sh         # 一键启动（backend | frontend | all），后台运行
    ├── start-backend.sh # 仅后端，前台流式日志
    ├── start-frontend.sh# 仅前端，前台流式日志
    ├── stop.sh          # 停止（backend | frontend | all）
    └── status.sh        # 查看状态与 MCP 工具数
```

## 常用命令

```bash
# 全部启动（后台）
./scripts/dev/start.sh

# 只起后端 / 只起前端
./scripts/dev/start.sh backend
./scripts/dev/start.sh frontend

# 前台模式（日志直接刷在终端，Ctrl+C 停止）
./scripts/dev/start-backend.sh
./scripts/dev/start-frontend.sh

# 查看状态 / 停止
./scripts/dev/status.sh
./scripts/dev/stop.sh
./scripts/dev/stop.sh backend
```

默认端口：后端 `8082`，前端 `9020`（入口 `/console`）。

> **首次启动（数据库为空）需要启动两次。** 第一轮完成 bootstrap 建库（含 admin 用户与角色绑定），
> 第二轮才能解析到真实用户主键并让 MCP / 资源授权生效。脚本会打印 `未解析到平台用户主键` 提示。
>
> dev-session 的 `user-id` 必须是 `nx_admin_user.admin_user_id` 的真实值（形如 `ADM2XB78OeR9e4`），
> 不能写 `1`。`scripts/lib/resolve-dev-user.sh` 会从 H2 实时解析，也可手动指定：
>
> ```bash
> NEXUS_CONSOLE_WEB_DEV_SESSION_USER_ID=ADM... ./scripts/dev/start-backend.sh
> ```

## 选项

`start.sh`：

| 选项 | 说明 |
|------|------|
| `--skip-build` | 跳过构建，复用既有 `target/classes` 与 `node_modules` |
| `--backend-port=<port>` | 后端端口 |
| `--frontend-port=<port>` | 前端端口 |
| `--backend-profile=<profile>` | 后端 Spring profile（默认 `local`） |

`start-backend.sh`：`--skip-build` / `--clean-log` / `--debug` / `-- <spring args>`

`start-frontend.sh`：`--port <port>` / `--api <url>` / `--skip-check`

`build/frontend.sh`：`--skip-install` / `--skip-sdk` / `--skip-module`

## 前端构建链路

前端有三个 `file:` 依赖，**必须按顺序构建**，否则 `next build` 会报
`Module not found: Can't resolve '@innospots/nexus-ai-runtime'`：

```text
1. AI SDK      innospots-nexus-ai/innospots-nexus-ai-runtime   → dist/（不提交）
2. UI 模块     innospots-nexus-ui/ui-platform/ui-platform-app  → *.tgz
3. shell       innospots-nexus-ui/ui-platform/ui-platform-shell → node_modules + .generated
```

`./scripts/build/frontend.sh` 已封装这三步。换机器克隆或拉取到页面/SDK 改动后执行一次即可：

```bash
./scripts/build/frontend.sh              # 全量
./scripts/build/frontend.sh --skip-sdk   # 只改了页面：跳过 SDK，重建模块与装配
./scripts/build/frontend.sh --skip-module --skip-sdk --skip-install   # 仅重新装配
```

`start.sh frontend`（不带 `--skip-build`）内部会调用该脚本；带 `--skip-build` 时只复用既有产物，
`start-frontend.sh` 会校验 `dist`、`node_modules/.bin/next` 与 `.generated` 是否就绪。

## 环境变量

所有默认值集中在 `scripts/lib/dev-env.sh`，调用方已设置则保留：

| 变量 | 默认 | 说明 |
|------|------|------|
| `NEXUS_BACKEND_PORT` | `8082` | 后端端口 |
| `NEXUS_BACKEND_PROFILE` | `local` | 后端 profile |
| `NEXUS_FRONTEND_PORT` | `9020` | 前端端口 |
| `NEXUS_BACKEND_URL` | `http://127.0.0.1:8082` | 前端访问的后端地址 |
| `NEXUS_CONSOLE_WEB_SECURITY_ENABLED` | `false` | 本地默认关闭 Bearer 鉴权 |
| `NEXUS_CONSOLE_WEB_DEV_SESSION_ENABLED` | `true` | 启用 dev-session 固定身份 |
| `NEXUS_AI_MCP_ALLOWLIST_ENABLED` | `false` | 本地暴露全部 `@McpTool` |
| `NEXUS_AI_RUNTIME_DIR` | `innospots-nexus-ai/innospots-nexus-ai-runtime` | AI SDK 目录（file: 依赖） |
| `NEXUS_UI_APP_DIR` | `innospots-nexus-ui/ui-platform/ui-platform-app` | UI 模块目录（打包 tgz） |

要验证真实鉴权：

```bash
NEXUS_CONSOLE_WEB_SECURITY_ENABLED=true NEXUS_CONSOLE_WEB_DEV_SESSION_ENABLED=false \
  ./scripts/dev/start-backend.sh
```

## 产物位置

| 路径 | 内容 |
|------|------|
| `.run/{backend,frontend}.pid` | 进程号 |
| `logs/{backend,frontend}.log` | 运行日志（追加） |
| `out/db/` | H2 数据文件 |
| `<module>/target/runtime-classpath.txt` | 构建期生成的运行时 classpath |

以上路径均在 `.gitignore` 中。

## MCP 验证

后端就绪后：

```bash
curl -s -X POST http://127.0.0.1:8082/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize",
       "params":{"protocolVersion":"2025-11-25","capabilities":{}}}'

curl -s -X POST http://127.0.0.1:8082/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{"modules":["sample"]}}'
```

`./scripts/dev/status.sh` 会直接打印当前 MCP 工具数量。

## 依赖版本

- JDK 25+（`JAVA_HOME` 未设置时用 `java_home -v 25` 探测）
- Maven 3.9+
- Node ≥ 22.19 + pnpm
