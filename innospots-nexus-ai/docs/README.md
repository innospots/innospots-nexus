# Nexus AI 开发设计文档索引

## 文档定位

- 状态：草案（2026-11-27 SDK 架构调整后）
- 日期：2026-11-27
- 归属：`innospots-nexus-ai`
- 上位约束：[AGENTS.md](../../AGENTS.md)

`ai-runtime-design.md` 是总方案；其余文档是子系统设计。

## 阅读顺序

```text
1. ai-runtime-design.md        SDK 形态、Shell BFF 集成、授权流程、迁移
2. ai-runtime-modules.md       Node SDK 模块与功能边界
3. ai-runtime-config.md        配置来源、YAML、合并、密钥、重载
4. ai-runtime-storage.md       会话 JSONL、审计、状态
5. ai-runtime-memory.md        Agent 记忆、阶段化摘要、注入、compaction 边界
6. mcp-server-design.md        MCP Server：@McpTool、进程内分发、两层授权
```

## 文档清单

| 文档 | 范围 | 主要读者 |
|------|------|----------|
| [ai-runtime-design.md](ai-runtime-design.md) | SDK 形态、Shell BFF、`matchedUrls` 授权、迁移 | 全体 |
| [ai-runtime-modules.md](ai-runtime-modules.md) | SDK 目录、模块职责、函数边界、数据流 | Node 开发 |
| [ai-runtime-config.md](ai-runtime-config.md) | ConfigSource、YAML 多文件、优先级、Schema、密钥 | Node 开发 / 运维 |
| [ai-runtime-storage.md](ai-runtime-storage.md) | SessionManager JSONL、会话元数据、审计 | Node 开发 |
| [ai-runtime-memory.md](ai-runtime-memory.md) | Agent 记忆、触发闸门、摘要、注入、compaction 边界 | Node 开发 / 架构 |
| [mcp-server-design.md](mcp-server-design.md) | `@McpTool` → MCP tools、进程内分发、两层授权 | Java 开发 / 架构 |

## 固定术语

| 术语 | 含义 |
|------|------|
| AI SDK | `@innospots/nexus-ai-runtime`，Shell BFF 进程内调用的 npm 包 |
| MCP server | `com.innospots:innospots-nexus-ai-mcp`，把 `@McpTool` endpoint 暴露为 MCP tools |
| Shell BFF | `ui-platform-shell/src/backend`，AI 接口的唯一对外入口 |
| AgentProfile | Nexus 配置资源，映射为 pi-agent-core 的 Agent 构造参数 |
| Session | pi `SessionManager` 的 v3 JSONL 会话 |
| compaction | pi 的上下文压缩，把旧消息折叠为会话内摘要 entry |
| memory | Nexus 的跨会话长期结论，按 `(agent, owner)` 存为 Markdown |
| matchedUrls | 插件声明中 MODULE 的 URL 匹配数组，用于 BFF 判定 URL 归属 |
| ConfigSource | SDK 只读配置来源接口；优先于本地 YAML |

## 关键约束

- 不再有独立 AI HTTP 服务、Node supervisor 或 Java `/ai/**` 代理。
- Shell BFF 负责认证、授权、路由与 SSE。
- SDK 不解析 token、不做 HTTP 鉴权。
- 配置只读加载，不做配置维护 API。
- 不引入 SQLite 或关系型数据库。
- 记忆跟随 Agent，键为 `(agent, owner)`；只存阶段化摘要结论，不存消息原文。
- MCP Server 与 AI SDK 相互独立。
