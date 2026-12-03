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
| `createSession({ agent, owner, title? })` | 创建会话（后台触发记忆整理） |
| `listSessions(owner)` | 会话列表 |
| `getSession(id, owner)` | 会话详情 |
| `deleteSession(id, owner)` | 删除会话 |
| `listMessages(id, owner, limit?)` | 会话历史 |
| `run({ sessionId, owner, input, onEvent? })` | 执行一次对话 |
| `getRun(runId)` | run 状态 |
| `cancelRun(runId)` | 取消 run |
| `getMemory(agent, owner)` | 读取某 Agent 对该用户的记忆 |
| `clearMemory(agent, owner)` | 清空记忆 |
| `flushMemory()` | 等待后台记忆整理结束 |
| `close()` | 关闭 MCP 连接与后台任务 |

## 配置

`configDir` 下：

```text
runtime.yaml
conf.d/
├── 10-providers.yaml
├── 20-models.yaml
├── 30-agent-profiles.yaml
├── 35-prompt-templates.yaml
├── 40-tools.yaml
├── 50-mcp.yaml
├── 60-file-roots.yaml
└── 70-skills.yaml
```

配置只读加载；变更需重启宿主进程。详细 schema 见 `innospots-nexus-ai/docs/`。

## 存储

`dataDir` 是部署根目录，推荐本地开发用 `<cwd>/.nexus-ai`、生产用持久化卷；
该目录必须排除在版本控制之外。

**按租户分片**，所有运行态数据都落在某个租户目录下：

```text
<root>/
├── secrets.env              # 全局密钥，跨租户共享（0600，绝不提交）
├── config/                  # 全局 YAML 配置
├── default/                 # 默认租户：未提供 tenantId 时使用
│   ├── sessions/                       # 会话 JSONL
│   ├── memory/<agent>/<owner>.md       # 记忆正文
│   ├── memory/<agent>/<owner>.journal.jsonl
│   ├── audit/file-ops-YYYYMMDD.jsonl   # 文件操作审计
│   ├── workspace/                      # 文件工具沙箱根
│   ├── trash/  tmp/  logs/
│   └── secrets.env          # 可选：租户级密钥覆盖
└── <tenantId>/              # 其他租户，结构同上
```

- `createNexusAi({ dataDir, tenantId })`：`tenantId` 缺省时落到 `default`，
  **不存在根目录平铺形态**。
- 租户隔离靠独立目录与独立实例实现，无需改动 pi `SessionManager`。
- 密钥查找：租户 `secrets.env` → 根 `secrets.env` → `NEXUS_AI_*` 环境变量。
- 目录由 `createNexusAi` 自动创建，宿主无需预建。
- 不引入 SQLite 或关系型数据库。
- 完整约定见 [docs/ai-runtime-storage.md](../docs/ai-runtime-storage.md)。

## 长会话与记忆

- **compaction**：接近上下文窗口时用 pi compaction 把旧消息折叠成摘要 entry，
  原始消息保留在 JSONL。配置：`Runtime.compaction`。
- **memory**：跨会话保留用户相关的长期结论，跟随 Agent，键为 `(agent, owner)`，
  存为 Markdown。只在「新建会话 / 上下文超 50% / 累计 20 轮」三个阶段做摘要，
  持续超阈值时不会每轮重复写入。配置：`AgentProfile.memory`。

详见 [docs/ai-runtime-memory.md](../docs/ai-runtime-memory.md)。

## 开发

```bash
pnpm install --frozen-lockfile
pnpm typecheck
pnpm test
pnpm build
```

入口：`src/index.ts`；构建产物：`dist/index.mjs` + `dist/index.d.ts`。
