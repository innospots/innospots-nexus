# Nexus AI SDK 设计

## 1. 文档定位

- 状态：草案（2026-11-27 架构调整后）
- 归属：`innospots-nexus-ai`
- 子模块：
  - `innospots-nexus-ai-runtime`：`@innospots/nexus-ai-runtime` **SDK npm 包**
  - `innospots-nexus-ai-mcp`：MCP Server
- 关联：[AGENTS.md](../../AGENTS.md)、[mcp-server-design.md](mcp-server-design.md)

本文定义 AI 能力的 SDK 形态。**不再有独立 Node 服务、Java proxy、supervisor 或 `/ai/**` 反向代理**。

## 1.1 实现状态（2026-11-29）

| 能力 | 状态 |
|------|------|
| `createNexusAi` / `NexusAi` SDK | 已实现 |
| File / Http / Static ConfigSource | 已实现 |
| SessionStore（JSONL） | 已实现 |
| RunManager（Agent / 事件 / 取消） | 已实现 |
| ModelRegistry / HTTP / MCP / 文件工具 | 已实现 |
| Shell BFF 参考实现（`src/backend/ai` + `/api/ai`） | 已实现（示例） |
| Shell `matchedUrls` + page-access 授权 | 已实现（示例 + 后端端点） |
| SDK 单测 / 类型检查 / 构建 | 已实现 |
| 配置热重载 / fs.watch / SIGHUP | 未实现（需重启或重建实例） |
| Shell `pnpm typecheck`（本环境） | 未执行（缺 node_modules） |

## 2. 背景

原方案由 Java `innospots-nexus-ai-proxy` 管理独立 Node 进程，并透明代理 `/ai/**`。
引入 Shell BFF 后，这层代理成为重复入口：

- Shell 本身已经是前端与后端之间的 BFF；
- AI 能力可以直接在 Shell 后端以 SDK 方式调用；
- 鉴权、会话、限流与 SSE 由 Shell 统一处理，不再需要第二套 HTTP 入口。

因此：

- `innospots-nexus-ai-runtime` 改为 **SDK 包**；
- 删除 `innospots-nexus-ai-proxy`；
- AI 接口由 `ui-platform-shell/src/backend` 统一提供；
- 权限在 Shell 侧先行判断，再调用 SDK。

## 3. 目标

1. 以 npm SDK 形式提供 Agent、会话、模型、工具与 MCP 客户端。
2. SDK 不启动进程、不监听端口、不做 HTTP 鉴权、不提供 CLI。
3. Shell BFF 统一提供 `/api/ai/**`，负责认证、授权、路由与 SSE。
4. 接口权限由 Shell 依据插件声明的 `matchedUrls` 与平台 page-access 校验决定。
5. 保持配置只读、会话 JSONL、无 SQLite、无 ORM。
6. MCP Server 保持独立：它暴露的是 Java REST endpoint，不是 AI SDK 的替代。

## 4. 非目标

| 排除项 | 原因 |
|--------|------|
| 独立 AI HTTP 服务 | 由 Shell BFF 承担 |
| Java `/ai/**` 代理 | 已删除 |
| Node 进程 supervisor / 端口管理 | SDK 运行在 Shell 进程内 |
| CLI `nexus-ai` | 不再以服务形式分发 |
| HTTP 层鉴权 | 由 Shell 统一处理 |
| SQLite / 关系型数据库 | 会话仍是 JSONL |
| 配置维护 API | 配置只读 |

## 5. 总体架构

```text
┌────────────────────────── Browser ──────────────────────────┐
│  UI / Agent 面板                                             │
└───────────────────────────┬─────────────────────────────────┘
                            │ /api/ai/**
┌───────────────────────────▼─────────────────────────────────┐
│ Shell BFF（Next.js route handlers）                          │
│  ├─ session / access token                                  │
│  ├─ module matchedUrls → page-access verify                  │
│  ├─ SSE / JSON 响应                                          │
│  └─ @innospots/nexus-ai-runtime SDK                          │
│        ├─ Agent / RunManager                                │
│        ├─ SessionManager JSONL                              │
│        ├─ ModelRegistry / Tools / MCP client                │
│        └─ dataDir（sessions、audit、trash）                   │
└──────────────────────────────────────────────────────────────┘
```

## 6. 工程结构

```text
innospots-nexus-ai/
├── pom.xml                              # parent，packaging=pom
├── docs/
├── innospots-nexus-ai-runtime/          # SDK npm 包（非 Maven）
│   ├── package.json                     # @innospots/nexus-ai-runtime
│   ├── src/index.ts                     # createNexusAi / NexusAi
│   ├── src/agent/                       # RunManager
│   ├── src/session/                     # SessionStore
│   ├── src/config/                      # ConfigSource + YAML
│   ├── src/model/                       # Provider/Model registry
│   ├── src/tool/                        # HTTP / MCP / file tools
│   ├── src/security/                    # secrets / path guard
│   └── config/                          # 示例 YAML
└── innospots-nexus-ai-mcp/              # MCP Server（Maven jar）
```

## 7. SDK 契约

