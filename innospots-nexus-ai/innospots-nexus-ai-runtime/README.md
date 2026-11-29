# @innospots/nexus-ai-runtime

Nexus AI SDK：基于 `pi-agent-core` 的 Agent、会话、模型、工具与 MCP 客户端。

**不是独立 HTTP 服务**：不监听端口、不提供 CLI/supervisor。宿主（Shell BFF）负责认证、授权、
路由与 SSE。

## 安装

```bash
pnpm add @innospots/nexus-ai-runtime
```

本地联调可用 file 依赖：

```json
{
  "dependencies": {
    "@innospots/nexus-ai-runtime": "file:../../../innospots-nexus-ai/innospots-nexus-ai-runtime"
  }
}
```

## 使用

```ts
import { createNexusAi } from "@innospots/nexus-ai-runtime";

const ai = await createNexusAi({
  dataDir: process.env.NEXUS_AI_DATA_DIR ?? ".nexus-ai",
  configDir: process.env.NEXUS_AI_CONFIG_DIR,
});

const agents = ai.listAgents();
const session = ai.createSession({ agent: "default", owner: "user-1" });

await ai.run({
  sessionId: session.id,
  owner: "user-1",
  input: "帮我汇总本周告警",
  onEvent: (event) => {
    // 由宿主转成 SSE
  },
});

await ai.close();
```

## API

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

## 配置

`configDir` 下：

```text
runtime.yaml
conf.d/
├── 10-providers.yaml
├── 20-models.yaml
├── 30-agent-profiles.yaml
├── 40-tools.yaml
├── 50-mcp.yaml
├── 60-file-roots.yaml
└── 70-skills.yaml
```

配置只读加载；变更需重启宿主进程。详细 schema 见 `innospots-nexus-ai/docs/`。

## 存储

- 会话：`<dataDir>/sessions/*.jsonl`（pi `SessionManager` v3）。
- 审计：`<dataDir>/audit/file-ops-YYYYMMDD.jsonl`。
- 临时/软删除：`<dataDir>/tmp`、`<dataDir>/trash`。
- 不引入 SQLite 或关系型数据库。

## 开发

```bash
pnpm install --frozen-lockfile
pnpm typecheck
pnpm test
pnpm build
```

入口：`src/index.ts`；构建产物：`dist/index.mjs` + `dist/index.d.ts`。
