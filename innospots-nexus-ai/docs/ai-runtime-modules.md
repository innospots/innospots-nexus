# Nexus AI SDK 模块与功能

## 1. 文档定位

- 状态：草案（SDK 架构）
- 范围：`@innospots/nexus-ai-runtime` 的目录、模块职责与数据流
- 关联：[ai-runtime-design.md](ai-runtime-design.md)、[ai-runtime-config.md](ai-runtime-config.md)、[ai-runtime-storage.md](ai-runtime-storage.md)

SDK **不包含 HTTP 服务、路由、CLI 或 supervisor**。宿主（Shell BFF）负责这些能力。

## 2. 目录

```text
innospots-nexus-ai-runtime/
├── package.json
├── tsconfig.json
├── tsconfig.build.json
├── scripts/
│   └── build.mjs                 # esbuild → dist/index.mjs
├── config/
│   ├── runtime.yaml
│   └── conf.d/*.yaml
├── src/
│   ├── index.ts                  # createNexusAi / NexusAi
│   ├── agent/
│   │   └── run-manager.ts        # Agent 循环、事件、取消、compaction
│   ├── memory/
│   │   ├── store.ts              # 记忆文件与 journal
│   │   ├── consolidator.ts       # 摘要提示词与触发判据
│   │   └── manager.ts            # 触发编排、注入、并发抑制
│   ├── session/
│   │   └── store.ts              # SessionManager JSONL 适配
│   ├── model/
│   │   └── registry.ts           # Provider/Model 解析
│   ├── tool/
│   │   ├── registry.ts           # HTTP / 文件工具
│   │   └── mcp.ts                # MCP 客户端
│   ├── config/
│   │   └── loader.ts             # ConfigSource + YAML
│   └── security/
│       ├── secrets.ts            # 密钥解析
│       └── path-guard.ts         # 文件根防护
└── test/
```

## 3. 模块职责

| 模块 | 职责 | 不负责 |
|------|------|--------|
| `index` | 组装 SDK、暴露 `NexusAi` 方法、生命周期 | HTTP、鉴权、路由 |
| `agent` | Agent 构造、run、工具调用、事件、取消、compaction | 会话文件格式、模型凭证 |
| `memory` | 记忆触发、摘要、落盘、注入、并发抑制 | 会话历史正文、上下文压缩 |
| `session` | 创建/打开/列出/删除会话，读写 JSONL | Agent 推理 |
| `model` | Provider/Model 注册、凭证解析 | 对外模型管理 API |
| `tool` | HTTP 工具、MCP 客户端、文件工具 | 权限模型 |
| `config` | ConfigSource、YAML、校验、合并 | 配置维护 API |
| `security` | 密钥、路径沙箱、敏感路径拒绝 | 用户认证 |

## 4. 数据流

```text
Shell BFF
  → createNexusAi({ dataDir, configDir })
      → loadConfig()
      → SessionStore / ModelRegistry / MemoryManager
      → connectMcp()
  → listAgents()
  → createSession({ agent, owner })
      → memory.onSessionStart()（后台，不阻塞）
  → run({ sessionId, owner, input, onEvent })
      → compactIfNeeded()（pi compaction）
      → buildSessionContext()
      → Agent.prompt()
      → transformContext 注入 memory
      → message/tool events
      → SessionManager.appendMessage()
      → afterRun() → memory.onRunFinished()
  → close()
```

## 5. run 事件

`onEvent` 输出稳定事件名，Shell 直接转成 SSE：

| 事件 | 数据 |
|------|------|
| `run_started` | `runId`、`sessionId`、`owner` |
| `message_started` | `messageId`、`role` |
| `text_delta` | `delta` |
| `thinking_delta` | `delta` |
| `message_completed` | `messageId`、`usage` |
| `tool_started` | `toolCallId`、`name`、`arguments` |
| `tool_finished` | `toolCallId`、`isError` |
| `run_completed` | `runId`、`sessionId`、`status`、`usage` |
| `error` | `runId`、`sessionId`、`code`、`message` |
| `compaction_started` | `runId`、`sessionId`、`tokensBefore` |
| `compaction_completed` | `runId`、`sessionId`、`tokensBefore`、`lastUsageTokens` |

## 6. 取消与并发

- `cancelRun(runId)` 触发 `AbortController`，已产生的部分 assistant message 以
  `stopReason: "aborted"` 追加。
- 同一会话同一时刻最多一个 run；全局并发由 `Runtime.maxConcurrentRuns` 控制。
- 超时由 `Runtime.runTimeoutSeconds` 控制。
- 工具调用次数由 `AgentProfile.maxToolCalls` / `Runtime.maxToolCalls` 控制。

## 7. 工具

| 类型 | 来源 | 约束 |
|------|------|------|
| HTTP 工具 | `conf.d/40-tools.yaml` | 主机白名单、超时、响应大小 |
| MCP 工具 | `conf.d/50-mcp.yaml` | 仅 HTTP/SSE；工具名 `mcp__server__tool` |
| 文件工具 | `AgentProfile.fileRoot` + `fileAccess` | 仅登记根内；无 shell/代码执行 |

## 8. 依赖

- Node ≥ 22.19。
- `@earendil-works/pi-agent-core`、`pi-ai`、`pi-coding-agent`（仅 `SessionManager`）、`pi-mcp`。
- 不依赖数据库、ORM、Spring、Quarkus。
- 运行期不安装依赖。
