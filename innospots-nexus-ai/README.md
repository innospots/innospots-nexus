# innospots-nexus-ai

AI 能力的父模块，聚合：

| 子模块 | 形态 | 职责 |
|--------|------|------|
| `innospots-nexus-ai-runtime` | **SDK npm 包**（非 Maven 模块） | Agent、会话、模型、工具、MCP 客户端 |
| `innospots-nexus-ai-mcp` | Maven jar | 把显式标注的 REST endpoint 暴露为 MCP tools |

`innospots-nexus-ai` 本身 `packaging=pom`，不产出 jar。

## 形态

- **不再有独立 AI 服务**：不启动 Node 进程、不监听端口、不提供 CLI/supervisor。
- SDK 由 **Shell 的 BFF**（`innospots-nexus-ui/ui-platform/ui-platform-shell/src/backend`）引入，
  AI 接口由 Shell 统一对外提供。
- Shell BFF 负责认证、授权、路由与 SSE；SDK 只负责 Agent、会话、模型、工具与 MCP 客户端。
- 原来的 `innospots-nexus-ai-proxy` 已移除。

## SDK 使用

```ts
import { createNexusAi } from "@innospots/nexus-ai-runtime";

const ai = await createNexusAi({
  dataDir: "/srv/nexus-ai",
  configDir: "/etc/nexus-ai",
});

const agents = ai.listAgents();
const session = ai.createSession({ agent: "default", owner: "user-1" });

await ai.run({
  sessionId: session.id,
  owner: "user-1",
  input: "帮我汇总本周告警",
  onEvent: (event) => {
    // 由 Shell BFF 转成 SSE
  },
});

await ai.close();
```

SDK 不负责鉴权。宿主必须在调用前完成登录与权限校验。

## Shell BFF 引用示例

参考实现位于：

```text
innospots-nexus-ui/ui-platform/ui-platform-shell/src/backend/ai/
├── config.ts        # dataDir / configDir
├── runtime.ts       # createNexusAi 单例
├── access.ts        # matchedUrls + page-access 校验
└── http.ts          # JSON / SSE 响应
```

对应路由：

```text
GET    /api/ai/agents
POST   /api/ai/sessions
GET    /api/ai/sessions
GET    /api/ai/sessions/:id
DELETE /api/ai/sessions/:id
GET    /api/ai/sessions/:id/messages
POST   /api/ai/sessions/:id/messages
GET    /api/ai/runs/:id
POST   /api/ai/runs/:id/cancel
```

鉴权流程：

```text
Shell session / access token
  → 读取 /api/public/module-matched-urls
  → 用 matchedUrls 匹配请求 URL
  → 调用 /api/public/page-access/verify 校验模块 grant
  → 通过后调用 NexusAi SDK
```

## MCP Server

`innospots-nexus-ai-mcp` 把**显式标注 `@McpTool`** 的 REST endpoint 暴露为 MCP tools：

- 注解位于 `innospots-nexus-console` 的 `com.innospots.nexus.console.mcp`；
- 与 console/API 同 JVM，进程内分发；
- 双层授权；schema 直接读取 Java 注解与类型；
- 协议基线 `2025-11-25`，`2026-07-28` 作为后续模式。

详见 [docs/mcp-server-design.md](docs/mcp-server-design.md)。

## 构建

```bash
# SDK
cd innospots-nexus-ai-runtime
pnpm install --frozen-lockfile
pnpm typecheck
pnpm test
pnpm build

# MCP
mvn -pl innospots-nexus-ai/innospots-nexus-ai-mcp -am test
```

## 边界

- 文件工具仅限登记根内；不提供 shell、代码执行或任意路径访问。
- MCP 客户端仅支持 HTTP/SSE 传输。
- 不引入 SQLite 或关系型数据库。
- 运行期不联网安装依赖；Node ≥ 22.19。