```ts
export interface NexusAiOptions {
  dataDir: string;
  configDir?: string;
  configUrl?: string;
  version?: string;
}

export async function createNexusAi(options: NexusAiOptions): Promise<NexusAi>;
```

`NexusAi`：

| 方法 | 说明 |
|------|------|
| `listAgents()` | 已启用 Agent 摘要 |
| `createSession({ agent, owner, title? })` | 创建会话 |
| `listSessions(owner)` | 会话列表 |
| `getSession(id, owner)` | 会话详情 |
| `deleteSession(id, owner)` | 删除会话 |
| `listMessages(id, owner, limit?)` | 会话历史 |
| `run({ sessionId, owner, input, onEvent? })` | 执行一次对话 |
| `getRun(runId)` | run 状态 |
| `cancelRun(runId)` | 取消 run |
| `close()` | 关闭 MCP 连接 |

约束：

- `owner` 由 Shell 从已认证用户注入，SDK 不解析 token。
- `onEvent` 是 SSE 的唯一事件源；Shell 负责编码与断连。
- 同一会话同一时刻最多一个 run；并发限制沿用 `Runtime` 配置。
- 错误使用稳定字符串码：`agent_not_found`、`session_not_found`、`limit_exceeded` 等。

## 8. 配置与存储

- 配置：`<configDir>/runtime.yaml` + `conf.d/**/*.yaml`，只读加载。
- 配置来源优先 `ConfigSource` HTTP，其次本地 YAML。
- 会话：`<dataDir>/sessions/*.jsonl`（pi `SessionManager` v3）。
- 审计：`<dataDir>/audit/file-ops-YYYYMMDD.jsonl`。
- 软删除：`<dataDir>/trash`。
- 不引入 SQLite、JDBC 或 ORM。

详见 [ai-runtime-config.md](ai-runtime-config.md)、[ai-runtime-storage.md](ai-runtime-storage.md)。

## 9. Shell BFF 引用示例

```text
ui-platform-shell/src/backend/ai/
├── config.ts        # NEXUS_AI_DATA_DIR / NEXUS_AI_CONFIG_DIR
├── runtime.ts       # createNexusAi 单例
├── access.ts        # matchedUrls + page-access
└── http.ts          # JSON / SSE
```

```ts
// src/backend/ai/runtime.ts
import { createNexusAi } from "@innospots/nexus-ai-runtime";

let instance: Promise<ReturnType<typeof createNexusAi>> | undefined;

export function getNexusAi() {
  instance ??= createNexusAi({
    dataDir: process.env.NEXUS_AI_DATA_DIR ?? ".nexus-ai",
    configDir: process.env.NEXUS_AI_CONFIG_DIR,
  });
  return instance;
}
```

```ts
// src/app/api/ai/[...parts]/route.ts
const access = await verifyAiAccess(request, new URL(request.url).pathname);
if (!access.user) return aiError(request, 401, "authentication_required", "Login required");
if (!access.allowed) return aiError(request, 403, "forbidden", "Forbidden");

const ai = await getNexusAi();
```

### 9.1 授权流程

```text
1. Shell 解析 session / access token cookie
2. GET /api/public/module-matched-urls
3. 用 matchedUrls 匹配请求 path
4. 命中模块 M：
   POST /api/public/page-access/verify
   { domainKey, moduleKey, pageKey, grantGroup, accessMode: "grant" }
5. allowed=true 后才调用 SDK
6. 未命中任何 matchedUrls：仅要求登录
```

- `GET`/`HEAD` 使用 `view` 分组；写请求使用 `operate` 分组。
- `grantGroup` 必须存在于模块 `viewGroups` / `operationGroups`。
- 默认 `matchedUrls` 为空，即不额外做 URL 级授权，仅要求登录。

## 10. MCP Server

`innospots-nexus-ai-mcp` 与 AI SDK 独立：

- 把显式标注 `@McpTool` 的 Java REST endpoint 暴露为 MCP tools；
- 与 console/API 同 JVM，进程内分发；
- 协议基线 `2025-11-25`。

详见 [mcp-server-design.md](mcp-server-design.md)。

## 11. 发布

SDK（npm）：

```bash
cd innospots-nexus-ai-runtime
pnpm install --frozen-lockfile
pnpm typecheck
pnpm test
pnpm build
pnpm publish --access restricted
```

- 产物：`dist/index.mjs` + `dist/index.d.ts`。
- 包名：`@innospots/nexus-ai-runtime`。
- 宿主构建期安装；运行期不安装依赖。

MCP（Maven）：

```bash
mvn -pl innospots-nexus-ai/innospots-nexus-ai-mcp -am deploy
```

## 12. 迁移说明

| 旧方案 | 新方案 |
|--------|--------|
| `innospots-nexus-ai-proxy` | 删除 |
| Node 独立进程 | Shell 进程内 SDK |
| `/ai/**` Java 代理 | Shell `/api/ai/**` route handlers |
| Java supervisor / 健康检查 | Shell 自身健康检查 |
| `runtimeDir` / npm bin | `createNexusAi({ dataDir, configDir })` |
| Java Bearer 鉴权 | Shell session + `matchedUrls` + page-access |
